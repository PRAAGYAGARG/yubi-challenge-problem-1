package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.model.NumericPolicy;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 30/360 US (NASD / bond basis with February rules) (Section 6.2).
 */
public final class Thirty360Us implements DayCount {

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
        int d1 = start.getDayOfMonth();
        int y2 = end.getYear();
        int m2 = end.getMonthValue();
        int d2 = end.getDayOfMonth();

        boolean d1LastFeb = m1 == 2 && d1 == start.lengthOfMonth();
        boolean d2LastFeb = m2 == 2 && d2 == end.lengthOfMonth();

        if (d1LastFeb && d2LastFeb) {
            d2 = 30;
        }
        if (d1LastFeb) {
            d1 = 30;
        }
        if (d2 == 31 && d1 >= 30) {
            d2 = 30;
        }
        if (d1 == 31) {
            d1 = 30;
        }
        return 360L * (y2 - y1) + 30L * (m2 - m1) + (d2 - d1);
    }
}
