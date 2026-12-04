package com.yubi.bondengine.domain.trace;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HashingTest {

    @Test
    void inputHashIsInvariantToTrailingZerosAndSensitiveToPolicyOrRequestChanges() {
        TermSheet t1 = new TermSheet(
                "H-1", InstrumentType.FIXED, "USD", new BigDecimal("100.00"),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.0500"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                new BigDecimal("100.0"), CouponRounding.NONE);
        TermSheet t2 = new TermSheet(
                "H-1", InstrumentType.FIXED, "USD", new BigDecimal("100"),
                LocalDate.of(2020, 1, 15), LocalDate.of(2025, 1, 15),
                Frequency.SEMI_ANNUAL,
                List.of(new RateStep(LocalDate.of(2020, 1, 15), new BigDecimal("0.05"))),
                DayCountConvention.THIRTY_360_US, BusinessDayConvention.UNADJUSTED,
                "WEEKENDS", false, StubRule.NONE, List.of(),
                new BigDecimal("100"), CouponRounding.NONE);

        PricingRequest r1 = PricingRequest.forYield(
                t1, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL, new BigDecimal("0.06500"), NumericPolicy.DEFAULT);
        PricingRequest r2 = PricingRequest.forYield(
                t2, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL, new BigDecimal("0.065"), NumericPolicy.DEFAULT);

        String h1 = PricingRequestCodec.inputHash(r1);
        String h2 = PricingRequestCodec.inputHash(r2);
        assertThat(h1).hasSize(64).matches("[0-9a-f]{64}").isEqualTo(h2);

        PricingRequest rFast = PricingRequest.forYield(
                t2, LocalDate.of(2020, 1, 15), Frequency.SEMI_ANNUAL, new BigDecimal("0.065"),
                NumericPolicy.DEFAULT.withTier(Tier.FAST));
        assertThat(PricingRequestCodec.inputHash(rFast)).isNotEqualTo(h1);
    }
}
