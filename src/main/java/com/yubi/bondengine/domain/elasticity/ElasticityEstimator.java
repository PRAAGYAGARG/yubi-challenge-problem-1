package com.yubi.bondengine.domain.elasticity;

import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.TermSheet;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.solver.OracleMode;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Deterministic constant-elasticity log-log OLS estimator with bond yield-elasticity link (Section 6.9).
 */
public final class ElasticityEstimator {

    public static final int MIN_OBSERVATIONS = 3;
    public static final int MAX_OBSERVATIONS = 10_000;
    private static final int SCALE = 10;
    private static final double UNIT_TOL = 1e-9;

    private ElasticityEstimator() {
    }

    public static ElasticityResult estimate(
            List<DemandObservation> observations,
            List<BigDecimal> projectionPrices,
            TermSheet bondTermSheet,
            LocalDate settlementDate,
            BigDecimal referencePrice,
            CalendarRegistry calendars,
            boolean synthetic) {
        validateObservations(observations);
        List<DemandObservation> sorted = new ArrayList<>(observations);
        sorted.sort(Comparator.comparing(DemandObservation::price).thenComparing(DemandObservation::quantity));

        int n = sorted.size();
        double[] x = new double[n];
        double[] y = new double[n];
        double sumX = 0.0;
        double sumY = 0.0;
        for (int i = 0; i < n; i++) {
            x[i] = StrictMath.log(sorted.get(i).price().doubleValue());
            y[i] = StrictMath.log(sorted.get(i).quantity().doubleValue());
            sumX += x[i];
            sumY += y[i];
        }
        double xbar = sumX / n;
        double ybar = sumY / n;

        double sxx = 0.0;
        double sxy = 0.0;
        for (int i = 0; i < n; i++) {
            double dx = x[i] - xbar;
            double dy = y[i] - ybar;
            sxx += dx * dx;
            sxy += dx * dy;
        }
        if (sxx == 0.0) {
            throw new DomainException(
                    ErrorCode.INSUFFICIENT_DEMAND_DATA,
                    "Zero variance in log-prices",
                    "observations");
        }

        double epsilon = sxy / sxx;
        double alpha = ybar - epsilon * xbar;

        double sse = 0.0;
        double sst = 0.0;
        for (int i = 0; i < n; i++) {
            double resid = y[i] - alpha - epsilon * x[i];
            sse += resid * resid;
            double dy = y[i] - ybar;
            sst += dy * dy;
        }
        double r2 = sst == 0.0 ? 1.0 : 1.0 - sse / sst;
        double s2 = sse / (n - 2);
        double se = StrictMath.sqrt(s2 / sxx);
        double tStat = se == 0.0 ? 0.0 : epsilon / se;

        List<ElasticityResult.ArcElasticity> arcs = computeArcElasticities(sorted);
        List<ElasticityResult.Projection> projections = computeProjections(projectionPrices, alpha, epsilon);
        ElasticityResult.Classification classification = classify(epsilon);

        List<String> warnings = new ArrayList<>();
        if (n < 5) {
            warnings.add("LOW_SAMPLE_SIZE");
        }
        if (epsilon >= 0.0) {
            warnings.add("ANOMALOUS_POSITIVE_ELASTICITY");
        }
        if (r2 < 0.5) {
            warnings.add("LOW_FIT");
        }

        BigDecimal yieldElasticity = null;
        if (bondTermSheet != null) {
            if (settlementDate == null || referencePrice == null) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "settlementDate and referencePrice are required when bond is supplied",
                        "bond");
            }
            Frequency compFreq = bondTermSheet.couponFrequency() != null
                    ? bondTermSheet.couponFrequency()
                    : Frequency.SEMI_ANNUAL;
            PricingResult bondRes = PricingEngine.price(
                    PricingRequest.forCleanPrice(
                            bondTermSheet, settlementDate, compFreq, referencePrice,
                            NumericPolicy.DEFAULT, OracleMode.ALWAYS),
                    calendars).result();
            BigDecimal yield = bondRes.yield();
            if (yield.compareTo(BigDecimal.ZERO) == 0) {
                warnings.add("YIELD_ELASTICITY_UNDEFINED");
            } else {
                BigDecimal modDur = bondRes.risk().modifiedDuration();
                BigDecimal epsBd = round(epsilon);
                yieldElasticity = epsBd.negate()
                        .multiply(modDur, MathContext.DECIMAL128)
                        .multiply(yield, MathContext.DECIMAL128)
                        .setScale(SCALE, RoundingMode.HALF_EVEN);
            }
        }

        return new ElasticityResult(
                ElasticityResult.MODEL_NAME,
                n,
                round(epsilon),
                round(alpha),
                round(se),
                round(tStat),
                round(r2),
                classification,
                arcs,
                projections,
                yieldElasticity,
                warnings,
                synthetic);
    }

    public static BigDecimal arcElasticity(DemandObservation left, DemandObservation right) {
        double p1 = left.price().doubleValue();
        double q1 = left.quantity().doubleValue();
        double p2 = right.price().doubleValue();
        double q2 = right.quantity().doubleValue();
        double pctQ = (q2 - q1) / ((q1 + q2) * 0.5);
        double pctP = (p2 - p1) / ((p1 + p2) * 0.5);
        if (pctP == 0.0) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Duplicate consecutive prices in arc elasticity",
                    "observations");
        }
        return round(pctQ / pctP);
    }

    private static List<ElasticityResult.ArcElasticity> computeArcElasticities(List<DemandObservation> sorted) {
        List<ElasticityResult.ArcElasticity> arcs = new ArrayList<>();
        for (int i = 0; i + 1 < sorted.size(); i++) {
            DemandObservation left = sorted.get(i);
            DemandObservation right = sorted.get(i + 1);
            if (left.price().compareTo(right.price()) != 0) {
                arcs.add(new ElasticityResult.ArcElasticity(
                        left.price(), right.price(), arcElasticity(left, right)));
            }
        }
        return arcs;
    }

    private static List<ElasticityResult.Projection> computeProjections(
            List<BigDecimal> projectionPrices, double alpha, double epsilon) {
        if (projectionPrices == null || projectionPrices.isEmpty()) {
            return List.of();
        }
        double scale = StrictMath.exp(alpha);
        List<ElasticityResult.Projection> list = new ArrayList<>(projectionPrices.size());
        for (int i = 0; i < projectionPrices.size(); i++) {
            BigDecimal p = projectionPrices.get(i);
            if (p == null || p.compareTo(BigDecimal.ZERO) <= 0) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Projection price must be positive",
                        "projectionPrices[" + i + "]");
            }
            double q = scale * StrictMath.pow(p.doubleValue(), epsilon);
            list.add(new ElasticityResult.Projection(p, round(q)));
        }
        return list;
    }

    private static ElasticityResult.Classification classify(double epsilon) {
        double abs = Math.abs(epsilon);
        if (Math.abs(abs - 1.0) <= UNIT_TOL) {
            return ElasticityResult.Classification.UNIT;
        }
        return abs > 1.0 ? ElasticityResult.Classification.ELASTIC : ElasticityResult.Classification.INELASTIC;
    }

    private static void validateObservations(List<DemandObservation> observations) {
        if (observations == null || observations.size() < MIN_OBSERVATIONS || observations.size() > MAX_OBSERVATIONS) {
            throw new DomainException(
                    ErrorCode.INSUFFICIENT_DEMAND_DATA,
                    "observations count must be between " + MIN_OBSERVATIONS + " and " + MAX_OBSERVATIONS,
                    "observations");
        }
        Set<BigDecimal> distinctPrices = new TreeSet<>(BigDecimal::compareTo);
        for (int i = 0; i < observations.size(); i++) {
            DemandObservation obs = observations.get(i);
            if (obs == null || obs.price().compareTo(BigDecimal.ZERO) <= 0
                    || obs.quantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new DomainException(
                        ErrorCode.INSUFFICIENT_DEMAND_DATA,
                        "All observation prices and quantities must be > 0",
                        "observations[" + i + "]");
            }
            distinctPrices.add(obs.price());
        }
        if (distinctPrices.size() < MIN_OBSERVATIONS) {
            throw new DomainException(
                    ErrorCode.INSUFFICIENT_DEMAND_DATA,
                    "At least " + MIN_OBSERVATIONS + " distinct observation prices are required",
                    "observations");
        }
    }

    private static BigDecimal round(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new DomainException(
                    ErrorCode.INSUFFICIENT_DEMAND_DATA,
                    "Non-finite elasticity statistic",
                    "observations");
        }
        return new BigDecimal(Double.toString(value)).setScale(SCALE, RoundingMode.HALF_EVEN);
    }
}
