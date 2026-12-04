package com.yubi.bondengine.domain.calendar;

import com.yubi.bondengine.domain.schedule.TermSheetHasher;
import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * Calendar treating Saturdays and Sundays as non-business days (Section 6.3).
 */
public final class WeekendCalendar implements HolidayCalendar {

    public static final String ID = "WEEKENDS";
    public static final WeekendCalendar INSTANCE = new WeekendCalendar();
    private static final String VERSION_HASH = TermSheetHasher.sha256Hex(ID);

    private WeekendCalendar() {
    }

    @Override
    public boolean isBusinessDay(LocalDate date) {
        DayOfWeek dow = date.getDayOfWeek();
        return dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY;
    }

    @Override
    public String calendarId() {
        return ID;
    }

    @Override
    public String versionHash() {
        return VERSION_HASH;
    }
}
