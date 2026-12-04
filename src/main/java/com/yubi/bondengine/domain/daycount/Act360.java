package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.model.NumericPolicy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Actual/360 day-count convention (Section 6.2).
 */
public final class Act360 implements DayCount {

    private static final BigDecimal DAYS_IN_YEAR = BigDecimal.valueOf(360);

    @Override
    public BigDecimal fraction(LocalDate start, LocalDate end, AccrualContext ctx) {
        long days = ChronoUnit.DAYS.between(start, end);
        if (days == 0L) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(days).divide(DAYS_IN_YEAR, NumericPolicy.DEFAULT_MATH_CONTEXT);
    }
}
