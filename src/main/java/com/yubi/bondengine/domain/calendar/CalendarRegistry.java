package com.yubi.bondengine.domain.calendar;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves holiday calendars by id, caching classpath CSV calendars (Section 6.3).
 */
public final class CalendarRegistry {

    private static final CalendarRegistry DEFAULT_INSTANCE = new CalendarRegistry();

    private final Map<String, HolidayCalendar> cache = new ConcurrentHashMap<>();

    public CalendarRegistry() {
        cache.put(WeekendCalendar.ID, WeekendCalendar.INSTANCE);
    }

    public static CalendarRegistry defaultRegistry() {
        return DEFAULT_INSTANCE;
    }

    public void register(HolidayCalendar calendar) {
        cache.put(calendar.calendarId(), calendar);
    }

    public HolidayCalendar get(String calendarId) {
        if (calendarId == null || calendarId.isBlank()) {
            throw new DomainException(
                    ErrorCode.CALENDAR_NOT_FOUND,
                    "calendarId must not be blank",
                    "termSheet.calendarId");
        }
        HolidayCalendar existing = cache.get(calendarId);
        if (existing != null) {
            return existing;
        }
        HolidayCalendar loaded = CsvHolidayCalendar.fromClasspath(calendarId);
        HolidayCalendar previous = cache.putIfAbsent(calendarId, loaded);
        return previous != null ? previous : loaded;
    }
}
