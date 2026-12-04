package com.yubi.bondengine.domain.elasticity;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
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

/**
 * Elasticity fixtures E1-E2 and validation/warning invariants (INV-18, Section 15.3).
 */
class ElasticityEstimatorTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();
    private static final Offset<BigDecimal> TOL_1E6 = Offset.offset(new BigDecimal("1e-6"));
    private static final Offset<BigDecimal> TOL_1E8 = Offset.offset(new BigDecimal("1e-8"));

    @Test
    void fixtureE1NoiseFreeMatchesReference() {
        List<DemandObservation> obs = List.of(
                obs("98", "1062482"),
                obs("99", "1030610"),
                obs("100", "1000000"),
                obs("101", "970590"),
                obs("102", "942322"));
        ElasticityResult res = ElasticityEstimator.estimate(
                obs, List.of(new BigDecimal("99.5"), new BigDecimal("100.5")),
                null, null, null, CALENDARS, false);

        assertThat(res.model()).isEqualTo(ElasticityResult.MODEL_NAME);
        assertThat(res.n()).isEqualTo(5);
        assertThat(res.epsilon()).isCloseTo(new BigDecimal("-2.9999982549"), TOL_1E6);
        assertThat(res.alpha()).isCloseTo(new BigDecimal("27.6310128604"), TOL_1E6);
        assertThat(res.rSquared()).isCloseTo(new BigDecimal("1"), TOL_1E6);
        assertThat(res.standardError()).isCloseTo(new BigDecimal("0.0000063876"), TOL_1E6);
        assertThat(res.classification()).isEqualTo(ElasticityResult.Classification.ELASTIC);
        assertThat(res.arcElasticities()).hasSize(4);
        assertThat(res.projections()).hasSize(2);
        assertThat(res.warnings()).isEmpty();
        assertThat(res.yieldElasticity()).isNull();
        assertThat(res.synthetic()).isFalse();
    }

    @Test
    void fixtureE2NoisyAndBondG1YieldElasticityMatchReference() {
        List<DemandObservation> obs = List.of(
                obs("97.5", "1085000"),
                obs("98.2", "1050000"),
                obs("99.0", "1022000"),
                obs("99.8", "990000"),
                obs("100.5", "968000"),
                obs("101.3", "941000"),
                obs("102.0", "920000"));
        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);

        ElasticityResult res = ElasticityEstimator.estimate(
                obs, List.of(), g1, LocalDate.of(2008, 2, 15),
                new BigDecimal("94.6343616213"), CALENDARS, true);

        assertThat(res.n()).isEqualTo(7);
        assertThat(res.epsilon()).isCloseTo(new BigDecimal("-3.6158077600"), TOL_1E6);
        assertThat(res.alpha()).isCloseTo(new BigDecimal("30.4527638800"), TOL_1E6);
        assertThat(res.rSquared()).isCloseTo(new BigDecimal("0.9980712400"), TOL_1E6);
        assertThat(res.standardError()).isCloseTo(new BigDecimal("0.0710850300"), TOL_1E6);
        assertThat(res.yieldElasticity()).isCloseTo(new BigDecimal("1.6882110289"), TOL_1E6);
        assertThat(res.synthetic()).isTrue();

        BigDecimal firstToLastArc = ElasticityEstimator.arcElasticity(obs.get(0), obs.get(obs.size() - 1));
        assertThat(firstToLastArc).isCloseTo(new BigDecimal("-3.6483790524"), TOL_1E8);
    }

    @Test
    void validationWarningsInelasticUnitAndZeroYieldEdgeCases() {
        // Fewer than 3 observations / distinct prices / non-positive values -> INSUFFICIENT_DEMAND_DATA
        assertThatThrownBy(() -> ElasticityEstimator.estimate(
                List.of(obs("100", "10"), obs("101", "9")), null, null, null, null, CALENDARS, false))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.INSUFFICIENT_DEMAND_DATA);

        assertThatThrownBy(() -> ElasticityEstimator.estimate(
                List.of(obs("100", "10"), obs("100", "11"), obs("101", "9")),
                null, null, null, null, CALENDARS, false))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.INSUFFICIENT_DEMAND_DATA);

        assertThatThrownBy(() -> ElasticityEstimator.estimate(
                List.of(obs("0", "10"), obs("101", "9"), obs("102", "8")),
                null, null, null, null, CALENDARS, false))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.INSUFFICIENT_DEMAND_DATA);

        // Positive slope, small sample (n=3), low fit warnings
        ElasticityResult anomalous = ElasticityEstimator.estimate(
                List.of(obs("90", "100"), obs("100", "90"), obs("110", "120")),
                null, null, null, null, CALENDARS, false);
        assertThat(anomalous.warnings()).contains("LOW_SAMPLE_SIZE", "ANOMALOUS_POSITIVE_ELASTICITY", "LOW_FIT");
        assertThat(anomalous.classification()).isEqualTo(ElasticityResult.Classification.INELASTIC);

        // Unit elasticity (eps == -1)
        ElasticityResult unit = ElasticityEstimator.estimate(
                List.of(obs("10", "100"), obs("20", "50"), obs("40", "25"), obs("50", "20")),
                null, null, null, null, CALENDARS, false);
        assertThat(unit.classification()).isEqualTo(ElasticityResult.Classification.UNIT);

        // Zero-yield bond -> YIELD_ELASTICITY_UNDEFINED warning
        TermSheet parZeroYield = new TermSheet(
                "PAR-ZERO-Y", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        ElasticityResult zeroY = ElasticityEstimator.estimate(
                List.of(obs("10", "100"), obs("20", "50"), obs("40", "25"), obs("50", "20"), obs("80", "12.5")),
                null, parZeroYield, LocalDate.of(2020, 1, 15),
                new BigDecimal("125"), CALENDARS, false);
        assertThat(zeroY.yieldElasticity()).isNull();
        assertThat(zeroY.warnings()).contains("YIELD_ELASTICITY_UNDEFINED");

        // Additional edge branches: null obs, negative qty, invalid projection price, missing settle, ZERO bond, >10k obs
        assertThatThrownBy(() -> ElasticityEstimator.estimate(
                null, null, null, null, null, CALENDARS, false))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> ElasticityEstimator.estimate(
                List.of(obs("98", "10"), obs("99", "-1"), obs("100", "5")),
                null, null, null, null, CALENDARS, false))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> ElasticityEstimator.estimate(
                List.of(obs("98", "100"), obs("99", "90"), obs("100", "80")),
                List.of(BigDecimal.ZERO), null, null, null, CALENDARS, false))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThatThrownBy(() -> ElasticityEstimator.estimate(
                List.of(obs("98", "100"), obs("99", "90"), obs("100", "80")),
                List.of(), parZeroYield, null, BigDecimal.valueOf(100), CALENDARS, false))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThatThrownBy(() -> ElasticityEstimator.arcElasticity(obs("100", "10"), obs("100", "20")))
                .isInstanceOf(DomainException.class);

        TermSheet zeroBond = new TermSheet(
                "ZERO-EL", InstrumentType.ZERO, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                null, List.of(),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        ElasticityResult zeroBondRes = ElasticityEstimator.estimate(
                List.of(obs("98", "100"), obs("98", "100"), obs("99", "90"), obs("100", "80"), obs("101", "70")),
                List.of(), zeroBond, LocalDate.of(2020, 1, 15),
                new BigDecimal("75"), CALENDARS, false);
        assertThat(zeroBondRes.yieldElasticity()).isNotNull();
    }

    private static DemandObservation obs(String p, String q) {
        return new DemandObservation(new BigDecimal(p), new BigDecimal(q));
    }
}
