package com.yubi.bondengine.adapter.in.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.adapter.in.rest.DtoMapper;
import com.yubi.bondengine.adapter.in.rest.dto.PricingDtos;
import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.elasticity.DemandObservation;
import com.yubi.bondengine.domain.elasticity.ElasticityEstimator;
import com.yubi.bondengine.domain.elasticity.ElasticityResult;
import com.yubi.bondengine.domain.marketdata.CurvePoint;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.pricing.Accrual;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.pricing.Remaining;
import com.yubi.bondengine.domain.schedule.ScheduleGenerator;
import com.yubi.bondengine.domain.solver.BrentSolver;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.solver.NewtonSolver;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.solver.OracleResult;
import com.yubi.bondengine.domain.solver.OracleVerdict;
import com.yubi.bondengine.domain.solver.SolveResult;
import com.yubi.bondengine.domain.solver.YieldSolver;
import com.yubi.bondengine.domain.trace.PricingTrace;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;

/**
 * Verifies bundled sample instruments, Golden G1-G8, and Elasticity E1-E2 (Section 15.1, 15.5).
 */
public final class GoldenVerifier {

    private static final BigDecimal PRICE_TOL = new BigDecimal("1e-8");
    private static final BigDecimal REL_RISK_TOL = new BigDecimal("1e-6");
    private static final BigDecimal ROUND_TRIP_TOL = new BigDecimal("1e-10");
    private static final BigDecimal ELASTICITY_TOL = new BigDecimal("1e-6");

    private GoldenVerifier() {
    }

