package com.shramii.dto;

public record CreatePaymentResponse(
        String stripeSessionId,
        String checkoutUrl,
        long amountInPaise,
        String currency
) {
}
