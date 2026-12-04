package com.yubi.bondengine.domain.elasticity;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Single observed (price, quantity) demand point.
 */
public record DemandObservation(BigDecimal price, BigDecimal quantity) {

    public DemandObservation {
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(quantity, "quantity");
    }
}
