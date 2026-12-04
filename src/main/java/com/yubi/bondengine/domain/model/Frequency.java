package com.yubi.bondengine.domain.model;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;

/**
 * Coupon and compounding frequencies (Section 6.1).
 */
public enum Frequency {
    ANNUAL(1, 12),
    SEMI_ANNUAL(2, 6),
    QUARTERLY(4, 3),
    MONTHLY(12, 1);

    private final int periodsPerYear;
    private final int monthsPerPeriod;

    Frequency(int periodsPerYear, int monthsPerPeriod) {
        this.periodsPerYear = periodsPerYear;
        this.monthsPerPeriod = monthsPerPeriod;
    }

    public int periodsPerYear() {
        return periodsPerYear;
    }

    public int monthsPerPeriod() {
        return monthsPerPeriod;
    }

    public static Frequency fromPeriodsPerYear(int periodsPerYear) {
        return switch (periodsPerYear) {
            case 1 -> ANNUAL;
            case 2 -> SEMI_ANNUAL;
            case 4 -> QUARTERLY;
            case 12 -> MONTHLY;
            default -> throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "compoundingFrequency must be one of 1, 2, 4, 12; got " + periodsPerYear,
                    "compoundingFrequency");
        };
    }
}
