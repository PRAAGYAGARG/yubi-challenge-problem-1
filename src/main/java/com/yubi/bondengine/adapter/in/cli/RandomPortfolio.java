package com.yubi.bondengine.adapter.in.cli;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.solver.OracleMode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Deterministic bond portfolio generator across all instrument types, day counts, BDCs, and stubs (Section 15.3, 15.5).
 */
public final class RandomPortfolio {

    private static final InstrumentType[] TYPES = InstrumentType.values();
    private static final DayCountConvention[] DAY_COUNTS = DayCountConvention.values();
    private static final BusinessDayConvention[] BDCS = BusinessDayConvention.values();
    private static final Frequency[] COUPON_FREQS = {
            Frequency.ANNUAL, Frequency.SEMI_ANNUAL, Frequency.QUARTERLY, Frequency.MONTHLY
    };
    private static final StubRule[] STUBS = StubRule.values();
    private static final String[] CALENDARS = {"WEEKENDS", "IN-SAMPLE"};

    private RandomPortfolio() {
    }

    public static List<PricingRequest> generate(long seed, int count, CalendarRegistry calendars) {
        SplittableRandom rng = new SplittableRandom(seed);
        List<PricingRequest> requests = new ArrayList<>(count);
        int attempt = 0;

        while (requests.size() < count) {
            attempt++;
            InstrumentType type = TYPES[rng.nextInt(TYPES.length)];
            DayCountConvention dc = DAY_COUNTS[rng.nextInt(DAY_COUNTS.length)];
            BusinessDayConvention bdc = BDCS[rng.nextInt(BDCS.length)];
            String calId = CALENDARS[rng.nextInt(CALENDARS.length)];
            boolean eom = rng.nextBoolean();

            StubRule stub = type == InstrumentType.ZERO
                    ? StubRule.NONE
                    : STUBS[rng.nextInt(STUBS.length)];
            if (dc == DayCountConvention.ACT_ACT_ICMA
                    && (stub == StubRule.LONG_FIRST || stub == StubRule.LONG_LAST)) {
                stub = StubRule.SHORT_FIRST;
            }

            Frequency freq = type == InstrumentType.ZERO
                    ? null
                    : COUPON_FREQS[rng.nextInt(COUPON_FREQS.length)];
            Frequency compFreq = freq != null ? freq : Frequency.SEMI_ANNUAL;

            int issueYear = rng.nextInt(2018, 2026);
            int issueMonth = rng.nextInt(1, 13);
            int issueDay = eom
                    ? LocalDate.of(issueYear, issueMonth, 1).lengthOfMonth()
                    : Math.min(rng.nextInt(1, 29), LocalDate.of(issueYear, issueMonth, 1).lengthOfMonth());
            LocalDate issueDate = LocalDate.of(issueYear, issueMonth, issueDay);

            int tenorYears = rng.nextInt(2, 11);
            int extraMonths = (stub == StubRule.NONE || freq == null) ? 0 : rng.nextInt(1, 4);
            LocalDate rawMat = issueDate.plusYears(tenorYears).plusMonths(extraMonths);
            LocalDate maturityDate = eom
                    ? rawMat.withDayOfMonth(rawMat.lengthOfMonth())
                    : rawMat;

            BigDecimal baseRate = BigDecimal.valueOf(rng.nextLong(250L, 1201L), 4);
            List<RateStep> rates = switch (type) {
                case ZERO -> List.of();
                case FIXED, AMORTIZING -> List.of(new RateStep(issueDate, baseRate));
                case STEP_UP -> List.of(
                        new RateStep(issueDate, baseRate),
                        new RateStep(issueDate.plusYears(Math.max(1, tenorYears / 2)),
                                baseRate.add(new BigDecimal("0.0125"))));
            };

            BigDecimal face = rng.nextInt(10) == 0 ? BigDecimal.valueOf(1000) : BigDecimal.valueOf(100);
            BigDecimal redemption = rng.nextInt(8) == 0 ? new BigDecimal("105") : BigDecimal.valueOf(100);

            List<AmortStep> amort = List.of();
            if (type == InstrumentType.AMORTIZING) {
                TermSheet probe = new TermSheet(
                        "RND-" + attempt,
                        InstrumentType.FIXED,
                        calId.equals("IN-SAMPLE") ? "INR" : "USD",
                        face,
                        issueDate,
                        maturityDate,
                        freq,
                        rates,
                        dc,
                        bdc,
                        calId,
                        eom,
                        stub,
                        List.of(),
                        redemption,
                        CouponRounding.NONE);
                Schedule probeSched = ScheduleGenerator.generate(probe, calendars.get(calId));
                List<CouponPeriod> probePeriods = probeSched.periods();
                if (probePeriods.size() >= 2) {
                    LocalDate amortDate = probePeriods.get(probePeriods.size() / 2 - 1).accrualEnd();
                    if (amortDate.isBefore(maturityDate)) {
                        amort = List.of(new AmortStep(amortDate, new BigDecimal("0.30")));
                    } else {
                        type = InstrumentType.FIXED;
                    }
                } else {
                    type = InstrumentType.FIXED;
                }
            }

            TermSheet ts = new TermSheet(
                    "RND-" + attempt,
                    type,
                    calId.equals("IN-SAMPLE") ? "INR" : "USD",
                    face,
                    issueDate,
                    maturityDate,
                    freq,
                    rates,
                    dc,
                    bdc,
                    calId,
                    eom,
                    stub,
                    amort,
                    redemption,
                    CouponRounding.NONE);

            Schedule schedule = ScheduleGenerator.generate(ts, calendars.get(calId));
            List<CouponPeriod> periods = schedule.periods();
            LocalDate lastPayment = periods.get(periods.size() - 1).paymentDate();
            long totalDays = ChronoUnit.DAYS.between(issueDate, lastPayment);
            if (totalDays < 60) {
                continue;
            }
            long offset = rng.nextLong(0L, totalDays - 30L);
            LocalDate settleDate = issueDate.plusDays(offset);
            if (!settleDate.isBefore(lastPayment.minusDays(20))) {
                continue;
            }

            BigDecimal yield = BigDecimal.valueOf(rng.nextLong(-50L, 1601L), 4);
            requests.add(PricingRequest.forYield(
                    ts,
                    settleDate,
                    compFreq,
                    yield,
                    NumericPolicy.DEFAULT.withTier(Tier.EXACT)));
        }
        return requests;
    }

    public static List<PricingRequest> enrichForThroughputMix(
            List<PricingRequest> base, int targetSize, long seed) {
        SplittableRandom rng = new SplittableRandom(seed);
        List<PricingRequest> result = new ArrayList<>(targetSize);
        for (int i = 0; i < targetSize; i++) {
            PricingRequest template = base.get(i % base.size());
            BigDecimal shift = BigDecimal.valueOf(rng.nextLong(-100L, 101L), 4);
            BigDecimal y = template.yield().add(shift).max(new BigDecimal("-0.01"));
            result.add(new PricingRequest(
                    template.termSheet(),
                    template.settlementDate(),
                    template.compoundingFrequency(),
                    PricingMode.YIELD,
                    y,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    NumericPolicy.DEFAULT,
                    OracleMode.ALWAYS,
                    false,
                    false));
        }
        return result;
    }
}
