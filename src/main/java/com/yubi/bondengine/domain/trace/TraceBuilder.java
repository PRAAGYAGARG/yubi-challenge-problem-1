package com.yubi.bondengine.domain.trace;

import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.EngineVersion;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.pricing.Kernel;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.pricing.Remaining;
import com.yubi.bondengine.domain.solver.OracleResult;
import com.yubi.bondengine.domain.solver.SolveResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds deterministic {@link PricingTrace} objects and SHA-256 hashes (Section 7.3, 7.4, 8.5).
 */
public final class TraceBuilder {

    private static final int SOLVER_YIELD_TRACE_SCALE = 17;

    private TraceBuilder() {
    }

    public static PricingTrace build(PricingRequest request, PricingEngine.PricingOutcome outcome) {
        NumericPolicy policy = request.numericPolicy();
        RoundingMode rm = policy.rounding();
        int dfScale = policy.dfScale();

        String requestCanonical = PricingRequestCodec.canonicalEnvelope(request);
        String inputHash = Sha256.hex(requestCanonical);

        PricingResult result = outcome.result();
        JsonValue.JsonObject resultJson = PricingRequestCodec.encodeResult(result);
        String outputHash = Sha256.hex(CanonicalJson.write(resultJson));

        List<JsonValue> scheduleArr = new ArrayList<>(outcome.schedule().periods().size());
        for (CouponPeriod cp : outcome.schedule().periods()) {
            scheduleArr.add(PricingRequestCodec.encodePeriod(cp));
        }

        Remaining rem = outcome.remaining();
        JsonValue.JsonObject remainingObj = JsonValue.objectBuilder()
                .putInt("firstRemainingIndex", rem.firstRemainingIndex())
                .putDecimal("w", rem.w())
                .putInt("m", rem.compoundingFrequency())
                .build();

        Kernel.Evaluation eval = outcome.evaluation();
        List<JsonValue> flowsArr = new ArrayList<>(rem.flows().size());
        for (int i = 0; i < rem.flows().size(); i++) {
            CouponPeriod cp = rem.flows().get(i);
            BigDecimal df = eval.discountFactors().get(i).setScale(dfScale, rm);
            BigDecimal pv = eval.presentValues().get(i).setScale(dfScale, rm);
            flowsArr.add(JsonValue.objectBuilder()
                    .putInt("index", cp.index())
                    .putDecimal("tau", rem.taus().get(i))
                    .putDecimal("discountFactor", df)
                    .putDecimal("presentValue", pv)
                    .build());
        }

        JsonValue.JsonObject aggregatesObj = JsonValue.objectBuilder()
                .putDecimal("dirtyValue", eval.dirtyValue().setScale(dfScale, rm))
                .putDecimal("outstandingAtSettlement", result.outstandingAtSettlement())
                .putDecimal("accruedInterest", result.accruedInterest())
                .putDecimal("cleanPrice", result.cleanPrice())
                .putDecimal("dirtyPrice", result.dirtyPrice())
                .build();

        JsonValue.ObjectBuilder stagesBuilder = JsonValue.objectBuilder()
                .put("schedule", new JsonValue.JsonArray(scheduleArr))
                .put("remaining", remainingObj)
                .put("flows", new JsonValue.JsonArray(flowsArr))
                .put("aggregates", aggregatesObj);

        if (result.risk() != null) {
            stagesBuilder.put("risk", PricingRequestCodec.encodeRisk(result.risk()));
        }
        if (outcome.oracleResult() != null) {
            stagesBuilder.put("solver", encodeSolverStage(outcome.oracleResult(), rm));
        }

        JsonValue.ObjectBuilder traceBuilder = JsonValue.objectBuilder()
                .putString("inputHash", inputHash)
                .putString("engineVersion", EngineVersion.ENGINE_NUMERIC_VERSION)
                .put("numericPolicy", PricingRequestCodec.encodeNumericPolicy(policy))
                .put("normalisedRequest", PricingRequestCodec.encodeRequest(request))
                .put("stages", stagesBuilder.build())
                .putString("outputHash", outputHash);

        if (request.snapshotId() != null || request.snapshotContentHash() != null) {
            JsonValue.ObjectBuilder md = JsonValue.objectBuilder();
            if (request.snapshotId() != null) {
                md.putInt("snapshotId", request.snapshotId());
            }
            if (request.snapshotContentHash() != null) {
                md.putString("snapshotContentHash", request.snapshotContentHash());
            }
            traceBuilder.put("marketData", md.build());
        }

        JsonValue.JsonObject traceJson = traceBuilder.build();
        String traceCanonical = CanonicalJson.write(traceJson);
        String traceHash = Sha256.hex(traceCanonical);
        return new PricingTrace(
                inputHash,
                EngineVersion.ENGINE_NUMERIC_VERSION,
                outputHash,
                traceHash,
                requestCanonical,
                traceCanonical,
                traceJson,
                resultJson);
    }

    private static JsonValue.JsonObject encodeSolverStage(OracleResult oracle, RoundingMode rm) {
        JsonValue.ObjectBuilder builder = JsonValue.objectBuilder()
                .put("newton", encodeSolve(oracle.newton(), rm));
        if (oracle.brent() != null) {
            builder.put("brent", encodeSolve(oracle.brent(), rm));
        }
        if (oracle.yieldGap() != null) {
            builder.putDecimal("yieldGap", oracle.yieldGap().setScale(SOLVER_YIELD_TRACE_SCALE, rm));
        }
        return builder.build();
    }

    private static JsonValue.JsonObject encodeSolve(SolveResult sr, RoundingMode rm) {
        JsonValue.ObjectBuilder b = JsonValue.objectBuilder()
                .putBool("converged", sr.converged())
                .putInt("iterations", sr.iterations());
        if (sr.root() != null) {
            b.putDecimal("yield", sr.root().setScale(SOLVER_YIELD_TRACE_SCALE, rm));
        }
        if (sr.failureReason() != null) {
            b.putString("failureReason", sr.failureReason());
        }
        return b.build();
    }
}
