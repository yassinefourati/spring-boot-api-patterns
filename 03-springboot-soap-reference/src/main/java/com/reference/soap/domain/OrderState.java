package com.reference.soap.domain;

import java.util.EnumSet;
import java.util.Set;

public enum OrderState {
    PENDING, CONFIRMED, SHIPPED, DELIVERED, CANCELLED;

    public Set<OrderState> next() {
        return switch (this) {
            case PENDING -> EnumSet.of(CONFIRMED, CANCELLED);
            case CONFIRMED -> EnumSet.of(SHIPPED, CANCELLED);
            case SHIPPED -> EnumSet.of(DELIVERED);
            default -> EnumSet.noneOf(OrderState.class);
        };
    }
}
