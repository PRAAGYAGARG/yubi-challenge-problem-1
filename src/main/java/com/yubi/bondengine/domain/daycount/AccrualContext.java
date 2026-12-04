package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.model.Frequency;
import java.time.LocalDate;

/**
 * Context passed to {@link DayCount#fraction(LocalDate, LocalDate, AccrualContext)},
 * carrying the reference coupon period and frequency required by {@code ACT_ACT_ICMA} (Section 6.2).
 */
public record AccrualContext(
        LocalDate refStart,
        LocalDate refEnd,
        Frequency frequency) {

    public static final AccrualContext EMPTY = new AccrualContext(null, null, null);

    public static AccrualContext of(Frequency frequency) {
        return new AccrualContext(null, null, frequency);
    }

    public static AccrualContext of(LocalDate refStart, LocalDate refEnd, Frequency frequency) {
        return new AccrualContext(refStart, refEnd, frequency);
    }
}
