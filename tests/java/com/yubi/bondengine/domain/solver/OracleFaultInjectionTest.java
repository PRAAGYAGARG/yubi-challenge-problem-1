package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.pricing.Accrual;
import com.yubi.bondengine.domain.pricing.Remaining;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.List;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Fault-injection tests proving the dual-solver oracle catches and recovers from faulty primary solvers (INV-10, Section 8.7).
 */
class OracleFaultInjectionTest {

    private static final Offset<BigDecimal> TOL_1E12 = Offset.offset(new BigDecimal("1e-12"));

    @Test
    void faultyPrimaryAdding1e6TriggersDivergedAndReturnsBrent() {
        Fixture f = fixture();
        YieldSolver realNewton = new NewtonSolver();
        YieldSolver faultyPlus1e6 = ctx -> {
            SolveResult r = realNewton.solve(ctx);
            return SolveResult.success(r.root().add(new BigDecimal("1e-6")), r.iterations());
        };

        DualSolverOracle oracle = new DualSolverOracle(faultyPlus1e6, new BrentSolver());
        OracleResult out = oracle.solve(
                f.rem(), f.out(), f.targetDirty(), f.guess(), NumericPolicy.DEFAULT, OracleMode.ALWAYS, null)
                .oracleResult();

        assertThat(out.verdict()).isEqualTo(OracleVerdict.DIVERGED);
        assertThat(out.yield()).isCloseTo(out.brent().root(), TOL_1E12);
        assertThat(out.yield().subtract(out.newton().root()).abs()).isGreaterThan(new BigDecimal("5e-7"));
    }

    @Test
    void faultyPrimaryReturningNonConvergedOrSingleIterationTriggersFallbackToBrent() {
        Fixture f = fixture();
        YieldSolver failingPrimary = ctx -> SolveResult.failure(1, "INJECTED_NAN");

        DualSolverOracle alwaysOracle = new DualSolverOracle(failingPrimary, new BrentSolver());
        OracleResult outAlways = alwaysOracle.solve(
                f.rem(), f.out(), f.targetDirty(), f.guess(), NumericPolicy.DEFAULT, OracleMode.ALWAYS, null)
                .oracleResult();
        assertThat(outAlways.verdict()).isEqualTo(OracleVerdict.NEWTON_FAILED_BRENT_USED);
        assertThat(outAlways.yield()).isCloseTo(outAlways.brent().root(), TOL_1E12);

        OracleResult outOff = alwaysOracle.solve(
                f.rem(), f.out(), f.targetDirty(), f.guess(), NumericPolicy.DEFAULT, OracleMode.OFF, null)
                .oracleResult();
        assertThat(outOff.verdict()).isEqualTo(OracleVerdict.NEWTON_FAILED_BRENT_USED);
        assertThat(outOff.yield()).isCloseTo(outOff.brent().root(), TOL_1E12);

        // One-iteration truncated Newton diverges from true root on non-par bond -> DIVERGED
        YieldSolver oneIterPrimary = ctx -> SolveResult.success(new BigDecimal("0.058"), 1);
        DualSolverOracle oneIterOracle = new DualSolverOracle(oneIterPrimary, new BrentSolver());
        OracleResult outTrunc = oneIterOracle.solve(
                f.rem(), f.out(), f.targetDirty(), f.guess(), NumericPolicy.DEFAULT, OracleMode.ALWAYS, null)
                .oracleResult();
        assertThat(outTrunc.verdict()).isEqualTo(OracleVerdict.DIVERGED);
        assertThat(outTrunc.yield()).isCloseTo(outTrunc.brent().root(), TOL_1E12);
    }

    @Test
    void bothFailedOrVerifierFailedInAlwaysModeThrowsSolverFailure() {
        Fixture f = fixture();
        YieldSolver fail = ctx -> SolveResult.failure(1, "INJECTED_FAIL");
        DualSolverOracle oracle = new DualSolverOracle(fail, fail);

        assertThatThrownBy(() -> oracle.solve(
                f.rem(), f.out(), f.targetDirty(), f.guess(), NumericPolicy.DEFAULT, OracleMode.ALWAYS, null))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.SOLVER_FAILURE);

        assertThatThrownBy(() -> oracle.solve(
                f.rem(), f.out(), f.targetDirty(), f.guess(), NumericPolicy.DEFAULT, OracleMode.OFF, null))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.SOLVER_FAILURE);

        DualSolverOracle brentFailsOracle = new DualSolverOracle(new NewtonSolver(), fail);
        assertThatThrownBy(() -> brentFailsOracle.solve(
                f.rem(), f.out(), f.targetDirty(), f.guess(), NumericPolicy.DEFAULT, OracleMode.ALWAYS, null))
                .isInstanceOf(DomainException.class)
                .extracting(ex -> ((DomainException) ex).code())
                .isEqualTo(ErrorCode.SOLVER_FAILURE);
    }

    private static Fixture fixture() {
        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule sched = ScheduleGenerator.generate(g1, CalendarRegistry.defaultRegistry());
        LocalDate settle = LocalDate.of(2008, 2, 15);
        Remaining rem = Remaining.compute(g1, sched, settle, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        BigDecimal out = Accrual.outstandingAtSettlement(g1, settle, MathContext.DECIMAL128);
        return new Fixture(rem, out, new BigDecimal("96.0718616213"), new BigDecimal("0.0575"));
    }

    record Fixture(Remaining rem, BigDecimal out, BigDecimal targetDirty, BigDecimal guess) {
    }
}
