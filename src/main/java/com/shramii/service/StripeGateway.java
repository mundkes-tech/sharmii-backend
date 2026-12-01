package com.shramii.service;

import com.shramii.config.StripeProperties;
import com.shramii.exception.PaymentGatewayException;
import com.shramii.exception.PaymentVerificationException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.checkout.SessionCreateParams;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class StripeGateway {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;

    private final StripeProperties stripeProperties;

    public Session createCheckoutSession(Long orderId, long amountInPaise) {
        SessionCreateParams params = SessionCreateParams.builder()
                .setMode(SessionCreateParams.Mode.PAYMENT)
                .setSuccessUrl(stripeProperties.successUrl())
                .setCancelUrl(stripeProperties.cancelUrl())
                .setClientReferenceId(String.valueOf(orderId))
                .putMetadata("orderId", String.valueOf(orderId))
                .addLineItem(buildLineItem(orderId, amountInPaise))
                .build();
        try {
            return Session.create(params, requestOptions());
        } catch (StripeException ex) {
            log.warn("Stripe session creation failed for orderId={} status={}", orderId, ex.getStatusCode());
            throw new PaymentGatewayException("Payment gateway is temporarily unavailable");
        }
    }

    public Session retrieveSession(String sessionId) {
        try {
            return Session.retrieve(sessionId, requestOptions());
        } catch (StripeException ex) {
            log.warn("Stripe session retrieval failed for sessionId={} status={}", sessionId, ex.getStatusCode());
            throw new PaymentGatewayException("Payment gateway is temporarily unavailable");
        }
    }

    public Event constructEvent(String payload, String signatureHeader) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw new PaymentVerificationException("Missing Stripe-Signature header");
        }
        try {
            return Webhook.constructEvent(payload, signatureHeader, stripeProperties.webhookSecret());
        } catch (SignatureVerificationException ex) {
            log.warn("Stripe webhook signature verification failed");
            throw new PaymentVerificationException("Invalid Stripe webhook signature");
        }
    }

    private SessionCreateParams.LineItem buildLineItem(Long orderId, long amountInPaise) {
        SessionCreateParams.LineItem.PriceData.ProductData product =
                SessionCreateParams.LineItem.PriceData.ProductData.builder()
                        .setName("Shramii order #" + orderId)
                        .build();
        SessionCreateParams.LineItem.PriceData priceData =
                SessionCreateParams.LineItem.PriceData.builder()
                        .setCurrency(stripeProperties.currency())
                        .setUnitAmount(amountInPaise)
                        .setProductData(product)
                        .build();
        return SessionCreateParams.LineItem.builder()
                .setQuantity(1L)
                .setPriceData(priceData)
                .build();
    }

    private RequestOptions requestOptions() {
        return RequestOptions.builder()
                .setConnectTimeout(CONNECT_TIMEOUT_MS)
                .setReadTimeout(READ_TIMEOUT_MS)
                .build();
    }
}
