package com.yubi.bondengine.domain.trace;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.marketdata.CurvePoint;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.EngineVersion;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.RiskMetrics;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.solver.OracleMode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure domain codec between {@link PricingRequest}/{@link PricingResult} and canonical {@link JsonValue} trees (Section 7.2, 7.3).
 */
public final class PricingRequestCodec {

    private PricingRequestCodec() {
    }

    public static JsonValue.JsonObject encodeEnvelope(PricingRequest request) {
        return JsonValue.objectBuilder()
                .putString("engineVersion", EngineVersion.ENGINE_NUMERIC_VERSION)
                .put("numericPolicy", encodeNumericPolicy(request.numericPolicy()))
                .put("request", encodeRequest(request))
                .build();
    }

    public static String canonicalEnvelope(PricingRequest request) {
        return CanonicalJson.write(encodeEnvelope(request));
    }

    public static String inputHash(PricingRequest request) {
        return Sha256.hex(canonicalEnvelope(request));
    }

    public static JsonValue.JsonObject encodeNumericPolicy(NumericPolicy p) {
        return JsonValue.objectBuilder()
                .putInt("precision", p.precision())
                .putString("rounding", p.rounding().name())
                .putInt("priceScale", p.priceScale())
                .putInt("yieldScale", p.yieldScale())
                .putInt("riskScale", p.riskScale())
                .putInt("dfScale", p.dfScale())
                .putDecimal("yLo", p.yLo())
                .putDecimal("yHi", p.yHi())
                .putDecimal("yieldTol", p.yieldTol())
                .putDecimal("priceTol", p.priceTol())
                .putDecimal("brentXTol", p.brentXTol())
                .putDecimal("agreeYieldTol", p.agreeYieldTol())
                .putDecimal("residualTol", p.residualTol())
                .putDecimal("oracleSampleRate", p.oracleSampleRate())
                .putString("couponRounding", p.couponRounding().name())
                .putString("tier", p.tier().name())
                .build();
    }

    public static JsonValue.JsonObject encodeRequest(PricingRequest r) {
        JsonValue.ObjectBuilder pricing = JsonValue.objectBuilder()
                .putString("mode", r.mode().name());
        switch (r.mode()) {
            case YIELD -> pricing.putDecimal("yield", r.yield());
            case CLEAN_PRICE -> pricing.putDecimal("cleanPrice", r.cleanPrice());
            case DIRTY_PRICE -> pricing.putDecimal("dirtyPrice", r.dirtyPrice());
            case CURVE -> {
                pricing.putString("curveId", r.curveId());
                if (r.snapshotId() != null) {
                    pricing.putInt("snapshotId", r.snapshotId());
                }
                pricing.putString("snapshotContentHash", r.snapshotContentHash());
                pricing.putDecimal("spreadBps", r.spreadBps() == null ? BigDecimal.ZERO : r.spreadBps());
                if (r.embeddedCurve() != null) {
                    pricing.put("embeddedCurve", encodeCurve(r.embeddedCurve()));
                }
            }
        }

        JsonValue.ObjectBuilder options = JsonValue.objectBuilder()
                .putString("tier", r.numericPolicy().tier().name())
                .putString("oracle", r.oracleMode().name())
                .putBool("includeCashflows", r.includeCashflows());

        return JsonValue.objectBuilder()
                .put("termSheet", encodeTermSheet(r.termSheet()))
                .putString("settlementDate", r.settlementDate().toString())
                .putInt("compoundingFrequency", r.compoundingFrequency().periodsPerYear())
                .put("pricing", pricing.build())
                .put("options", options.build())
                .build();
    }

