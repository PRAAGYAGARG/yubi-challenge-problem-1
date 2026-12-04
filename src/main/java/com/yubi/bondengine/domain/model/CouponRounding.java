package com.yubi.bondengine.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Configurable coupon amount rounding policy (Assumption A-04, Section 6.10).
 */
public enum CouponRounding {
    NONE,
    CURRENCY_HALF_EVEN,
    CURRENCY_HALF_UP;

    public BigDecimal apply(BigDecimal amount) {
        return switch (this) {
            case NONE -> amount;
            case CURRENCY_HALF_EVEN -> amount.setScale(2, RoundingMode.HALF_EVEN);
            case CURRENCY_HALF_UP -> amount.setScale(2, RoundingMode.HALF_UP);
        };
    }
}
