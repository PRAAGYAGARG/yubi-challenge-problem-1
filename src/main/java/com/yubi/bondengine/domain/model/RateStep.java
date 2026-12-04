package com.yubi.bondengine.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Coupon rate step effective from a given date (Section 6.1).
 */
public record RateStep(LocalDate effectiveFrom, BigDecimal rate) {

    public RateStep {
        Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        Objects.requireNonNull(rate, "rate");
    }
}
