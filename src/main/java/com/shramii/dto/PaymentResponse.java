package com.shramii.dto;

import com.shramii.entity.Payment;
import com.shramii.entity.PaymentStatus;

public record PaymentResponse(
        Long orderId,
        PaymentStatus status,
        String stripeSessionId,
        String stripePaymentIntentId
) {

    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(
                payment.getOrder().getId(),
                payment.getStatus(),
                payment.getStripeSessionId(),
                payment.getStripePaymentIntentId()
        );
    }
}