    public static GoldenReport verifySamplesAndGolden(
            ObjectMapper mapper,
            PricingService pricingService,
            CalendarRegistry calendars) throws IOException {
        List<String> failures = new ArrayList<>();
        List<PricingTrace> replayableTraces = new ArrayList<>();

        // Step 1: 12 bundled sample instruments -> YIELD -> CLEAN_PRICE round-trip <= 1e-10
        int sampleCount = 0;
        double maxSampleRt = 0.0;
        PricingRequest g1Template = null;
        try (InputStream is = GoldenVerifier.class.getResourceAsStream("/eval/bonds-sample.json")) {
            if (is == null) {
                throw new IllegalStateException("Missing /eval/bonds-sample.json on classpath");
            }
            JsonNode arr = mapper.readTree(is);
            for (JsonNode node : arr) {
                sampleCount++;
                PricingDtos.PriceRequestDto dto = mapper.treeToValue(node, PricingDtos.PriceRequestDto.class);
                PricingService.PricedResult priced = pricingService.price(DtoMapper.toRawPricingInput(dto));
                replayableTraces.add(priced.trace());

                PricingRequest cleanReq = PricingRequest.forCleanPrice(
                        priced.request().termSheet(),
                        priced.request().settlementDate(),
                        priced.request().compoundingFrequency(),
                        priced.outcome().result().cleanPrice(),
                        priced.request().numericPolicy(),
                        OracleMode.ALWAYS);
                PricingResult solved = PricingEngine.price(cleanReq, calendars).result();
                BigDecimal err = solved.yield().subtract(priced.request().yield()).abs();
                maxSampleRt = Math.max(maxSampleRt, err.doubleValue());
                if (err.compareTo(ROUND_TRIP_TOL) > 0) {
                    failures.add("Sample " + priced.request().termSheet().instrumentId()
                            + " round-trip error " + err + " > 1e-10");
                }
            }
        }

        // Step 2: Golden cases G1-G8
        int goldenCount = 0;
        double maxPriceErr = 0.0;
        double maxRelRiskErr = 0.0;
        List<GoldenCaseResult> goldenResults = new ArrayList<>();
        TermSheet g2TermSheet = null;
        try (InputStream is = GoldenVerifier.class.getResourceAsStream("/eval/golden-cases.json")) {
            if (is == null) {
                throw new IllegalStateException("Missing /eval/golden-cases.json on classpath");
            }
            JsonNode arr = mapper.readTree(is);
            for (JsonNode node : arr) {
                goldenCount++;
                String id = node.get("id").asText();
                if ("G7".equals(id)) {
                    int before = failures.size();
                    double err = verifyG7(node, g2TermSheet, calendars, failures);
                    maxPriceErr = Math.max(maxPriceErr, err);
                    goldenResults.add(new GoldenCaseResult(
                            id,
                            "spread0=" + node.get("spread0BpsExpectedDirtyPrice").asText()
                                    + ", spread100=" + node.get("spread100BpsExpectedDirtyPrice").asText(),
                            err <= PRICE_TOL.doubleValue() ? "within tol" : "exceeded tol",
                            err,
                            failures.size() == before));
                    continue;
                }
                PricingDtos.PriceRequestDto dto = mapper.treeToValue(
                        node.get("request"), PricingDtos.PriceRequestDto.class);
                PricingService.PricedResult priced = pricingService.price(DtoMapper.toRawPricingInput(dto));
                replayableTraces.add(priced.trace());
                if ("G1".equals(id)) {
                    g1Template = priced.request();
                } else if ("G2".equals(id)) {
                    g2TermSheet = priced.request().termSheet();
                }

                if ("G8".equals(id)) {
                    int before = failures.size();
                    OracleResult g8Res = verifyG8(priced.request(), calendars, failures);
                    boolean ok = failures.size() == before;
                    goldenResults.add(new GoldenCaseResult(
                            id,
                            "illConditioned=true & AGREE",
                            "illConditioned=" + g8Res.illConditioned() + " & " + g8Res.verdict(),
                            ok ? 0.0 : 1.0,
                            ok));
                    continue;
                }

                int before = failures.size();
                JsonNode exp = node.get("expected");
                PricingResult res = priced.outcome().result();
                double eClean = checkAbs(id + ".cleanPrice", res.cleanPrice(), exp.get("cleanPrice"), PRICE_TOL, failures);
                double eDirty = checkAbs(id + ".dirtyPrice", res.dirtyPrice(), exp.get("dirtyPrice"), PRICE_TOL, failures);
                double eAi = checkAbs(id + ".accruedInterest", res.accruedInterest(), exp.get("accruedInterest"), PRICE_TOL, failures);
                double caseMaxPriceErr = Math.max(eClean, Math.max(eDirty, eAi));
                maxPriceErr = Math.max(maxPriceErr, caseMaxPriceErr);
                if (exp.has("modifiedDuration")) {
                    maxRelRiskErr = Math.max(maxRelRiskErr, checkRel(id + ".modifiedDuration", res.risk().modifiedDuration(), exp.get("modifiedDuration"), failures));
                    maxRelRiskErr = Math.max(maxRelRiskErr, checkRel(id + ".macaulayDuration", res.risk().macaulayDuration(), exp.get("macaulayDuration"), failures));
                    maxRelRiskErr = Math.max(maxRelRiskErr, checkRel(id + ".convexity", res.risk().convexity(), exp.get("convexity"), failures));
                    maxRelRiskErr = Math.max(maxRelRiskErr, checkRel(id + ".dv01", res.risk().dv01(), exp.get("dv01"), failures));
                }
                goldenResults.add(new GoldenCaseResult(
                        id,
                        "clean=" + exp.get("cleanPrice").asText() + ", dirty=" + exp.get("dirtyPrice").asText(),
                        "clean=" + res.cleanPrice() + ", dirty=" + res.dirtyPrice(),
                        caseMaxPriceErr,
                        failures.size() == before));
            }
        }

        // Step 8: Elasticity E1-E2
        double elasticityMaxErr = verifyElasticity(mapper, g1Template, calendars, failures);

        return new GoldenReport(
                sampleCount,
                maxSampleRt,
                goldenCount,
                goldenResults,
                maxPriceErr,
                maxRelRiskErr,
                elasticityMaxErr,
                failures,
                replayableTraces);
    }

