package com.shramii.dto;

import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.User;

import java.time.Instant;

public record OrderResponse(
        Long id,
        Long customerId,
        String customerName,
        Long agentId,
        String agentName,
        String deliveryAddress,
        long amountInPaise,
        OrderStatus status,
        Instant createdAt
) {

    public static OrderResponse from(Order order) {
        User customer = order.getCustomer();
        User agent = order.getAgent();
        return new OrderResponse(
                order.getId(),
                customer.getId(),
                customer.getName(),
                agent != null ? agent.getId() : null,
                agent != null ? agent.getName() : null,
                order.getDeliveryAddress(),
                order.getAmountInPaise(),
                order.getStatus(),
                order.getCreatedAt()
        );
    }
}
