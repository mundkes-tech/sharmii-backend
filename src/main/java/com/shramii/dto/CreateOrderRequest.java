package com.shramii.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateOrderRequest(
        @NotBlank(message = "Delivery address is required")
        @Size(max = 500, message = "Delivery address must not exceed 500 characters")
        String deliveryAddress,

        @Min(value = 100, message = "Amount must be at least 100 paise")
        long amountInPaise
) {
}
