package com.yubi.bondengine.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Scheduled principal amortization step on a coupon end date.
 */
public record AmortStep(LocalDate date, BigDecimal principalFraction) {

    public AmortStep {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(principalFraction, "principalFraction");
    }
}
