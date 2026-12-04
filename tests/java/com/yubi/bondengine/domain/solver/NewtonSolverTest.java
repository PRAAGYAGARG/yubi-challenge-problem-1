package com.yubi.bondengine.domain.solver;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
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

class NewtonSolverTest {

    private static final CalendarRegistry CALENDARS = CalendarRegistry.defaultRegistry();

    @Test
    void convergesOnG1AndSafeguardsExtremeInitialGuesses() {
        TermSheet g1 = new TermSheet(
                "EXCEL-PARITY-1", InstrumentType.FIXED, "USD", BigDecimal.valueOf(100),
                LocalDate.of(2007, 11, 15), LocalDate.of(2017, 11, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2007, 11, 15), new BigDecimal("0.0575"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                BigDecimal.valueOf(100), CouponRounding.NONE);
        Schedule schedule = ScheduleGenerator.generate(g1, CALENDARS);
        LocalDate settle = LocalDate.of(2008, 2, 15);
        Remaining rem = Remaining.compute(g1, schedule, settle, Frequency.SEMI_ANNUAL, MathContext.DECIMAL128);
        BigDecimal outstanding = Accrual.outstandingAtSettlement(g1, settle, MathContext.DECIMAL128);

        NewtonSolver solver = new NewtonSolver();
        SolveResult res = solver.solve(new YieldSolver.SolverContext(
                rem, outstanding, new BigDecimal("96.0718616213"), new BigDecimal("0.0575"), NumericPolicy.DEFAULT));
        assertThat(res.converged()).isTrue();
        assertThat(res.root()).isCloseTo(new BigDecimal("0.065"), Offset.offset(new BigDecimal("1e-10")));

        // Extreme initial guess triggers bracket safeguard and still converges cleanly
        SolveResult extreme = solver.solve(new YieldSolver.SolverContext(
                rem, outstanding, new BigDecimal("96.0718616213"), new BigDecimal("9.99"), NumericPolicy.DEFAULT));
        assertThat(extreme.converged()).isTrue();
        assertThat(extreme.root()).isCloseTo(new BigDecimal("0.065"), Offset.offset(new BigDecimal("1e-10")));

        // Null initialGuess defaults to 0.05
        SolveResult nullGuess = solver.solve(new YieldSolver.SolverContext(
                rem, outstanding, new BigDecimal("96.0718616213"), null, NumericPolicy.DEFAULT));
        assertThat(nullGuess.converged()).isTrue();

        // Low-price safeguard near yLo and unreachable target
        SolveResult lowSafeguard = solver.solve(new YieldSolver.SolverContext(
                rem, outstanding, new BigDecimal("96.0718616213"), new BigDecimal("-0.4999"), NumericPolicy.DEFAULT));
        assertThat(lowSafeguard.converged()).isTrue();

        SolveResult unreachable = solver.solve(new YieldSolver.SolverContext(
                rem, outstanding, new BigDecimal("1000000"), new BigDecimal("0.05"), NumericPolicy.DEFAULT));
        assertThat(unreachable.converged()).isFalse();
        assertThat(unreachable.failureReason()).isNotBlank();
    }
}
