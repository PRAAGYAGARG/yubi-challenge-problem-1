package com.yubi.bondengine.domain.pricing;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.marketdata.CurvePoint;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurvePricingTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();
    private static final Offset<BigDecimal> TOL = Offset.offset(new BigDecimal("1e-8"));

    @Test
    void goldenG7CurvePricingZeroAndHundredBpsSpread() {
        TermSheet g2 = new TermSheet(
                "G7", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.10"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);

        ZeroCurve flatCurve = new ZeroCurve("USD-ZERO", "USD", List.of(
                new CurvePoint(new BigDecimal("1"), new BigDecimal("0.05")),
                new CurvePoint(new BigDecimal("10"), new BigDecimal("0.05"))));

        PricingResult zeroSpread = PricingEngine.price(
                PricingRequest.forCurve(g2, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                        flatCurve, 1L, "h1", BigDecimal.ZERO, NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(zeroSpread.dirtyPrice()).isCloseTo(new BigDecimal("121.5453736106"), TOL);
        assertThat(zeroSpread.accruedInterest()).isEqualByComparingTo("0");
        assertThat(zeroSpread.yield()).isNull();
        assertThat(zeroSpread.risk()).isNull();

        PricingResult plus100Bps = PricingEngine.price(
                PricingRequest.forCurve(g2, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                        flatCurve, 1L, "h1", new BigDecimal("100"), NumericPolicy.DEFAULT),
                CALENDARS).result();
        assertThat(plus100Bps.dirtyPrice()).isCloseTo(new BigDecimal("116.6068130423"), TOL);

        PricingRequest nullCurveReq = new PricingRequest(
                g2, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL,
                com.yubi.bondengine.domain.model.PricingMode.CURVE,
                null, null, null, "MISSING", null, null, null, null,
                NumericPolicy.DEFAULT, com.yubi.bondengine.domain.solver.OracleMode.ALWAYS, false, false);
        assertThatThrownBy(() -> PricingEngine.price(nullCurveReq, CALENDARS))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.CURVE_NOT_FOUND);
    }

    @Test
    void curveInterpolationAndValidationRules() {
        ZeroCurve sloped = new ZeroCurve("SLOPE", "INR", List.of(
                new CurvePoint(new BigDecimal("1"), new BigDecimal("0.04")),
                new CurvePoint(new BigDecimal("5"), new BigDecimal("0.08"))));
        assertThat(com.yubi.bondengine.domain.marketdata.CurveInterpolator.interpolate(
                sloped, new BigDecimal("0.5"), NumericPolicy.DEFAULT_MATH_CONTEXT))
                .isEqualByComparingTo("0.04");
        assertThat(com.yubi.bondengine.domain.marketdata.CurveInterpolator.interpolate(
                sloped, new BigDecimal("3"), NumericPolicy.DEFAULT_MATH_CONTEXT))
                .isEqualByComparingTo("0.06");
        assertThat(com.yubi.bondengine.domain.marketdata.CurveInterpolator.interpolate(
                sloped, new BigDecimal("10"), NumericPolicy.DEFAULT_MATH_CONTEXT))
                .isEqualByComparingTo("0.08");

        assertThatThrownBy(() -> new ZeroCurve("BAD", "INR", List.of()))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThatThrownBy(() -> new ZeroCurve("BAD", "INR", List.of(
                new CurvePoint(new BigDecimal("2"), new BigDecimal("0.05")),
                new CurvePoint(new BigDecimal("1"), new BigDecimal("0.05")))))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> new ZeroCurve("BAD", "INR", List.of(
                new CurvePoint(BigDecimal.ZERO, new BigDecimal("0.05")))))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> new ZeroCurve("BAD", "INR", List.of(
                new CurvePoint(BigDecimal.ONE, new BigDecimal("11")))))
                .isInstanceOf(DomainException.class);
    }
}
