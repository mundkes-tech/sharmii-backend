package com.shramii.support;

import com.shramii.entity.Order;
import com.shramii.entity.OrderStatus;
import com.shramii.entity.Payment;
import com.shramii.entity.PaymentStatus;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.security.AuthenticatedUser;

import java.time.Instant;

public final class TestFixtures {

    private TestFixtures() {
    }

    public static User user(Long id, Role role) {
        User user = new User();
        user.setId(id);
        user.setName(role.name() + " " + id);
        user.setEmail("user" + id + "@test.com");
        user.setPasswordHash("hashed");
        user.setRole(role);
        return user;
    }

    public static Order order(Long id, User customer, User agent, OrderStatus status, long amountInPaise) {
        Order order = new Order();
        order.setId(id);
        order.setCustomer(customer);
        order.setAgent(agent);
        order.setDeliveryAddress("123 Main St");
        order.setAmountInPaise(amountInPaise);
        order.setStatus(status);
        order.setCreatedAt(Instant.now());
        return order;
    }

    public static Payment payment(Long id, Order order, String sessionId, PaymentStatus status) {
        Payment payment = new Payment();
        payment.setId(id);
        payment.setOrder(order);
        payment.setStripeSessionId(sessionId);
        payment.setStatus(status);
        payment.setAmountInPaise(order.getAmountInPaise());
        payment.setCreatedAt(Instant.now());
        return payment;
    }

    public static AuthenticatedUser principal(User user) {
        return new AuthenticatedUser(user.getId(), user.getEmail(), user.getRole());
    }
}
