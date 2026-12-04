package com.yubi.bondengine.domain.model;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Immutable normalised bond term sheet (Section 6.1).
 */
public record TermSheet(
        String instrumentId,
        InstrumentType type,
        String currency,
        BigDecimal faceValue,
        LocalDate issueDate,
        LocalDate maturityDate,
        Frequency couponFrequency,
        List<RateStep> couponRates,
        DayCountConvention dayCount,
        BusinessDayConvention businessDayConvention,
        String calendarId,
        boolean endOfMonth,
        StubRule stubRule,
        List<AmortStep> amortization,
        BigDecimal redemptionPercent,
        CouponRounding couponRounding) {

    public static final BigDecimal DEFAULT_FACE_VALUE = BigDecimal.valueOf(100);
    public static final BigDecimal DEFAULT_REDEMPTION_PERCENT = BigDecimal.valueOf(100);

    public TermSheet {
        Objects.requireNonNull(instrumentId, "instrumentId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(currency, "currency");
        faceValue = faceValue == null ? DEFAULT_FACE_VALUE : faceValue;
        Objects.requireNonNull(issueDate, "issueDate");
        Objects.requireNonNull(maturityDate, "maturityDate");
        couponRates = couponRates == null ? List.of() : List.copyOf(couponRates);
        Objects.requireNonNull(dayCount, "dayCount");
        businessDayConvention = businessDayConvention == null
                ? BusinessDayConvention.UNADJUSTED
                : businessDayConvention;
        calendarId = (calendarId == null || calendarId.isBlank()) ? "WEEKENDS" : calendarId;
        stubRule = stubRule == null ? StubRule.NONE : stubRule;
        amortization = amortization == null ? List.of() : List.copyOf(amortization);
        redemptionPercent = redemptionPercent == null ? DEFAULT_REDEMPTION_PERCENT : redemptionPercent;
        couponRounding = couponRounding == null ? CouponRounding.NONE : couponRounding;
    }
}
