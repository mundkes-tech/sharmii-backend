package com.shramii.entity;

public enum OrderStatus {
    CREATED,
    PAID,
    ASSIGNED,
    DELIVERED;

    public boolean canTransitionTo(OrderStatus next) {
        return switch (this) {
            case CREATED -> next == PAID;
            case PAID -> next == ASSIGNED;
            case ASSIGNED -> next == DELIVERED;
            case DELIVERED -> false;
        };
    }
}