    private static double verifyG7(
            JsonNode node, TermSheet g2TermSheet, CalendarRegistry calendars, List<String> failures) {
        if (g2TermSheet == null) {
            failures.add("G7 requires G2 termSheet before G7");
            return Double.POSITIVE_INFINITY;
        }
        JsonNode curveNode = node.get("curve");
        List<CurvePoint> pts = new ArrayList<>();
        for (JsonNode p : curveNode.get("points")) {
            pts.add(new CurvePoint(
                    new BigDecimal(p.get("tenorYears").asText()),
                    new BigDecimal(p.get("zeroRate").asText())));
        }
        ZeroCurve curve = new ZeroCurve(curveNode.get("curveId").asText(), curveNode.get("currency").asText(), pts);

        PricingResult spread0 = PricingEngine.price(
                PricingRequest.forCurve(g2TermSheet, g2TermSheet.issueDate(), Frequency.SEMI_ANNUAL,
                        curve, 1L, "g7-h", BigDecimal.ZERO, NumericPolicy.DEFAULT),
                calendars).result();
        PricingResult spread100 = PricingEngine.price(
                PricingRequest.forCurve(g2TermSheet, g2TermSheet.issueDate(), Frequency.SEMI_ANNUAL,
                        curve, 1L, "g7-h", new BigDecimal("100"), NumericPolicy.DEFAULT),
                calendars).result();

        double e0 = checkAbs("G7.spread0.dirtyPrice", spread0.dirtyPrice(),
                node.get("spread0BpsExpectedDirtyPrice"), PRICE_TOL, failures);
        double e100 = checkAbs("G7.spread100.dirtyPrice", spread100.dirtyPrice(),
                node.get("spread100BpsExpectedDirtyPrice"), PRICE_TOL, failures);
        return Math.max(e0, e100);
    }

    private static OracleResult verifyG8(PricingRequest req, CalendarRegistry calendars, List<String> failures) {
        Schedule sched = ScheduleGenerator.generate(req.termSheet(), calendars);
        Remaining rem = Remaining.compute(
                req.termSheet(), sched, req.settlementDate(), req.compoundingFrequency(), MathContext.DECIMAL128);
        BigDecimal out = Accrual.outstandingAtSettlement(
                req.termSheet(), req.settlementDate(), MathContext.DECIMAL128);
        PricingResult forward = PricingEngine.price(req, sched).result();
        YieldSolver primaryNoisy = ctx -> {
            SolveResult exact = new NewtonSolver().solve(ctx);
            return SolveResult.success(exact.root().add(new BigDecimal("5e-9")), exact.iterations());
        };
        DualSolverOracle oracle = new DualSolverOracle(primaryNoisy, new BrentSolver());
        OracleResult oracleRes = oracle.solve(
                rem, out, forward.dirtyPrice(), req.yield(),
                NumericPolicy.DEFAULT, OracleMode.ALWAYS, null).oracleResult();
        if (!oracleRes.illConditioned() || oracleRes.verdict() != OracleVerdict.AGREE) {
            failures.add("G8 expected illConditioned=true & AGREE, got illConditioned="
                    + oracleRes.illConditioned() + " verdict=" + oracleRes.verdict());
        }
        return oracleRes;
    }

