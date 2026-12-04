package com.yubi.bondengine.domain.model;

import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.solver.OracleMode;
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
        OracleMode oracleMode,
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
        oracleMode = oracleMode == null ? OracleMode.ALWAYS : oracleMode;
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
                policy, OracleMode.ALWAYS, false, true);
    }

    public static PricingRequest forCleanPrice(
            TermSheet termSheet,
            LocalDate settlementDate,
            Frequency compoundingFrequency,
            BigDecimal cleanPrice,
            NumericPolicy policy,
            OracleMode oracleMode) {
        return new PricingRequest(
                termSheet, settlementDate, compoundingFrequency, PricingMode.CLEAN_PRICE,
                null, cleanPrice, null, null, null, null, null, null,
                policy, oracleMode, false, true);
    }

    public static PricingRequest forDirtyPrice(
            TermSheet termSheet,
            LocalDate settlementDate,
            Frequency compoundingFrequency,
            BigDecimal dirtyPrice,
            NumericPolicy policy,
            OracleMode oracleMode) {
        return new PricingRequest(
                termSheet, settlementDate, compoundingFrequency, PricingMode.DIRTY_PRICE,
                null, null, dirtyPrice, null, null, null, null, null,
                policy, oracleMode, false, true);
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
                policy, OracleMode.ALWAYS, false, true);
    }
}
