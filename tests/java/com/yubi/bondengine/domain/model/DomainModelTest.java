package com.yubi.bondengine.domain.model;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DomainModelTest {

    @Test
    void frequencyConversionsAndValidation() {
        assertThat(Frequency.fromPeriodsPerYear(1)).isEqualTo(Frequency.ANNUAL);
        assertThat(Frequency.fromPeriodsPerYear(2)).isEqualTo(Frequency.SEMI_ANNUAL);
        assertThat(Frequency.fromPeriodsPerYear(4)).isEqualTo(Frequency.QUARTERLY);
        assertThat(Frequency.fromPeriodsPerYear(12)).isEqualTo(Frequency.MONTHLY);
        assertThat(Frequency.QUARTERLY.monthsPerPeriod()).isEqualTo(3);

        assertThatThrownBy(() -> Frequency.fromPeriodsPerYear(3))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void couponRoundingAndNumericPolicy() {
        BigDecimal val = new BigDecimal("2.875");
        assertThat(CouponRounding.NONE.apply(val)).isEqualByComparingTo("2.875");
        assertThat(CouponRounding.CURRENCY_HALF_EVEN.apply(val)).isEqualByComparingTo("2.88");
        assertThat(CouponRounding.CURRENCY_HALF_UP.apply(new BigDecimal("2.865"))).isEqualByComparingTo("2.87");

        NumericPolicy def = NumericPolicy.DEFAULT;
        assertThat(def.mathContext()).isEqualTo(MathContext.DECIMAL128);
        NumericPolicy fast = def.withTier(Tier.FAST).withCouponRounding(CouponRounding.CURRENCY_HALF_EVEN);
        assertThat(fast.tier()).isEqualTo(Tier.FAST);
        assertThat(fast.couponRounding()).isEqualTo(CouponRounding.CURRENCY_HALF_EVEN);

        NumericPolicy custom = new NumericPolicy(
                50, RoundingMode.HALF_UP, 10, 12, 10, 16,
                def.yLo(), def.yHi(), def.yieldTol(), def.priceTol(), def.brentXTol(),
                def.agreeYieldTol(), def.residualTol(), def.oracleSampleRate(),
                CouponRounding.NONE, Tier.EXACT);
        assertThat(custom.mathContext().getPrecision()).isEqualTo(50);

        NumericPolicy custom34 = new NumericPolicy(
                34, RoundingMode.HALF_UP, 10, 12, 10, 16,
                def.yLo(), def.yHi(), def.yieldTol(), def.priceTol(), def.brentXTol(),
                def.agreeYieldTol(), def.residualTol(), def.oracleSampleRate(),
                CouponRounding.NONE, Tier.EXACT);
        assertThat(custom34.mathContext().getRoundingMode()).isEqualTo(RoundingMode.HALF_UP);

        assertThatThrownBy(() -> new NumericPolicy(
                5, RoundingMode.HALF_EVEN, 10, 12, 10, 16,
                def.yLo(), def.yHi(), def.yieldTol(), def.priceTol(), def.brentXTol(),
                def.agreeYieldTol(), def.residualTol(), def.oracleSampleRate(),
                CouponRounding.NONE, Tier.EXACT))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new NumericPolicy(
                101, RoundingMode.HALF_EVEN, 10, 12, 10, 16,
                def.yLo(), def.yHi(), def.yieldTol(), def.priceTol(), def.brentXTol(),
                def.agreeYieldTol(), def.residualTol(), def.oracleSampleRate(),
                CouponRounding.NONE, Tier.EXACT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void termSheetDefaultsNullableFields() {
        LocalDate d = LocalDate.of(2025, 1, 1);
        TermSheet defaulted = new TermSheet(
                "DEF-1", InstrumentType.ZERO, "USD", null, d, d.plusYears(1),
                null, null, com.yubi.bondengine.domain.daycount.DayCountConvention.ACT_365F,
                null, null, false, null, null, null, null);
        assertThat(defaulted.faceValue()).isEqualByComparingTo("100");
        assertThat(defaulted.calendarId()).isEqualTo("WEEKENDS");
        assertThat(defaulted.stubRule()).isEqualTo(StubRule.NONE);
        assertThat(defaulted.couponRounding()).isEqualTo(CouponRounding.NONE);

        TermSheet blankCal = new TermSheet(
                "DEF-2", InstrumentType.ZERO, "USD", BigDecimal.TEN, d, d.plusYears(1),
                null, List.of(), com.yubi.bondengine.domain.daycount.DayCountConvention.ACT_365F,
                com.yubi.bondengine.domain.calendar.BusinessDayConvention.FOLLOWING,
                "   ", true, StubRule.SHORT_FIRST, List.of(), BigDecimal.valueOf(100), CouponRounding.NONE);
        assertThat(blankCal.calendarId()).isEqualTo("WEEKENDS");
    }

    @Test
    void domainExceptionAndCouponPeriodGuards() {
        DomainException ex = new DomainException(ErrorCode.BOND_MATURED, "matured", "settlementDate");
        assertThat(ex.code()).isEqualTo(ErrorCode.BOND_MATURED);
        assertThat(ex.field()).isEqualTo("settlementDate");
        assertThat(ErrorCode.BOND_MATURED.httpStatus()).isEqualTo(422);
        assertThat(ErrorCode.BOND_MATURED.defaultTitle()).isEqualTo("Bond matured");

        LocalDate d = LocalDate.of(2025, 1, 1);
        assertThatThrownBy(() -> new CouponPeriod(
                0, d, d.plusMonths(6), d.plusMonths(6),
                BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.TEN,
                BigDecimal.ZERO, BigDecimal.TEN, BigDecimal.TEN))
                .isInstanceOf(IllegalArgumentException.class);

        Schedule s = new Schedule(List.of(), BigDecimal.TEN, "hash");
        assertThat(s.faceValue()).isEqualByComparingTo("10");
        assertThat(s.termSheetHash()).isEqualTo("hash");
        assertThat(PricingMode.values()).hasSize(4);
    }
}
