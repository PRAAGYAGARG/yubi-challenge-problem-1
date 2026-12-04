package com.yubi.bondengine.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable scheduled cash-flow period (Section 6.1, 6.4).
 */
public record CouponPeriod(
        int index,
        LocalDate accrualStart,
        LocalDate accrualEnd,
        LocalDate paymentDate,
        BigDecimal dcf,
        BigDecimal rate,
        BigDecimal outstandingStart,
        BigDecimal couponAmount,
        BigDecimal principalAmount,
        BigDecimal totalCashflow) {

    public CouponPeriod {
        if (index < 1) {
            throw new IllegalArgumentException("index must be >= 1");
        }
        Objects.requireNonNull(accrualStart, "accrualStart");
        Objects.requireNonNull(accrualEnd, "accrualEnd");
        Objects.requireNonNull(paymentDate, "paymentDate");
        Objects.requireNonNull(dcf, "dcf");
        Objects.requireNonNull(rate, "rate");
        Objects.requireNonNull(outstandingStart, "outstandingStart");
        Objects.requireNonNull(couponAmount, "couponAmount");
        Objects.requireNonNull(principalAmount, "principalAmount");
        Objects.requireNonNull(totalCashflow, "totalCashflow");
    }
}
