package com.yubi.bondengine.domain.calendar;

import java.time.LocalDate;

/**
 * Holiday calendar contract.
 */
public interface HolidayCalendar {

    boolean isBusinessDay(LocalDate date);

    String calendarId();

    String versionHash();
}