    public static JsonValue.JsonObject encodeTermSheet(TermSheet ts) {
        List<JsonValue> rates = new ArrayList<>(ts.couponRates().size());
        for (RateStep step : ts.couponRates()) {
            rates.add(JsonValue.objectBuilder()
                    .putString("effectiveFrom", step.effectiveFrom().toString())
                    .putDecimal("rate", step.rate())
                    .build());
        }
        List<JsonValue> amort = new ArrayList<>(ts.amortization().size());
        for (AmortStep step : ts.amortization()) {
            amort.add(JsonValue.objectBuilder()
                    .putString("date", step.date().toString())
                    .putDecimal("principalFraction", step.principalFraction())
                    .build());
        }
        return JsonValue.objectBuilder()
                .putString("instrumentId", ts.instrumentId())
                .putString("type", ts.type().name())
                .putString("currency", ts.currency())
                .putDecimal("faceValue", ts.faceValue())
                .putString("issueDate", ts.issueDate().toString())
                .putString("maturityDate", ts.maturityDate().toString())
                .putString("couponFrequency", ts.couponFrequency() == null ? null : ts.couponFrequency().name())
                .put("couponRates", new JsonValue.JsonArray(rates))
                .putString("dayCount", ts.dayCount().name())
                .putString("businessDayConvention", ts.businessDayConvention().name())
                .putString("calendarId", ts.calendarId())
                .putBool("endOfMonth", ts.endOfMonth())
                .putString("stubRule", ts.stubRule().name())
                .put("amortization", new JsonValue.JsonArray(amort))
                .putDecimal("redemptionPercent", ts.redemptionPercent())
                .putString("couponRounding", ts.couponRounding().name())
                .build();
    }

    public static JsonValue.JsonObject encodeCurve(ZeroCurve curve) {
        List<JsonValue> pts = new ArrayList<>(curve.points().size());
        for (CurvePoint pt : curve.points()) {
            pts.add(JsonValue.objectBuilder()
                    .putDecimal("tenorYears", pt.tenorYears())
                    .putDecimal("zeroRate", pt.zeroRate())
                    .build());
        }
        return JsonValue.objectBuilder()
                .putString("curveId", curve.curveId())
                .putString("currency", curve.currency())
                .put("points", new JsonValue.JsonArray(pts))
                .build();
    }

    public static JsonValue.JsonObject encodeResult(PricingResult res) {
        JsonValue.ObjectBuilder builder = JsonValue.objectBuilder()
                .putString("settlementDate", res.settlementDate().toString())
                .putString("tier", res.tier().name())
                .putInt("compoundingFrequency", res.compoundingFrequency())
                .putDecimal("outstandingAtSettlement", res.outstandingAtSettlement())
                .putDecimal("yield", res.yield())
                .putDecimal("cleanPrice", res.cleanPrice())
                .putDecimal("dirtyPrice", res.dirtyPrice())
                .putDecimal("accruedInterest", res.accruedInterest());

        if (res.risk() != null) {
            builder.put("risk", encodeRisk(res.risk()));
        }
        if (res.solver() != null) {
            builder.put("solver", JsonValue.objectBuilder()
                    .putString("verdict", res.solver().verdict().name())
                    .putDecimal("yield", res.solver().yield())
                    .putDecimal("residual", res.solver().residual())
                    .putString("tier", res.solver().tier().name())
                    .build());
        }
        if (res.cashflows() != null) {
            List<JsonValue> flows = new ArrayList<>(res.cashflows().size());
            for (CouponPeriod cp : res.cashflows()) {
                flows.add(encodePeriod(cp));
            }
            builder.put("cashflows", new JsonValue.JsonArray(flows));
        }
        return builder.build();
    }

    public static JsonValue.JsonObject encodeRisk(RiskMetrics risk) {
        return JsonValue.objectBuilder()
                .putDecimal("modifiedDuration", risk.modifiedDuration())
                .putDecimal("macaulayDuration", risk.macaulayDuration())
                .putDecimal("convexity", risk.convexity())
                .putDecimal("dv01", risk.dv01())
                .build();
    }

    public static JsonValue.JsonObject encodePeriod(CouponPeriod cp) {
        return JsonValue.objectBuilder()
                .putInt("index", cp.index())
                .putString("accrualStart", cp.accrualStart().toString())
                .putString("accrualEnd", cp.accrualEnd().toString())
                .putString("paymentDate", cp.paymentDate().toString())
                .putDecimal("dcf", cp.dcf())
                .putDecimal("rate", cp.rate())
                .putDecimal("outstandingStart", cp.outstandingStart())
                .putDecimal("couponAmount", cp.couponAmount())
                .putDecimal("principalAmount", cp.principalAmount())
                .putDecimal("totalCashflow", cp.totalCashflow())
                .build();
    }

