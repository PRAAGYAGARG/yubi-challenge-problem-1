package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.model.NumericPolicy;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 30E/360 (Eurobond basis, no February rule) (Section 6.2).
 */
public final class ThirtyE360 implements DayCount {

    private static final BigDecimal DAYS_IN_YEAR = BigDecimal.valueOf(360);

    @Override
    public BigDecimal fraction(LocalDate start, LocalDate end, AccrualContext ctx) {
        long days = daysBetween(start, end);
        if (days == 0L) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(days).divide(DAYS_IN_YEAR, NumericPolicy.DEFAULT_MATH_CONTEXT);
    }

    public static long daysBetween(LocalDate start, LocalDate end) {
        int y1 = start.getYear();
        int m1 = start.getMonthValue();
        int d1 = Math.min(start.getDayOfMonth(), 30);
        int y2 = end.getYear();
        int m2 = end.getMonthValue();
        int d2 = Math.min(end.getDayOfMonth(), 30);
        return 360L * (y2 - y1) + 30L * (m2 - m1) + (d2 - d1);
    }
}
