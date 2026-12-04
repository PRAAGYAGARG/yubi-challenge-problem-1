package com.yubi.bondengine.domain.calendar;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Adjusts dates according to a {@link BusinessDayConvention} and {@link HolidayCalendar} (Section 6.3).
 */
public final class BusinessDayAdjuster {

    public static final int MAX_STEPS = 31;

    private BusinessDayAdjuster() {
    }

    public static LocalDate adjust(LocalDate date, BusinessDayConvention convention, HolidayCalendar calendar) {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(convention, "convention");
        Objects.requireNonNull(calendar, "calendar");

        return switch (convention) {
            case UNADJUSTED -> date;
            case FOLLOWING -> stepUntilBusinessDay(date, 1, calendar);
            case PRECEDING -> stepUntilBusinessDay(date, -1, calendar);
            case MODIFIED_FOLLOWING -> {
                LocalDate following = stepUntilBusinessDay(date, 1, calendar);
                if (following.getMonth() != date.getMonth() || following.getYear() != date.getYear()) {
                    yield stepUntilBusinessDay(date, -1, calendar);
                }
                yield following;
            }
        };
    }

    private static LocalDate stepUntilBusinessDay(LocalDate start, int deltaDays, HolidayCalendar calendar) {
        LocalDate current = start;
        for (int step = 0; step <= MAX_STEPS; step++) {
            if (calendar.isBusinessDay(current)) {
                return current;
            }
            current = current.plusDays(deltaDays);
        }
        throw new DomainException(
                ErrorCode.VALIDATION_ERROR,
                "No business day found within " + MAX_STEPS + " days of " + start
                        + " on calendar " + calendar.calendarId(),
                "termSheet.businessDayConvention");
    }
}
