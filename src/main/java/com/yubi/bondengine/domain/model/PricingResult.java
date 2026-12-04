package com.yubi.bondengine.domain.model;

import com.yubi.bondengine.domain.solver.OracleVerdict;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Immutable pricing valuation output (Section 6.1, 8.5, 9.2).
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
        SolverSummary solver,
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

    public record SolverSummary(
            OracleVerdict verdict,
            BigDecimal yield,
            BigDecimal residual,
            Tier tier) {

        public SolverSummary {
            Objects.requireNonNull(verdict, "verdict");
            Objects.requireNonNull(yield, "yield");
            Objects.requireNonNull(residual, "residual");
            Objects.requireNonNull(tier, "tier");
        }
    }
}
