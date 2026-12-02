package com.shramii.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shramii.config.StripeProperties;
import com.shramii.dto.CreatePaymentResponse;
import com.shramii.dto.PaymentResponse;
import com.shramii.dto.VerifyPaymentRequest;
import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Payment;
import com.shramii.entity.PaymentStatus;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.exception.PaymentNotFoundException;
import com.shramii.exception.PaymentVerificationException;
import com.shramii.repository.OrderRepository;
import com.shramii.repository.PaymentRepository;
import com.shramii.repository.ProcessedWebhookEventRepository;
import com.shramii.support.TestFixtures;
import com.stripe.model.checkout.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private ProcessedWebhookEventRepository processedWebhookEventRepository;

    @Mock
    private StripeGateway stripeGateway;

    private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        StripeProperties properties = new StripeProperties(
                "sk_test_123", "whsec_123", "inr", "http://localhost/s", "http://localhost/c"
        );
        TransactionTemplate transactionTemplate = new TransactionTemplate(new NoOpTransactionManager());
        paymentService = new PaymentService(
                orderRepository,
                paymentRepository,
                processedWebhookEventRepository,
                stripeGateway,
                properties,
                transactionTemplate,
                new ObjectMapper()
        );
    }

    @Test
    void verifyWithMatchingPaidSessionMarksPaymentSuccessAndOrderPaid() {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        Order order = TestFixtures.order(10L, customer, null, OrderStatus.CREATED, 5000L);
        Payment payment = TestFixtures.payment(100L, order, "cs_paid", PaymentStatus.PENDING);
        Session session = buildSession("cs_paid", "paid", "10", 5000L, "pi_999");

        when(paymentRepository.findByStripeSessionIdForUpdate("cs_paid")).thenReturn(Optional.of(payment));
        when(stripeGateway.retrieveSession("cs_paid")).thenReturn(session);

        PaymentResponse response = paymentService.verifyPayment(
                new VerifyPaymentRequest("cs_paid"), TestFixtures.principal(customer)
        );

        assertThat(response.status()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(response.stripePaymentIntentId()).isEqualTo("pi_999");
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(payment.getStripePaymentIntentId()).isEqualTo("pi_999");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void verifyWithUnpaidSessionThrowsAndChangesNothing() {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        Order order = TestFixtures.order(10L, customer, null, OrderStatus.CREATED, 5000L);
        Payment payment = TestFixtures.payment(100L, order, "cs_unpaid", PaymentStatus.PENDING);
        Session session = buildSession("cs_unpaid", "unpaid", "10", 5000L, null);

        when(paymentRepository.findByStripeSessionIdForUpdate("cs_unpaid")).thenReturn(Optional.of(payment));
        when(stripeGateway.retrieveSession("cs_unpaid")).thenReturn(session);

        assertThatThrownBy(() -> paymentService.verifyPayment(
                new VerifyPaymentRequest("cs_unpaid"), TestFixtures.principal(customer)
        )).isInstanceOf(PaymentVerificationException.class);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getStripePaymentIntentId()).isNull();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
    }

    @Test
    void verifyWithWrongAmountThrowsAndChangesNothing() {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        Order order = TestFixtures.order(10L, customer, null, OrderStatus.CREATED, 5000L);
        Payment payment = TestFixtures.payment(100L, order, "cs_amt", PaymentStatus.PENDING);
        Session session = buildSession("cs_amt", "paid", "10", 100L, "pi_1");

        when(paymentRepository.findByStripeSessionIdForUpdate("cs_amt")).thenReturn(Optional.of(payment));
        when(stripeGateway.retrieveSession("cs_amt")).thenReturn(session);

        assertThatThrownBy(() -> paymentService.verifyPayment(
                new VerifyPaymentRequest("cs_amt"), TestFixtures.principal(customer)
        )).isInstanceOf(PaymentVerificationException.class);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
    }

    @Test
    void verifyWithSessionForAnotherOrderThrowsAndChangesNothing() {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        Order order = TestFixtures.order(10L, customer, null, OrderStatus.CREATED, 5000L);
        Payment payment = TestFixtures.payment(100L, order, "cs_other", PaymentStatus.PENDING);
        Session session = buildSession("cs_other", "paid", "999", 5000L, "pi_1");

        when(paymentRepository.findByStripeSessionIdForUpdate("cs_other")).thenReturn(Optional.of(payment));
        when(stripeGateway.retrieveSession("cs_other")).thenReturn(session);

        assertThatThrownBy(() -> paymentService.verifyPayment(
                new VerifyPaymentRequest("cs_other"), TestFixtures.principal(customer)
        )).isInstanceOf(PaymentVerificationException.class);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
    }

    @Test
    void verifyCalledTwiceIsIdempotentAndSkipsSecondStripeCall() {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        Order order = TestFixtures.order(10L, customer, null, OrderStatus.CREATED, 5000L);
        Payment payment = TestFixtures.payment(100L, order, "cs_idem", PaymentStatus.PENDING);
        Session session = buildSession("cs_idem", "paid", "10", 5000L, "pi_idem");

        when(paymentRepository.findByStripeSessionIdForUpdate("cs_idem")).thenReturn(Optional.of(payment));
        when(stripeGateway.retrieveSession("cs_idem")).thenReturn(session);

        PaymentResponse first = paymentService.verifyPayment(
                new VerifyPaymentRequest("cs_idem"), TestFixtures.principal(customer)
        );
        PaymentResponse second = paymentService.verifyPayment(
                new VerifyPaymentRequest("cs_idem"), TestFixtures.principal(customer)
        );

        assertThat(second).isEqualTo(first);
        verify(stripeGateway, times(1)).retrieveSession("cs_idem");
    }

    @Test
    void verifyForAnotherCustomersPaymentThrowsNotFoundAndDoesNotCallStripe() {
        User owner = TestFixtures.user(1L, Role.CUSTOMER);
        User otherCustomer = TestFixtures.user(2L, Role.CUSTOMER);
        Order order = TestFixtures.order(10L, owner, null, OrderStatus.CREATED, 5000L);
        Payment payment = TestFixtures.payment(100L, order, "cs_foreign", PaymentStatus.PENDING);

        when(paymentRepository.findByStripeSessionIdForUpdate("cs_foreign")).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> paymentService.verifyPayment(
                new VerifyPaymentRequest("cs_foreign"), TestFixtures.principal(otherCustomer)
        )).isInstanceOf(PaymentNotFoundException.class);

        verify(stripeGateway, never()).retrieveSession(any());
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
    }

    @Test
    void createPaymentAlwaysUsesDatabaseOrderAmount() {
        User customer = TestFixtures.user(1L, Role.CUSTOMER);
        Order order = TestFixtures.order(10L, customer, null, OrderStatus.CREATED, 7500L);
        Session createdSession = new Session();
        createdSession.setId("cs_new");
        createdSession.setUrl("https://checkout.stripe.test/cs_new");

        when(orderRepository.findById(10L)).thenReturn(Optional.of(order));
        when(paymentRepository.findTopByOrderIdAndStatusOrderByCreatedAtDesc(10L, PaymentStatus.PENDING))
                .thenReturn(Optional.empty());
        when(stripeGateway.createCheckoutSession(10L, 7500L)).thenReturn(createdSession);

        CreatePaymentResponse response = paymentService.createPayment(10L, TestFixtures.principal(customer));

        assertThat(response.amountInPaise()).isEqualTo(7500L);
        assertThat(response.stripeSessionId()).isEqualTo("cs_new");
        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(captor.capture());
        assertThat(captor.getValue().getAmountInPaise()).isEqualTo(7500L);
        verify(stripeGateway).createCheckoutSession(10L, 7500L);
    }

    private Session buildSession(String id, String paymentStatus, String refId, Long amountTotal, String intentId) {
        Session session = new Session();
        session.setId(id);
        session.setPaymentStatus(paymentStatus);
        session.setClientReferenceId(refId);
        session.setAmountTotal(amountTotal);
        session.setPaymentIntent(intentId);
        return session;
    }

    private static class NoOpTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