    public static DecodedEnvelope decodeEnvelope(JsonValue root) {
        JsonValue.JsonObject obj = asObject(root, "envelope");
        String engineVersion = reqString(obj, "engineVersion");
        NumericPolicy policy = decodeNumericPolicy(asObject(obj.get("numericPolicy"), "numericPolicy"));
        PricingRequest request = decodeRequest(asObject(obj.get("request"), "request"), policy);
        return new DecodedEnvelope(engineVersion, policy, request);
    }

    public static NumericPolicy decodeNumericPolicy(JsonValue.JsonObject obj) {
        return new NumericPolicy(
                (int) reqLong(obj, "precision"),
                RoundingMode.valueOf(reqString(obj, "rounding")),
                (int) reqLong(obj, "priceScale"),
                (int) reqLong(obj, "yieldScale"),
                (int) reqLong(obj, "riskScale"),
                (int) reqLong(obj, "dfScale"),
                reqDecimal(obj, "yLo"),
                reqDecimal(obj, "yHi"),
                reqDecimal(obj, "yieldTol"),
                reqDecimal(obj, "priceTol"),
                reqDecimal(obj, "brentXTol"),
                reqDecimal(obj, "agreeYieldTol"),
                reqDecimal(obj, "residualTol"),
                reqDecimal(obj, "oracleSampleRate"),
                CouponRounding.valueOf(reqString(obj, "couponRounding")),
                Tier.valueOf(reqString(obj, "tier")));
    }

    public static PricingRequest decodeRequest(JsonValue.JsonObject obj, NumericPolicy policy) {
        TermSheet ts = decodeTermSheet(asObject(obj.get("termSheet"), "termSheet"));
        LocalDate settle = LocalDate.parse(reqString(obj, "settlementDate"));
        Frequency compFreq = Frequency.fromPeriodsPerYear((int) reqLong(obj, "compoundingFrequency"));
        JsonValue.JsonObject pricing = asObject(obj.get("pricing"), "pricing");
        PricingMode mode = PricingMode.valueOf(reqString(pricing, "mode"));

        BigDecimal yield = optDecimal(pricing, "yield");
        BigDecimal cleanPrice = optDecimal(pricing, "cleanPrice");
        BigDecimal dirtyPrice = optDecimal(pricing, "dirtyPrice");
        String curveId = optString(pricing, "curveId");
        Long snapshotId = optLong(pricing, "snapshotId");
        String snapshotHash = optString(pricing, "snapshotContentHash");
        BigDecimal spreadBps = optDecimal(pricing, "spreadBps");
        ZeroCurve curve = pricing.get("embeddedCurve") != null
                ? decodeCurve(asObject(pricing.get("embeddedCurve"), "embeddedCurve"))
                : null;

        JsonValue.JsonObject options = obj.get("options") != null
                ? asObject(obj.get("options"), "options")
                : JsonValue.objectBuilder().build();
        String oracleStr = optString(options, "oracle");
        OracleMode oracleMode = oracleStr != null ? OracleMode.valueOf(oracleStr) : OracleMode.ALWAYS;
        boolean includeCashflows = optBool(options, "includeCashflows", true);

        return new PricingRequest(
                ts, settle, compFreq, mode, yield, cleanPrice, dirtyPrice,
                curveId, snapshotId, snapshotHash, curve, spreadBps,
                policy, oracleMode, false, includeCashflows);
    }

    private static TermSheet decodeTermSheet(JsonValue.JsonObject obj) {
        List<RateStep> rates = new ArrayList<>();
        JsonValue ratesVal = obj.get("couponRates");
        if (ratesVal != null) {
            for (JsonValue el : asArray(ratesVal, "couponRates").elements()) {
                JsonValue.JsonObject ro = asObject(el, "rateStep");
                rates.add(new RateStep(LocalDate.parse(reqString(ro, "effectiveFrom")), reqDecimal(ro, "rate")));
            }
        }
        List<AmortStep> amort = new ArrayList<>();
        JsonValue amortVal = obj.get("amortization");
        if (amortVal != null) {
            for (JsonValue el : asArray(amortVal, "amortization").elements()) {
                JsonValue.JsonObject ao = asObject(el, "amortStep");
                amort.add(new AmortStep(LocalDate.parse(reqString(ao, "date")), reqDecimal(ao, "principalFraction")));
            }
        }
        String freqStr = optString(obj, "couponFrequency");
        return new TermSheet(
                reqString(obj, "instrumentId"),
                InstrumentType.valueOf(reqString(obj, "type")),
                reqString(obj, "currency"),
                reqDecimal(obj, "faceValue"),
                LocalDate.parse(reqString(obj, "issueDate")),
                LocalDate.parse(reqString(obj, "maturityDate")),
                freqStr == null ? null : Frequency.valueOf(freqStr),
                rates,
                DayCountConvention.valueOf(reqString(obj, "dayCount")),
                BusinessDayConvention.valueOf(reqString(obj, "businessDayConvention")),
                reqString(obj, "calendarId"),
                optBool(obj, "endOfMonth", false),
                StubRule.valueOf(reqString(obj, "stubRule")),
                amort,
                reqDecimal(obj, "redemptionPercent"),
                CouponRounding.valueOf(reqString(obj, "couponRounding")));
    }

