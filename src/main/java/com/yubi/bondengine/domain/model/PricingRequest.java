package com.yubi.bondengine.domain.model;

import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Normalised, immutable pricing request (Section 6.1, 7.3, 9.1).
 */
public record PricingRequest(
        TermSheet termSheet,
        LocalDate settlementDate,
        Frequency compoundingFrequency,
        PricingMode mode,
        BigDecimal yield,
        BigDecimal cleanPrice,
        BigDecimal dirtyPrice,
        String curveId,
        Long snapshotId,
        String snapshotContentHash,
        ZeroCurve embeddedCurve,
        BigDecimal spreadBps,
        NumericPolicy numericPolicy,
        boolean includeTrace,
        boolean includeCashflows) {

    public PricingRequest {
        Objects.requireNonNull(termSheet, "termSheet");
        Objects.requireNonNull(settlementDate, "settlementDate");
        compoundingFrequency = compoundingFrequency != null
                ? compoundingFrequency
                : (termSheet.couponFrequency() != null ? termSheet.couponFrequency() : Frequency.SEMI_ANNUAL);
        Objects.requireNonNull(mode, "mode");
        numericPolicy = numericPolicy == null ? NumericPolicy.DEFAULT : numericPolicy;
    }

    public static PricingRequest forYield(
            TermSheet termSheet,
            LocalDate settlementDate,
            Frequency compoundingFrequency,
            BigDecimal yield,
            NumericPolicy policy) {
        return new PricingRequest(
                termSheet, settlementDate, compoundingFrequency, PricingMode.YIELD,
                yield, null, null, null, null, null, null, null,
                policy, false, true);
    }

    public static PricingRequest forCurve(
            TermSheet termSheet,
            LocalDate settlementDate,
            Frequency compoundingFrequency,
            ZeroCurve curve,
            Long snapshotId,
            String snapshotContentHash,
            BigDecimal spreadBps,
            NumericPolicy policy) {
        return new PricingRequest(
                termSheet, settlementDate, compoundingFrequency, PricingMode.CURVE,
                null, null, null, curve.curveId(), snapshotId, snapshotContentHash, curve,
                spreadBps == null ? BigDecimal.ZERO : spreadBps,
                policy, false, true);
    }
}
