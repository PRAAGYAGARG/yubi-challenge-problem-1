package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DayCountVectorsTest {

    @Test
    void thirty360UsAndEurobondDayVectorsMatchSpec() {
        assertDays("2024-01-31", "2024-02-29", 29, 29);
        assertDays("2023-02-28", "2023-03-31", 30, 32);
        assertDays("2024-02-29", "2024-08-31", 180, 181);
        assertDays("2023-01-31", "2023-03-01", 31, 31);
        assertDays("2024-02-29", "2025-02-28", 360, 359);
        assertDays("2020-02-29", "2020-03-31", 30, 31);
    }

    @Test
    void exactDayCountFractionVectorsMatchSpec() {
        assertFraction(DayCountConvention.ACT_ACT_ISDA, "2003-11-01", "2004-05-01",
                AccrualContext.EMPTY, "0.4977243806");
        assertFraction(DayCountConvention.ACT_ACT_ISDA, "2023-12-15", "2024-03-15",
                AccrualContext.EMPTY, "0.2487611348");
        assertFraction(DayCountConvention.ACT_ACT_ISDA, "2024-02-28", "2024-03-01",
                AccrualContext.EMPTY, "0.0054644809");
        assertFraction(DayCountConvention.ACT_365F, "2024-02-28", "2024-03-01",
                AccrualContext.EMPTY, "0.0054794521");
        assertFraction(DayCountConvention.ACT_ACT_ICMA, "2024-01-15", "2024-04-15",
                AccrualContext.of(LocalDate.of(2024, 1, 15), LocalDate.of(2024, 7, 15), Frequency.SEMI_ANNUAL),
                "0.25");
        assertFraction(DayCountConvention.THIRTY_360_US, "2024-01-31", "2024-02-29",
                AccrualContext.EMPTY, "0.0805555556");
    }

    @Test
    void equalDatesReturnZeroAndReversedDatesThrowValidationError() {
        LocalDate d = LocalDate.of(2025, 6, 15);
        for (DayCountConvention conv : DayCountConvention.values()) {
            AccrualContext ctx = AccrualContext.of(d, d.plusMonths(6), Frequency.SEMI_ANNUAL);
            assertThat(conv.fraction(d, d, ctx)).isEqualByComparingTo(BigDecimal.ZERO);
            assertThatThrownBy(() -> conv.fraction(d.plusDays(1), d, ctx))
                    .isInstanceOf(DomainException.class)
                    .extracting(ex -> ((DomainException) ex).code())
                    .isEqualTo(ErrorCode.VALIDATION_ERROR);
        }
    }

    @Test
    void act360AndIcmaValidationEdgeCases() {
        BigDecimal f360 = DayCountConvention.ACT_360.fraction(
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 7, 1), AccrualContext.EMPTY);
        assertThat(f360).isCloseTo(new BigDecimal("0.5055555556"), org.assertj.core.data.Offset.offset(new BigDecimal("1e-9")));

        assertThatThrownBy(() -> DayCountConvention.ACT_ACT_ICMA.fraction(
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 4, 1), AccrualContext.EMPTY))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    private static void assertDays(String start, String end, long expectedUs, long expectedEuro) {
        LocalDate s = LocalDate.parse(start);
        LocalDate e = LocalDate.parse(end);
        assertThat(Thirty360Us.daysBetween(s, e)).isEqualTo(expectedUs);
        assertThat(ThirtyE360.daysBetween(s, e)).isEqualTo(expectedEuro);
    }

    private static void assertFraction(
            DayCountConvention convention,
            String start,
            String end,
            AccrualContext ctx,
            String expected) {
        BigDecimal actual = convention.fraction(LocalDate.parse(start), LocalDate.parse(end), ctx);
        assertThat(actual).isCloseTo(
                new BigDecimal(expected),
                org.assertj.core.data.Offset.offset(new BigDecimal("1e-9")));
    }
}
