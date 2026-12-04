package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.model.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property tests for day-count conventions (INV-12).
 */
class DayCountPropertyTest {

    private static final BigDecimal TOL = new BigDecimal("1e-30");

    @Property(tries = 500)
    void fractionsAreNonNegativeForAllConventions(
            @ForAll("orderedPair") DatePair pair,
            @ForAll DayCountConvention convention) {
        AccrualContext ctx = AccrualContext.of(pair.start(), pair.start().plusMonths(6), Frequency.SEMI_ANNUAL);
        BigDecimal f = convention.fraction(pair.start(), pair.end(), ctx);
        assertThat(f).isGreaterThanOrEqualTo(BigDecimal.ZERO);
    }

    @Property(tries = 500)
    void actualConventionsAreAdditiveOverSplitPoints(@ForAll("orderedTriple") DateTriple triple) {
        for (DayCountConvention conv : new DayCountConvention[]{
                DayCountConvention.ACT_360,
                DayCountConvention.ACT_365F,
                DayCountConvention.ACT_ACT_ISDA}) {
            BigDecimal whole = conv.fraction(triple.a(), triple.c(), AccrualContext.EMPTY);
            BigDecimal left = conv.fraction(triple.a(), triple.b(), AccrualContext.EMPTY);
            BigDecimal right = conv.fraction(triple.b(), triple.c(), AccrualContext.EMPTY);
            assertThat(left.add(right).subtract(whole).abs()).isLessThan(TOL);
        }
    }

    @Provide
    Arbitrary<DatePair> orderedPair() {
        Arbitrary<LocalDate> dates = Arbitraries.integers().between(0, 15000)
                .map(d -> LocalDate.of(2000, 1, 1).plusDays(d));
        return Combinators.combine(dates, Arbitraries.integers().between(0, 1500))
                .as((s, len) -> new DatePair(s, s.plusDays(len)));
    }

    @Provide
    Arbitrary<DateTriple> orderedTriple() {
        Arbitrary<LocalDate> dates = Arbitraries.integers().between(0, 15000)
                .map(d -> LocalDate.of(2000, 1, 1).plusDays(d));
        return Combinators.combine(
                        dates,
                        Arbitraries.integers().between(0, 750),
                        Arbitraries.integers().between(0, 750))
                .as((a, d1, d2) -> new DateTriple(a, a.plusDays(d1), a.plusDays(d1 + d2)));
    }

    record DatePair(LocalDate start, LocalDate end) {
    }

    record DateTriple(LocalDate a, LocalDate b, LocalDate c) {
    }
}
