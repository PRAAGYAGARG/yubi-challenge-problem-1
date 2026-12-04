package com.yubi.bondengine.domain.calendar;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BusinessDayAdjusterTest {

    @Test
    void weekendVectorsMatchSpec() {
        HolidayCalendar cal = WeekendCalendar.INSTANCE;

        LocalDate sunday = LocalDate.of(2026, 5, 31);
        assertThat(BusinessDayAdjuster.adjust(sunday, BusinessDayConvention.UNADJUSTED, cal))
                .isEqualTo(sunday);
        assertThat(BusinessDayAdjuster.adjust(sunday, BusinessDayConvention.FOLLOWING, cal))
                .isEqualTo(LocalDate.of(2026, 6, 1));
        assertThat(BusinessDayAdjuster.adjust(sunday, BusinessDayConvention.MODIFIED_FOLLOWING, cal))
                .isEqualTo(LocalDate.of(2026, 5, 29));
        assertThat(BusinessDayAdjuster.adjust(sunday, BusinessDayConvention.PRECEDING, cal))
                .isEqualTo(LocalDate.of(2026, 5, 29));

        LocalDate saturday = LocalDate.of(2026, 8, 29);
        assertThat(BusinessDayAdjuster.adjust(saturday, BusinessDayConvention.FOLLOWING, cal))
                .isEqualTo(LocalDate.of(2026, 8, 31));
        assertThat(BusinessDayAdjuster.adjust(saturday, BusinessDayConvention.MODIFIED_FOLLOWING, cal))
                .isEqualTo(LocalDate.of(2026, 8, 31));
        assertThat(BusinessDayAdjuster.adjust(saturday, BusinessDayConvention.PRECEDING, cal))
                .isEqualTo(LocalDate.of(2026, 8, 28));

        LocalDate friday = LocalDate.of(2026, 12, 25);
        for (BusinessDayConvention conv : BusinessDayConvention.values()) {
            assertThat(BusinessDayAdjuster.adjust(friday, conv, cal)).isEqualTo(friday);
        }
    }

    @Test
    void csvCalendarLoadsInSampleAndRejectsUnknown() {
        CalendarRegistry registry = CalendarRegistry.defaultRegistry();
        HolidayCalendar inSample = registry.get("IN-SAMPLE");
        assertThat(inSample.calendarId()).isEqualTo("IN-SAMPLE");
        assertThat(inSample.versionHash()).hasSize(64);
        assertThat(inSample.isBusinessDay(LocalDate.of(2026, 12, 25))).isFalse();
        assertThat(inSample.isBusinessDay(LocalDate.of(2026, 12, 24))).isTrue();
        assertThat(registry.get("IN-SAMPLE")).isSameAs(inSample);
        assertThat(WeekendCalendar.INSTANCE.calendarId()).isEqualTo("WEEKENDS");
        assertThat(WeekendCalendar.INSTANCE.versionHash()).hasSize(64);

        CalendarRegistry customReg = new CalendarRegistry();
        CsvHolidayCalendar custom = new CsvHolidayCalendar("TEST-CAL", Set.of(LocalDate.of(2026, 1, 1)));
        customReg.register(custom);
        assertThat(customReg.get("TEST-CAL")).isSameAs(custom);

        assertThatThrownBy(() -> registry.get("NONEXISTENT-CAL"))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.CALENDAR_NOT_FOUND);

        assertThatThrownBy(() -> registry.get(" "))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.CALENDAR_NOT_FOUND);

        assertThatThrownBy(() -> registry.get("../bad"))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.CALENDAR_NOT_FOUND);

        assertThatThrownBy(() -> new CsvHolidayCalendar("bad/id", Set.of()))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void pathologicalCalendarExceedingMaxStepsRaisesValidationError() {
        Set<LocalDate> block = new HashSet<>();
        LocalDate start = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < 40; i++) {
            block.add(start.plusDays(i));
        }
        CsvHolidayCalendar pathological = new CsvHolidayCalendar("PATHOLOGICAL", block);
        assertThatThrownBy(() -> BusinessDayAdjuster.adjust(
                start, BusinessDayConvention.FOLLOWING, pathological))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }
}
