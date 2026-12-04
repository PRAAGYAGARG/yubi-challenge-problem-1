package com.yubi.bondengine.application;

import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.schedule.ScheduleValidator;
import com.yubi.bondengine.domain.solver.OracleMode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * DTO-independent normalisation of incoming pricing inputs: defaults, validation,
 * and market-data embedding for CURVE mode (Section 5.4, 6.8, 13.4).
 */
public class RequestNormaliser {

    public static final String DEFAULT_FEED_ID = "SIM-FEED-1";

    private final MarketDataRepository marketDataRepository;
    private final NumericPolicy basePolicy;
    private final OracleMode defaultOracleMode;

    public RequestNormaliser(
            MarketDataRepository marketDataRepository,
            NumericPolicy basePolicy,
            OracleMode defaultOracleMode) {
        this.marketDataRepository = marketDataRepository;
        this.basePolicy = basePolicy == null ? NumericPolicy.DEFAULT : basePolicy;
        this.defaultOracleMode = defaultOracleMode == null ? OracleMode.ALWAYS : defaultOracleMode;
    }

    public TermSheet normaliseTermSheet(RawTermSheet raw) {
        if (raw == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "termSheet is required", "termSheet");
        }
        TermSheet ts = new TermSheet(
                raw.instrumentId(),
                raw.type(),
                raw.currency(),
                raw.faceValue() != null ? raw.faceValue() : TermSheet.DEFAULT_FACE_VALUE,
                raw.issueDate(),
                raw.maturityDate(),
                raw.couponFrequency(),
                raw.couponRates() != null ? raw.couponRates() : List.of(),
                raw.dayCount(),
                raw.businessDayConvention() != null ? raw.businessDayConvention() : BusinessDayConvention.UNADJUSTED,
                (raw.calendarId() == null || raw.calendarId().isBlank()) ? "WEEKENDS" : raw.calendarId(),
                raw.endOfMonth() != null && raw.endOfMonth(),
                raw.stubRule() != null ? raw.stubRule() : StubRule.NONE,
                raw.amortization() != null ? raw.amortization() : List.of(),
                raw.redemptionPercent() != null ? raw.redemptionPercent() : TermSheet.DEFAULT_REDEMPTION_PERCENT,
                raw.couponRounding() != null ? raw.couponRounding() : CouponRounding.NONE);
        ScheduleValidator.validate(ts);
        return ts;
    }

    public PricingRequest normalise(RawPricingInput raw) {
        if (raw == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Request body is required");
        }
        TermSheet ts = normaliseTermSheet(raw.termSheet());
        if (raw.settlementDate() == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "settlementDate is required", "settlementDate");
        }
        if (raw.mode() == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "pricing.mode is required", "pricing.mode");
        }

        Frequency compFreq = raw.compoundingFrequency() != null
                ? Frequency.fromPeriodsPerYear(raw.compoundingFrequency())
                : (ts.couponFrequency() != null ? ts.couponFrequency() : Frequency.SEMI_ANNUAL);
        if (ts.type() != InstrumentType.ZERO && compFreq != ts.couponFrequency()) {
            throw new DomainException(
                    ErrorCode.UNSUPPORTED_COMBINATION,
                    "compoundingFrequency must equal couponFrequency for coupon bonds",
                    "compoundingFrequency");
        }

        Tier tier = raw.tier() != null ? raw.tier() : basePolicy.tier();
        NumericPolicy effectivePolicy = basePolicy
                .withTier(tier)
                .withCouponRounding(ts.couponRounding());
        OracleMode oracleMode = raw.oracleMode() != null ? raw.oracleMode() : defaultOracleMode;
        boolean includeTrace = raw.includeTrace() != null && raw.includeTrace();
        boolean includeCashflows = raw.includeCashflows() == null || raw.includeCashflows();

        if (raw.mode() == PricingMode.CURVE) {
            if (raw.curveId() == null || raw.curveId().isBlank()) {
                throw new DomainException(ErrorCode.VALIDATION_ERROR, "pricing.curveId is required", "pricing.curveId");
            }
            MarketDataSnapshot snapshot = resolveSnapshot(raw.snapshotId(), raw.feedId());
            ZeroCurve curve = snapshot.curves().get(raw.curveId());
            if (curve == null) {
                throw new DomainException(
                        ErrorCode.CURVE_NOT_FOUND,
                        "Curve not found in snapshot " + snapshot.snapshotId() + ": " + raw.curveId(),
                        "pricing.curveId");
            }
            return new PricingRequest(
                    ts,
                    raw.settlementDate(),
                    compFreq,
                    PricingMode.CURVE,
                    null,
                    null,
                    null,
                    raw.curveId(),
                    snapshot.snapshotId(),
                    snapshot.contentHash(),
                    curve,
                    raw.spreadBps() != null ? raw.spreadBps() : BigDecimal.ZERO,
                    effectivePolicy,
                    oracleMode,
                    includeTrace,
                    includeCashflows);
        }

        validatePricingScalar(raw);
        return new PricingRequest(
                ts,
                raw.settlementDate(),
                compFreq,
                raw.mode(),
                raw.yield(),
                raw.cleanPrice(),
                raw.dirtyPrice(),
                null,
                null,
                null,
                null,
                null,
                effectivePolicy,
                oracleMode,
                includeTrace,
                includeCashflows);
    }

    private static void validatePricingScalar(RawPricingInput raw) {
        switch (raw.mode()) {
            case YIELD -> {
                if (raw.yield() == null) {
                    throw new DomainException(ErrorCode.VALIDATION_ERROR, "pricing.yield is required", "pricing.yield");
                }
            }
            case CLEAN_PRICE -> {
                if (raw.cleanPrice() == null) {
                    throw new DomainException(
                            ErrorCode.VALIDATION_ERROR, "pricing.cleanPrice is required", "pricing.cleanPrice");
                }
            }
            case DIRTY_PRICE -> {
                if (raw.dirtyPrice() == null) {
                    throw new DomainException(
                            ErrorCode.VALIDATION_ERROR, "pricing.dirtyPrice is required", "pricing.dirtyPrice");
                }
            }
            case CURVE -> {
                // Handled separately
            }
        }
    }

    public MarketDataSnapshot resolveSnapshot(String snapshotIdStr, String feedId) {
        if (marketDataRepository == null) {
            throw new DomainException(
                    ErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Market data repository is unavailable",
                    "pricing.snapshotId");
        }
        String effectiveFeed = (feedId == null || feedId.isBlank()) ? DEFAULT_FEED_ID : feedId;
        try {
            if (snapshotIdStr == null || snapshotIdStr.isBlank() || "latest".equalsIgnoreCase(snapshotIdStr)) {
                Optional<MarketDataSnapshot> snap = marketDataRepository.findLatest(effectiveFeed);
                return snap.orElseThrow(() -> new DomainException(
                        ErrorCode.SNAPSHOT_NOT_FOUND,
                        "No snapshot found for feed " + effectiveFeed,
                        "pricing.snapshotId"));
            }
            long id;
            try {
                id = Long.parseLong(snapshotIdStr);
            } catch (NumberFormatException ex) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "snapshotId must be 'latest' or a positive integer",
                        "pricing.snapshotId");
            }
            return marketDataRepository.findById(id).orElseThrow(() -> new DomainException(
                    ErrorCode.SNAPSHOT_NOT_FOUND,
                    "Snapshot not found: " + id,
                    "pricing.snapshotId"));
        } catch (DomainException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new DomainException(
                    ErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Market data store unavailable: " + ex.getMessage(),
                    "pricing.snapshotId");
        }
    }

    public record RawTermSheet(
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
            Boolean endOfMonth,
            StubRule stubRule,
            List<AmortStep> amortization,
            BigDecimal redemptionPercent,
            CouponRounding couponRounding) {
    }

    public record RawPricingInput(
            RawTermSheet termSheet,
            LocalDate settlementDate,
            Integer compoundingFrequency,
            PricingMode mode,
            BigDecimal yield,
            BigDecimal cleanPrice,
            BigDecimal dirtyPrice,
            String curveId,
            String snapshotId,
            String feedId,
            BigDecimal spreadBps,
            Tier tier,
            OracleMode oracleMode,
            Boolean includeTrace,
            Boolean includeCashflows) {
    }
}