    private static double verifyElasticity(
            ObjectMapper mapper, PricingRequest g1Request, CalendarRegistry calendars, List<String> failures)
            throws IOException {
        double maxErr = 0.0;
        try (InputStream is = GoldenVerifier.class.getResourceAsStream("/eval/demand-sample.json")) {
            if (is == null) {
                throw new IllegalStateException("Missing /eval/demand-sample.json on classpath");
            }
            JsonNode root = mapper.readTree(is);

            JsonNode e1Node = root.get("E1");
            List<DemandObservation> obs1 = readObs(e1Node.get("observations"));
            List<BigDecimal> proj1 = new ArrayList<>();
            for (JsonNode p : e1Node.get("projectionPrices")) {
                proj1.add(new BigDecimal(p.asText()));
            }
            ElasticityResult r1 = ElasticityEstimator.estimate(
                    obs1, proj1, null, null, null, calendars, false);
            JsonNode exp1 = e1Node.get("expected");
            maxErr = Math.max(maxErr, checkAbs("E1.epsilon", r1.epsilon(), exp1.get("epsilon"), ELASTICITY_TOL, failures));
            maxErr = Math.max(maxErr, checkAbs("E1.alpha", r1.alpha(), exp1.get("alpha"), ELASTICITY_TOL, failures));
            maxErr = Math.max(maxErr, checkAbs("E1.rSquared", r1.rSquared(), exp1.get("rSquared"), ELASTICITY_TOL, failures));
            maxErr = Math.max(maxErr, checkAbs("E1.standardError", r1.standardError(), exp1.get("standardError"), ELASTICITY_TOL, failures));

            JsonNode e2Node = root.get("E2");
            List<DemandObservation> obs2 = readObs(e2Node.get("observations"));
            BigDecimal refPrice = new BigDecimal(e2Node.get("referencePrice").asText());
            ElasticityResult r2 = ElasticityEstimator.estimate(
                    obs2, List.of(),
                    g1Request.termSheet(), g1Request.settlementDate(),
                    refPrice, calendars, true);
            JsonNode exp2 = e2Node.get("expected");
            maxErr = Math.max(maxErr, checkAbs("E2.epsilon", r2.epsilon(), exp2.get("epsilon"), ELASTICITY_TOL, failures));
            maxErr = Math.max(maxErr, checkAbs("E2.alpha", r2.alpha(), exp2.get("alpha"), ELASTICITY_TOL, failures));
            maxErr = Math.max(maxErr, checkAbs("E2.rSquared", r2.rSquared(), exp2.get("rSquared"), ELASTICITY_TOL, failures));
            maxErr = Math.max(maxErr, checkAbs("E2.standardError", r2.standardError(), exp2.get("standardError"), ELASTICITY_TOL, failures));
            maxErr = Math.max(maxErr, checkAbs("E2.yieldElasticity", r2.yieldElasticity(), exp2.get("yieldElasticity"), ELASTICITY_TOL, failures));
        }
        return maxErr;
    }

    private static List<DemandObservation> readObs(JsonNode arr) {
        List<DemandObservation> obs = new ArrayList<>();
        for (JsonNode item : arr) {
            obs.add(new DemandObservation(
                    new BigDecimal(item.get("price").asText()),
                    new BigDecimal(item.get("quantity").asText())));
        }
        return obs;
    }

    private static double checkAbs(
            String label, BigDecimal actual, JsonNode expectedNode, BigDecimal tol, List<String> failures) {
        if (actual == null) {
            failures.add(label + " was null");
            return Double.POSITIVE_INFINITY;
        }
        BigDecimal expected = new BigDecimal(expectedNode.asText());
        BigDecimal diff = actual.subtract(expected).abs();
        if (diff.compareTo(tol) > 0) {
            failures.add(label + " expected " + expected + " +/- " + tol + " but got " + actual);
        }
        return diff.doubleValue();
    }

    private static double checkRel(
            String label, BigDecimal actual, JsonNode expectedNode, List<String> failures) {
        if (actual == null) {
            failures.add(label + " was null");
            return Double.POSITIVE_INFINITY;
        }
        BigDecimal expected = new BigDecimal(expectedNode.asText());
        BigDecimal denom = expected.abs().max(BigDecimal.ONE);
        double rel = actual.subtract(expected).abs().doubleValue() / denom.doubleValue();
        if (rel > REL_RISK_TOL.doubleValue()) {
            failures.add(label + " rel error " + rel + " > " + REL_RISK_TOL);
        }
        return rel;
    }

    public record GoldenCaseResult(
            String id,
            String expected,
            String actual,
            double absDiff,
            boolean passed) {
    }

    public record GoldenReport(
            int sampleCount,
            double sampleMaxRoundTripError,
            int goldenCount,
            List<GoldenCaseResult> goldenResults,
            double maxPriceError,
            double maxRelRiskError,
            double elasticityMaxError,
            List<String> failures,
            List<PricingTrace> traces) {
    }
}
