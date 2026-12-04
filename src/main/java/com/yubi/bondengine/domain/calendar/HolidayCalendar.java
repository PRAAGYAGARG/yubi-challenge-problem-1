package com.yubi.bondengine.domain.calendar;

import java.time.LocalDate;

/**
 * Holiday calendar contract (Section 6.3).
 */
public interface HolidayCalendar {

    boolean isBusinessDay(LocalDate date);

    String calendarId();

    String versionHash();
}
