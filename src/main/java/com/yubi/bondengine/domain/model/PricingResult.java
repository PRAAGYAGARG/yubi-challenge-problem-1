package com.yubi.bondengine.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Immutable pricing valuation output (Section 6.1, 9.2).
 */
public record PricingResult(
        LocalDate settlementDate,
        Tier tier,
        int compoundingFrequency,
        BigDecimal outstandingAtSettlement,
        BigDecimal yield,
        BigDecimal cleanPrice,
        BigDecimal dirtyPrice,
        BigDecimal accruedInterest,
        RiskMetrics risk,
        List<CouponPeriod> cashflows) {

    public PricingResult {
        Objects.requireNonNull(settlementDate, "settlementDate");
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(outstandingAtSettlement, "outstandingAtSettlement");
        Objects.requireNonNull(cleanPrice, "cleanPrice");
        Objects.requireNonNull(dirtyPrice, "dirtyPrice");
        Objects.requireNonNull(accruedInterest, "accruedInterest");
        cashflows = cashflows == null ? null : List.copyOf(cashflows);
    }
}