    private static ZeroCurve decodeCurve(JsonValue.JsonObject obj) {
        List<CurvePoint> pts = new ArrayList<>();
        for (JsonValue el : asArray(obj.get("points"), "points").elements()) {
            JsonValue.JsonObject po = asObject(el, "point");
            pts.add(new CurvePoint(reqDecimal(po, "tenorYears"), reqDecimal(po, "zeroRate")));
        }
        return new ZeroCurve(reqString(obj, "curveId"), reqString(obj, "currency"), pts);
    }

    private static JsonValue.JsonObject asObject(JsonValue v, String field) {
        if (v instanceof JsonValue.JsonObject obj) {
            return obj;
        }
        throw new DomainException(ErrorCode.VALIDATION_ERROR, "Expected JSON object for " + field, field);
    }

    private static JsonValue.JsonArray asArray(JsonValue v, String field) {
        if (v instanceof JsonValue.JsonArray arr) {
            return arr;
        }
        throw new DomainException(ErrorCode.VALIDATION_ERROR, "Expected JSON array for " + field, field);
    }

    private static String reqString(JsonValue.JsonObject obj, String key) {
        String s = optString(obj, key);
        if (s == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Missing required field: " + key, key);
        }
        return s;
    }

    private static String optString(JsonValue.JsonObject obj, String key) {
        JsonValue v = obj.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof JsonValue.JsonString str) {
            return str.value();
        }
        throw new DomainException(ErrorCode.VALIDATION_ERROR, "Expected string for " + key, key);
    }

    private static BigDecimal reqDecimal(JsonValue.JsonObject obj, String key) {
        BigDecimal d = optDecimal(obj, key);
        if (d == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Missing decimal field: " + key, key);
        }
        return d;
    }

    private static BigDecimal optDecimal(JsonValue.JsonObject obj, String key) {
        JsonValue v = obj.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof JsonValue.JsonString str) {
            try {
                return new BigDecimal(str.value());
            } catch (NumberFormatException ex) {
                throw new DomainException(ErrorCode.VALIDATION_ERROR, "Invalid decimal for " + key, key);
            }
        }
        if (v instanceof JsonValue.JsonInteger num) {
            return BigDecimal.valueOf(num.value());
        }
        throw new DomainException(ErrorCode.VALIDATION_ERROR, "Expected decimal for " + key, key);
    }

    private static long reqLong(JsonValue.JsonObject obj, String key) {
        Long val = optLong(obj, key);
        if (val == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Missing integer field: " + key, key);
        }
        return val;
    }

    private static Long optLong(JsonValue.JsonObject obj, String key) {
        JsonValue v = obj.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof JsonValue.JsonInteger num) {
            return num.value();
        }
        throw new DomainException(ErrorCode.VALIDATION_ERROR, "Expected integer for " + key, key);
    }

    private static boolean optBool(JsonValue.JsonObject obj, String key, boolean def) {
        JsonValue v = obj.get(key);
        if (v == null) {
            return def;
        }
        if (v instanceof JsonValue.JsonBoolean bool) {
            return bool.value();
        }
        throw new DomainException(ErrorCode.VALIDATION_ERROR, "Expected boolean for " + key, key);
    }

    public record DecodedEnvelope(
            String engineVersion,
            NumericPolicy numericPolicy,
            PricingRequest request) {
        public DecodedEnvelope {
            Objects.requireNonNull(engineVersion, "engineVersion");
            Objects.requireNonNull(numericPolicy, "numericPolicy");
            Objects.requireNonNull(request, "request");
        }
    }
}
