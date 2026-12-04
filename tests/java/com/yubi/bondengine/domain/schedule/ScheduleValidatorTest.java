package com.yubi.bondengine.domain.schedule;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScheduleValidatorTest {

    private static TermSheet sheet(
            String instrumentId,
            InstrumentType type,
            String currency,
            BigDecimal faceValue,
            LocalDate issueDate,
            LocalDate maturityDate,
            Frequency frequency,
            List<RateStep> rates,
            DayCountConvention dayCount,
            StubRule stubRule,
            List<AmortStep> amort,
            BigDecimal redemption) {
        return new TermSheet(
                instrumentId,
                type,
                currency,
                faceValue,
                issueDate,
                maturityDate,
                frequency,
                rates,
                dayCount,
                BusinessDayConvention.UNADJUSTED,
                "WEEKENDS",
                false,
                stubRule,
                amort,
                redemption,
                CouponRounding.NONE);
    }

    private static TermSheet validBase(InstrumentType type, Frequency freq, List<RateStep> rates,
            DayCountConvention dc, StubRule stub, List<AmortStep> amort) {
        return sheet("BOND-VAL-1", type, "USD", new BigDecimal("100"),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                freq, rates, dc, stub, amort, new BigDecimal("100"));
    }

    @Test
    void rejectsNullOrInvalidIdentifiersAndBounds() {
        DomainException nullEx = assertThrows(DomainException.class, () -> ScheduleValidator.validate(null));
        assertEquals(ErrorCode.VALIDATION_ERROR, nullEx.code());

        List<RateStep> oneRate = List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05")));

        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                sheet("bad id with spaces", InstrumentType.FIXED, "USD", new BigDecimal("100"),
                        LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                        Frequency.SEMI_ANNUAL, oneRate, DayCountConvention.THIRTY_360_US,
                        StubRule.NONE, List.of(), new BigDecimal("100"))));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                sheet("BOND-1", InstrumentType.FIXED, "us", new BigDecimal("100"),
                        LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                        Frequency.SEMI_ANNUAL, oneRate, DayCountConvention.THIRTY_360_US,
                        StubRule.NONE, List.of(), new BigDecimal("100"))));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                sheet("BOND-1", InstrumentType.FIXED, "USD", BigDecimal.ZERO,
                        LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                        Frequency.SEMI_ANNUAL, oneRate, DayCountConvention.THIRTY_360_US,
                        StubRule.NONE, List.of(), new BigDecimal("100"))));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                sheet("BOND-1", InstrumentType.FIXED, "USD", new BigDecimal("100"),
                        LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                        Frequency.SEMI_ANNUAL, oneRate, DayCountConvention.THIRTY_360_US,
                        StubRule.NONE, List.of(), new BigDecimal("1001"))));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                sheet("BOND-1", InstrumentType.FIXED, "USD", new BigDecimal("100"),
                        LocalDate.of(2020, 1, 15), LocalDate.of(2020, 1, 15),
                        Frequency.SEMI_ANNUAL, oneRate, DayCountConvention.THIRTY_360_US,
                        StubRule.NONE, List.of(), new BigDecimal("100"))));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                sheet("BOND-1", InstrumentType.FIXED, "USD", new BigDecimal("100"),
                        LocalDate.of(2020, 1, 15), LocalDate.of(2125, 1, 15),
                        Frequency.SEMI_ANNUAL, oneRate, DayCountConvention.THIRTY_360_US,
                        StubRule.NONE, List.of(), new BigDecimal("100"))));

        DomainException icmaLongStub = assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.FIXED, Frequency.SEMI_ANNUAL, oneRate,
                        DayCountConvention.ACT_ACT_ICMA, StubRule.LONG_FIRST, List.of())));
        assertEquals(ErrorCode.UNSUPPORTED_COMBINATION, icmaLongStub.code());
    }

    @Test
    void rejectsTypeMismatchesAndInvalidRateOrAmortizationSteps() {
        List<RateStep> oneRate = List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05")));

        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.ZERO, Frequency.ANNUAL, oneRate,
                        DayCountConvention.THIRTY_360_US, StubRule.NONE, List.of())));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.ZERO, null, oneRate,
                        DayCountConvention.THIRTY_360_US, StubRule.NONE, List.of())));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.ZERO, null, List.of(),
                        DayCountConvention.THIRTY_360_US, StubRule.NONE,
                        List.of(new AmortStep(LocalDate.of(2022, 1, 15), new BigDecimal("50"))))));

        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.FIXED, null, oneRate,
                        DayCountConvention.THIRTY_360_US, StubRule.NONE, List.of())));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.STEP_UP, Frequency.SEMI_ANNUAL, oneRate,
                        DayCountConvention.THIRTY_360_US, StubRule.NONE, List.of())));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.AMORTIZING, Frequency.SEMI_ANNUAL, List.of(),
                        DayCountConvention.THIRTY_360_US, StubRule.NONE, List.of())));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.FIXED, Frequency.SEMI_ANNUAL, oneRate,
                        DayCountConvention.THIRTY_360_US, StubRule.NONE,
                        List.of(new AmortStep(LocalDate.of(2022, 1, 15), new BigDecimal("50"))))));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.FIXED, Frequency.SEMI_ANNUAL,
                        List.of(new RateStep(LocalDate.of(2021, 1, 15), new BigDecimal("0.05"))),
                        DayCountConvention.THIRTY_360_US, StubRule.NONE, List.of())));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.STEP_UP, Frequency.SEMI_ANNUAL,
                        List.of(
                                new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05")),
                                new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.06"))),
                        DayCountConvention.THIRTY_360_US, StubRule.NONE, List.of())));
        assertThrows(DomainException.class, () -> ScheduleValidator.validate(
                validBase(InstrumentType.AMORTIZING, Frequency.SEMI_ANNUAL, oneRate,
                        DayCountConvention.THIRTY_360_US, StubRule.NONE,
                        List.of(new AmortStep(LocalDate.of(2025, 1, 15), new BigDecimal("100"))))));
    }
}
