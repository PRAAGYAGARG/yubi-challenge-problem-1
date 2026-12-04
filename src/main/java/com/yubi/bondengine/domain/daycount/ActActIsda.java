package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.model.NumericPolicy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;

/**
 * Actual/Actual ISDA day-count convention (Section 6.2).
 */
public final class ActActIsda implements DayCount {

    private static final BigDecimal DAYS_365 = BigDecimal.valueOf(365);
    private static final BigDecimal DAYS_366 = BigDecimal.valueOf(366);

    @Override
    public BigDecimal fraction(LocalDate start, LocalDate end, AccrualContext ctx) {
        if (start.equals(end)) {
            return BigDecimal.ZERO;
        }
        int y1 = start.getYear();
        int y2 = end.getYear();
        if (y1 == y2) {
            long days = ChronoUnit.DAYS.between(start, end);
            return BigDecimal.valueOf(days).divide(basis(y1), NumericPolicy.DEFAULT_MATH_CONTEXT);
        }
        long firstDays = ChronoUnit.DAYS.between(start, LocalDate.of(y1 + 1, 1, 1));
        long lastDays = ChronoUnit.DAYS.between(LocalDate.of(y2, 1, 1), end);
        BigDecimal part1 = BigDecimal.valueOf(firstDays).divide(basis(y1), NumericPolicy.DEFAULT_MATH_CONTEXT);
        BigDecimal middle = BigDecimal.valueOf(y2 - y1 - 1);
        BigDecimal part2 = BigDecimal.valueOf(lastDays).divide(basis(y2), NumericPolicy.DEFAULT_MATH_CONTEXT);
        return part1.add(middle, NumericPolicy.DEFAULT_MATH_CONTEXT)
                .add(part2, NumericPolicy.DEFAULT_MATH_CONTEXT);
    }

    private static BigDecimal basis(int year) {
        return Year.isLeap(year) ? DAYS_366 : DAYS_365;
    }
}
