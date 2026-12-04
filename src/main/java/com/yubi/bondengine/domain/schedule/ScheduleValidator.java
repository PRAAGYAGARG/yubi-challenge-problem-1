package com.yubi.bondengine.domain.schedule;

import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validates term-sheet invariants and structural constraints (Section 6.4, 9.1, 9.6).
 */
public final class ScheduleValidator {

    public static final int MAX_PERIODS = 1200;
    public static final int MAX_YEARS = 100;
    public static final BigDecimal MAX_REDEMPTION = BigDecimal.valueOf(1000);
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9._-]+");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("[A-Z]{3,10}");

    private ScheduleValidator() {
    }

    public static void validate(TermSheet ts) {
        if (ts == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "termSheet is required", "termSheet");
        }
        validateId(ts.instrumentId(), "termSheet.instrumentId");
        validateId(ts.calendarId(), "termSheet.calendarId");
        if (ts.currency() == null || !CURRENCY_PATTERN.matcher(ts.currency()).matches()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "currency must be 3-10 uppercase ASCII letters",
                    "termSheet.currency");
        }
        if (ts.faceValue().compareTo(BigDecimal.ZERO) <= 0) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "faceValue must be positive",
                    "termSheet.faceValue");
        }
        if (ts.redemptionPercent().compareTo(BigDecimal.ZERO) <= 0
                || ts.redemptionPercent().compareTo(MAX_REDEMPTION) > 0) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "redemptionPercent must be in (0, 1000]",
                    "termSheet.redemptionPercent");
        }
        if (!ts.maturityDate().isAfter(ts.issueDate())) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "maturityDate must be strictly after issueDate",
                    "termSheet.maturityDate");
        }
        if (ts.maturityDate().isAfter(ts.issueDate().plusYears(MAX_YEARS))) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "maturityDate minus issueDate must be <= " + MAX_YEARS + " years",
                    "termSheet.maturityDate");
        }
        if (ts.dayCount() == DayCountConvention.ACT_ACT_ICMA
                && (ts.stubRule() == StubRule.LONG_FIRST || ts.stubRule() == StubRule.LONG_LAST)) {
            throw new DomainException(
                    ErrorCode.UNSUPPORTED_COMBINATION,
                    "ACT_ACT_ICMA does not support long stubs",
                    "termSheet.stubRule");
        }
        validateByType(ts);
    }

    private static void validateId(String value, String field) {
        if (value == null || value.isEmpty() || value.length() > 64 || !ID_PATTERN.matcher(value).matches()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    field + " must be 1..64 chars matching [A-Za-z0-9._-]+",
                    field);
        }
    }

    private static void validateByType(TermSheet ts) {
        InstrumentType type = ts.type();
        List<RateStep> rates = ts.couponRates();
        List<AmortStep> amort = ts.amortization();

        if (type == InstrumentType.ZERO) {
            if (ts.couponFrequency() != null) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "ZERO bond must not specify couponFrequency",
                        "termSheet.couponFrequency");
            }
            if (!rates.isEmpty()) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "ZERO bond must not specify couponRates",
                        "termSheet.couponRates");
            }
            if (!amort.isEmpty()) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "ZERO bond must not specify amortization",
                        "termSheet.amortization");
            }
            return;
        }

        if (ts.couponFrequency() == null) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "couponFrequency is required for " + type,
                    "termSheet.couponFrequency");
        }

        if (type == InstrumentType.FIXED) {
            if (rates.size() != 1) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "FIXED bond requires exactly one couponRates entry",
                        "termSheet.couponRates");
            }
        } else if (type == InstrumentType.STEP_UP) {
            if (rates.size() < 2) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "STEP_UP bond requires at least two couponRates entries",
                        "termSheet.couponRates");
            }
        } else if (type == InstrumentType.AMORTIZING && rates.isEmpty()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "AMORTIZING bond requires at least one couponRates entry",
                    "termSheet.couponRates");
        }

        validateRateSteps(rates, ts.issueDate());

        if (type != InstrumentType.AMORTIZING && !amort.isEmpty()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    type + " bond must not specify amortization",
                    "termSheet.amortization");
        }
        if (type == InstrumentType.AMORTIZING) {
            validateAmortization(amort, ts.maturityDate());
        }
    }

    private static void validateRateSteps(List<RateStep> rates, LocalDate issueDate) {
        if (rates.isEmpty()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "couponRates must not be empty",
                    "termSheet.couponRates");
        }
        if (rates.get(0).effectiveFrom().isAfter(issueDate)) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "First couponRate effectiveFrom must be on or before issueDate",
                    "termSheet.couponRates[0].effectiveFrom");
        }
        LocalDate prev = null;
        for (int i = 0; i < rates.size(); i++) {
            RateStep step = rates.get(i);
            if (step.rate().compareTo(BigDecimal.ZERO) < 0) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Coupon rate must be non-negative",
                        "termSheet.couponRates[" + i + "].rate");
            }
            if (prev != null && !step.effectiveFrom().isAfter(prev)) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "couponRates effectiveFrom dates must be strictly increasing",
                        "termSheet.couponRates[" + i + "].effectiveFrom");
            }
            prev = step.effectiveFrom();
        }
    }

    private static void validateAmortization(List<AmortStep> amort, LocalDate maturityDate) {
        if (amort.isEmpty()) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "AMORTIZING bond requires non-empty amortization",
                    "termSheet.amortization");
        }
        BigDecimal totalFraction = BigDecimal.ZERO;
        Set<LocalDate> seenDates = new HashSet<>();
        for (int i = 0; i < amort.size(); i++) {
            AmortStep step = amort.get(i);
            if (!step.date().isBefore(maturityDate)) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Amortization date must be strictly before maturityDate",
                        "termSheet.amortization[" + i + "].date");
            }
            if (!seenDates.add(step.date())) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Duplicate amortization date: " + step.date(),
                        "termSheet.amortization[" + i + "].date");
            }
            if (step.principalFraction().compareTo(BigDecimal.ZERO) <= 0) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "principalFraction must be positive",
                        "termSheet.amortization[" + i + "].principalFraction");
            }
            totalFraction = totalFraction.add(step.principalFraction());
        }
        if (totalFraction.compareTo(BigDecimal.ONE) >= 0) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Sum of amortization principalFraction values must be < 1",
                    "termSheet.amortization");
        }
    }
}
