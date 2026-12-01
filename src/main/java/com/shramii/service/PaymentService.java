package com.shramii.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shramii.config.StripeProperties;
import com.shramii.dto.CreatePaymentResponse;
import com.shramii.dto.PaymentResponse;
import com.shramii.dto.VerifyPaymentRequest;
import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Payment;
import com.shramii.entity.PaymentStatus;
import com.shramii.entity.ProcessedWebhookEvent;
import com.shramii.exception.InvalidOrderStateException;
import com.shramii.exception.OrderNotFoundException;
import com.shramii.exception.PaymentNotFoundException;
import com.shramii.exception.PaymentVerificationException;
import com.shramii.repository.OrderRepository;
import com.shramii.repository.PaymentRepository;
import com.shramii.repository.ProcessedWebhookEventRepository;
import com.shramii.security.AuthenticatedUser;
import com.stripe.exception.EventDataObjectDeserializationException;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.StripeObject;
import com.stripe.model.checkout.Session;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final String EVENT_COMPLETED = "checkout.session.completed";
    private static final String EVENT_ASYNC_SUCCEEDED = "checkout.session.async_payment_succeeded";
    private static final String EVENT_ASYNC_FAILED = "checkout.session.async_payment_failed";
    private static final String EVENT_EXPIRED = "checkout.session.expired";
    private static final Set<String> HANDLED_EVENTS = Set.of(
            EVENT_COMPLETED, EVENT_ASYNC_SUCCEEDED, EVENT_ASYNC_FAILED, EVENT_EXPIRED
    );

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final ProcessedWebhookEventRepository processedWebhookEventRepository;
    private final StripeGateway stripeGateway;
    private final StripeProperties stripeProperties;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public CreatePaymentResponse createPayment(Long orderId, AuthenticatedUser currentUser) {
        OrderCheckoutPrep prep = transactionTemplate.execute(
                status -> prepareCheckout(orderId, currentUser.id())
        );
        if (prep.pendingSessionId() != null) {
            Session existing = stripeGateway.retrieveSession(prep.pendingSessionId());
            if ("open".equalsIgnoreCase(existing.getStatus())) {
                return toCreateResponse(existing, prep.amountInPaise());
            }
        }
        Session created = stripeGateway.createCheckoutSession(orderId, prep.amountInPaise());
        transactionTemplate.executeWithoutResult(
                status -> saveNewPendingPayment(orderId, currentUser.id(), prep.pendingSessionId(), created)
        );
        log.info("Created Stripe sessionId={} for orderId={}", created.getId(), orderId);
        return toCreateResponse(created, prep.amountInPaise());
    }

    @Transactional
    public PaymentResponse verifyPayment(VerifyPaymentRequest request, AuthenticatedUser currentUser) {
        Payment payment = paymentRepository.findByStripeSessionIdForUpdate(request.sessionId())
                .orElseThrow(() -> new PaymentNotFoundException("Payment not found"));
        Order order = payment.getOrder();
        if (!order.getCustomer().getId().equals(currentUser.id())) {
            throw new PaymentNotFoundException("Payment not found");
        }
        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            return PaymentResponse.from(payment);
        }
        Session session = stripeGateway.retrieveSession(request.sessionId());
        validatePaidSession(session, order);
        markPaid(payment, order, session.getPaymentIntent());
        log.info("Verified payment for orderId={} sessionId={}", order.getId(), payment.getStripeSessionId());
        return PaymentResponse.from(payment);
    }

    public void handleWebhook(String payload, String signatureHeader) {
        Event event = stripeGateway.constructEvent(payload, signatureHeader);
        String eventId = event.getId();
        if (eventId == null || eventId.isBlank()) {
            throw new PaymentVerificationException("Webhook event id is missing");
        }
        Session session = HANDLED_EVENTS.contains(event.getType())
                ? stripeGateway.retrieveSession(extractSessionId(event))
                : null;
        try {
            transactionTemplate.executeWithoutResult(
                    status -> recordAndApplyWebhook(eventId, event.getType(), session)
            );
        } catch (DataIntegrityViolationException ex) {
            log.info("Duplicate webhook ignored eventId={}", eventId);
        }
    }

    private OrderCheckoutPrep prepareCheckout(Long orderId, Long customerId) {
        Order order = loadCustomerCreatedOrder(orderId, customerId);
        String pendingSessionId = paymentRepository
                .findTopByOrderIdAndStatusOrderByCreatedAtDesc(orderId, PaymentStatus.PENDING)
                .map(Payment::getStripeSessionId)
                .orElse(null);
        return new OrderCheckoutPrep(order.getAmountInPaise(), pendingSessionId);
    }

    private void saveNewPendingPayment(Long orderId, Long customerId, String oldSessionId, Session created) {
        Order order = loadCustomerCreatedOrder(orderId, customerId);
        if (oldSessionId != null) {
            paymentRepository.findByStripeSessionIdForUpdate(oldSessionId)
                    .filter(p -> p.getStatus() == PaymentStatus.PENDING)
                    .ifPresent(p -> p.setStatus(PaymentStatus.FAILED));
        }
        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setStripeSessionId(created.getId());
        payment.setStatus(PaymentStatus.PENDING);
        payment.setAmountInPaise(order.getAmountInPaise());
        paymentRepository.save(payment);
    }

    private Order loadCustomerCreatedOrder(Long orderId, Long customerId) {
        Order order = orderRepository.findById(orderId)
                .filter(o -> o.getCustomer().getId().equals(customerId))
                .orElseThrow(() -> new OrderNotFoundException("Order not found"));
        if (order.getStatus() != OrderStatus.CREATED) {
            throw new InvalidOrderStateException("Order must be in CREATED state to initiate payment");
        }
        return order;
    }

    private void recordAndApplyWebhook(String eventId, String eventType, Session session) {
        processedWebhookEventRepository.saveAndFlush(new ProcessedWebhookEvent(eventId));
        if (session == null) {
            log.info("Ignored webhook eventId={} type={}", eventId, eventType);
            return;
        }
        paymentRepository.findByStripeSessionIdForUpdate(session.getId())
                .ifPresentOrElse(
                        payment -> applySessionEvent(eventId, eventType, session, payment),
                        () -> log.warn("No payment found for webhook eventId={} sessionId={}", eventId, session.getId())
                );
    }

    private void applySessionEvent(String eventId, String eventType, Session session, Payment payment) {
        Order order = payment.getOrder();
        if (EVENT_COMPLETED.equals(eventType) || EVENT_ASYNC_SUCCEEDED.equals(eventType)) {
            if (isPaidSessionValid(session, order)) {
                markPaid(payment, order, session.getPaymentIntent());
                log.info("Webhook marked PAID orderId={} eventId={}", order.getId(), eventId);
            }
            return;
        }
        if ((EVENT_ASYNC_FAILED.equals(eventType) || EVENT_EXPIRED.equals(eventType))
                && payment.getStatus() == PaymentStatus.PENDING) {
            payment.setStatus(PaymentStatus.FAILED);
            log.info("Webhook marked FAILED orderId={} eventId={}", order.getId(), eventId);
        }
    }

    private void validatePaidSession(Session session, Order order) {
        if (!isPaidSessionValid(session, order)) {
            throw new PaymentVerificationException("Payment verification failed");
        }
    }

    private boolean isPaidSessionValid(Session session, Order order) {
        boolean paid = "paid".equalsIgnoreCase(session.getPaymentStatus());
        boolean orderMatches = String.valueOf(order.getId()).equals(session.getClientReferenceId());
        boolean amountMatches = session.getAmountTotal() != null
                && session.getAmountTotal() == order.getAmountInPaise();
        return paid && orderMatches && amountMatches;
    }

    private void markPaid(Payment payment, Order order, String paymentIntentId) {
        if (payment.getStatus() != PaymentStatus.SUCCESS) {
            payment.setStatus(PaymentStatus.SUCCESS);
            payment.setStripePaymentIntentId(paymentIntentId);
        }
        if (order.getStatus().canTransitionTo(OrderStatus.PAID)) {
            order.setStatus(OrderStatus.PAID);
        }
    }

    private String extractSessionId(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        try {
            StripeObject obj = deserializer.deserializeUnsafe();
            if (obj instanceof Session session && session.getId() != null) {
                return session.getId();
            }
        } catch (EventDataObjectDeserializationException ex) {
            log.debug("Falling back to raw JSON for eventId={}", event.getId());
        }
        return readIdFromRawJson(deserializer.getRawJson());
    }

    private String readIdFromRawJson(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            String id = root.path("id").asText(null);
            if (id == null || id.isBlank()) {
                throw new PaymentVerificationException("Webhook event does not contain a session id");
            }
            return id;
        } catch (JsonProcessingException ex) {
            throw new PaymentVerificationException("Unable to parse webhook session id");
        }
    }

    private CreatePaymentResponse toCreateResponse(Session session, long amountInPaise) {
        return new CreatePaymentResponse(session.getId(), session.getUrl(), amountInPaise, stripeProperties.currency());
    }

    private record OrderCheckoutPrep(long amountInPaise, String pendingSessionId) {
    }
}
