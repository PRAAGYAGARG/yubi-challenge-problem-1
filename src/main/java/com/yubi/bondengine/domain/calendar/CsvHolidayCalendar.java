package com.yubi.bondengine.domain.calendar;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.schedule.TermSheetHasher;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * CSV-backed holiday calendar loaded from classpath {@code calendars/<ID>.csv} (Section 6.3).
 */
public final class CsvHolidayCalendar implements HolidayCalendar {

    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]+");

    private final String calendarId;
    private final Set<LocalDate> holidays;
    private final String versionHash;

    public CsvHolidayCalendar(String calendarId, Set<LocalDate> holidays) {
        Objects.requireNonNull(calendarId, "calendarId");
        if (!VALID_ID.matcher(calendarId).matches()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Invalid calendarId: " + calendarId,
                    "termSheet.calendarId");
        }
        NavigableSet<LocalDate> sorted = new TreeSet<>(Objects.requireNonNull(holidays, "holidays"));
        this.calendarId = calendarId;
        this.holidays = Collections.unmodifiableSet(sorted);
        String canonicalDates = sorted.stream()
                .map(LocalDate::toString)
                .collect(Collectors.joining("\n"));
        this.versionHash = TermSheetHasher.sha256Hex(calendarId + "\n" + canonicalDates);
    }

    public static CsvHolidayCalendar fromClasspath(String calendarId) {
        if (calendarId == null || !VALID_ID.matcher(calendarId).matches()) {
            throw new DomainException(
                    ErrorCode.CALENDAR_NOT_FOUND,
                    "Unknown calendarId: " + calendarId,
                    "termSheet.calendarId");
        }
        String resourcePath = "calendars/" + calendarId + ".csv";
        InputStream stream = CsvHolidayCalendar.class.getClassLoader().getResourceAsStream(resourcePath);
        if (stream == null) {
            throw new DomainException(
                    ErrorCode.CALENDAR_NOT_FOUND,
                    "Calendar not found: " + calendarId,
                    "termSheet.calendarId");
        }
        NavigableSet<LocalDate> dates = new TreeSet<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String raw;
            while ((raw = reader.readLine()) != null) {
                int commentIdx = raw.indexOf('#');
                String cleaned = (commentIdx >= 0 ? raw.substring(0, commentIdx) : raw).trim();
                if (!cleaned.isEmpty()) {
                    dates.add(LocalDate.parse(cleaned));
                }
            }
        } catch (IOException | DateTimeParseException ex) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Invalid holiday calendar file " + resourcePath + ": " + ex.getMessage(),
                    "termSheet.calendarId");
        }
        return new CsvHolidayCalendar(calendarId, dates);
    }

    @Override
    public boolean isBusinessDay(LocalDate date) {
        DayOfWeek dow = date.getDayOfWeek();
        if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
            return false;
        }
        return !holidays.contains(date);
    }

    @Override
    public String calendarId() {
        return calendarId;
    }

    @Override
    public String versionHash() {
        return versionHash;
    }

    public Set<LocalDate> holidays() {
        return holidays;
    }
}
