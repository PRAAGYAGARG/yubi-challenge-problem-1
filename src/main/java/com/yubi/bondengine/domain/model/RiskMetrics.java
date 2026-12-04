package com.yubi.bondengine.domain.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Analytic fixed-income risk measures (Section 6.6).
 */
public record RiskMetrics(
        BigDecimal modifiedDuration,
        BigDecimal macaulayDuration,
        BigDecimal convexity,
        BigDecimal dv01) {

    public RiskMetrics {
        Objects.requireNonNull(modifiedDuration, "modifiedDuration");
        Objects.requireNonNull(macaulayDuration, "macaulayDuration");
        Objects.requireNonNull(convexity, "convexity");
        Objects.requireNonNull(dv01, "dv01");
    }
}
