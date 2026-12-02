package com.shramii.controller;

import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Payment;
import com.shramii.entity.PaymentStatus;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.support.BaseIntegrationTest;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.checkout.Session;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentWebhookTest extends BaseIntegrationTest {

    @Test
    void missingOrInvalidSignatureIsRejectedAndProcessesNothing() throws Exception {
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        Order order = saveOrder(customer, null, OrderStatus.CREATED, 5000L);
        Payment payment = savePayment(order, "cs_sig_test", PaymentStatus.PENDING);

        mockMvc.perform(post("/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_missing\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/payments/webhook")
                        .header("Stripe-Signature", "t=123,v1=bad_signature")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_bad\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        assertThat(processedWebhookEventRepository.count()).isZero();
        assertThat(paymentRepository.findById(payment.getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.PENDING);
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CREATED);
    }

    @Test
    void validCompletedEventProcessesOnceAndMarksOrderPaid() throws Exception {
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        Order order = saveOrder(customer, null, OrderStatus.CREATED, 5000L);
        Payment payment = savePayment(order, "cs_ok_1", PaymentStatus.PENDING);

        Session session = paidSession("cs_ok_1", order.getId(), 5000L, "pi_ok_1");
        Event event = mockEvent("evt_ok_1", "checkout.session.completed", session);
        doReturn(event).when(stripeGateway).constructEvent(anyString(), eq("sig_ok"));
        doReturn(session).when(stripeGateway).retrieveSession("cs_ok_1");

        mockMvc.perform(post("/payments/webhook")
                        .header("Stripe-Signature", "sig_ok")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_ok_1\"}"))
                .andExpect(status().isOk());

        assertThat(processedWebhookEventRepository.count()).isEqualTo(1L);
        Payment updatedPayment = paymentRepository.findById(payment.getId()).orElseThrow();
        assertThat(updatedPayment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(updatedPayment.getStripePaymentIntentId()).isEqualTo("pi_ok_1");
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PAID);
    }

    @Test
    void duplicateWebhookEventIdReturns200AndDoesNotReprocess() throws Exception {
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        Order order = saveOrder(customer, null, OrderStatus.CREATED, 5000L);
        Payment payment = savePayment(order, "cs_dup_1", PaymentStatus.PENDING);

        Session firstSession = paidSession("cs_dup_1", order.getId(), 5000L, "pi_first");
        Event firstEvent = mockEvent("evt_dup_1", "checkout.session.completed", firstSession);
        doReturn(firstEvent).when(stripeGateway).constructEvent(anyString(), eq("sig_dup_1"));
        doReturn(firstSession).when(stripeGateway).retrieveSession("cs_dup_1");

        mockMvc.perform(post("/payments/webhook")
                        .header("Stripe-Signature", "sig_dup_1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_dup_1\"}"))
                .andExpect(status().isOk());

        Session secondSession = paidSession("cs_dup_1", order.getId(), 5000L, "pi_should_not_overwrite");
        Event duplicateEvent = mockEvent("evt_dup_1", "checkout.session.completed", secondSession);
        doReturn(duplicateEvent).when(stripeGateway).constructEvent(anyString(), eq("sig_dup_2"));
        doReturn(secondSession).when(stripeGateway).retrieveSession("cs_dup_1");

        mockMvc.perform(post("/payments/webhook")
                        .header("Stripe-Signature", "sig_dup_2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_dup_1\"}"))
                .andExpect(status().isOk());

        assertThat(processedWebhookEventRepository.count()).isEqualTo(1L);
        Payment reloaded = paymentRepository.findById(payment.getId()).orElseThrow();
        assertThat(reloaded.getStripePaymentIntentId()).isEqualTo("pi_first");
        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PAID);
    }

    @Test
    void expiredOrFailedEventMarksPaymentFailedAndNeverRevertsPaidOrder() throws Exception {
        User customer = saveUser("Alice", "alice@test.com", Role.CUSTOMER);
        Order createdOrder = saveOrder(customer, null, OrderStatus.CREATED, 4000L);
        Payment pendingPayment = savePayment(createdOrder, "cs_exp_1", PaymentStatus.PENDING);

        Session expiredSession = sessionWithId("cs_exp_1");
        Event expiredEvent = mockEvent("evt_exp_1", "checkout.session.expired", expiredSession);
        doReturn(expiredEvent).when(stripeGateway).constructEvent(anyString(), eq("sig_exp"));
        doReturn(expiredSession).when(stripeGateway).retrieveSession("cs_exp_1");

        mockMvc.perform(post("/payments/webhook")
                        .header("Stripe-Signature", "sig_exp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_exp_1\"}"))
                .andExpect(status().isOk());

        assertThat(paymentRepository.findById(pendingPayment.getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.FAILED);
        assertThat(orderRepository.findById(createdOrder.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CREATED);

        Order paidOrder = saveOrder(customer, null, OrderStatus.PAID, 4000L);
        Payment successPayment = savePayment(paidOrder, "cs_paid_1", PaymentStatus.SUCCESS);

        Session lateFailureSession = sessionWithId("cs_paid_1");
        Event lateFailureEvent = mockEvent("evt_fail_late", "checkout.session.async_payment_failed", lateFailureSession);
        doReturn(lateFailureEvent).when(stripeGateway).constructEvent(anyString(), eq("sig_late"));
        doReturn(lateFailureSession).when(stripeGateway).retrieveSession("cs_paid_1");

        mockMvc.perform(post("/payments/webhook")
                        .header("Stripe-Signature", "sig_late")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"evt_fail_late\"}"))
                .andExpect(status().isOk());

        assertThat(paymentRepository.findById(successPayment.getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.SUCCESS);
        assertThat(orderRepository.findById(paidOrder.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PAID);
        verify(stripeGateway, never()).createCheckoutSession(paidOrder.getId(), 4000L);
    }

    private Session paidSession(String sessionId, Long orderId, long amountInPaise, String paymentIntent) {
        Session session = sessionWithId(sessionId);
        session.setPaymentStatus("paid");
        session.setClientReferenceId(String.valueOf(orderId));
        session.setAmountTotal(amountInPaise);
        session.setPaymentIntent(paymentIntent);
        return session;
    }

    private Session sessionWithId(String sessionId) {
        Session session = new Session();
        session.setId(sessionId);
        return session;
    }

    private Event mockEvent(String eventId, String type, Session session) throws Exception {
        Event event = mock(Event.class);
        EventDataObjectDeserializer deserializer = mock(EventDataObjectDeserializer.class);
        when(event.getId()).thenReturn(eventId);
        when(event.getType()).thenReturn(type);
        when(event.getDataObjectDeserializer()).thenReturn(deserializer);
        when(deserializer.deserializeUnsafe()).thenReturn(session);
        return event;
    }
}
