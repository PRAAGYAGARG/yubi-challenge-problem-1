package com.yubi.bondengine.domain.elasticity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Output of constant-elasticity log-log OLS estimation and bond yield link (Section 6.9, 9.4).
 */
public record ElasticityResult(
        String model,
        int n,
        BigDecimal epsilon,
        BigDecimal alpha,
        BigDecimal standardError,
        BigDecimal tStatistic,
        BigDecimal rSquared,
        Classification classification,
        List<ArcElasticity> arcElasticities,
        List<Projection> projections,
        BigDecimal yieldElasticity,
        List<String> warnings,
        boolean synthetic) {

    public static final String MODEL_NAME = "CONSTANT_ELASTICITY_LOG_LOG";

    public ElasticityResult {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(epsilon, "epsilon");
        Objects.requireNonNull(alpha, "alpha");
        Objects.requireNonNull(standardError, "standardError");
        Objects.requireNonNull(tStatistic, "tStatistic");
        Objects.requireNonNull(rSquared, "rSquared");
        Objects.requireNonNull(classification, "classification");
        arcElasticities = List.copyOf(Objects.requireNonNull(arcElasticities, "arcElasticities"));
        projections = List.copyOf(Objects.requireNonNull(projections, "projections"));
        warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
    }

    public enum Classification {
        ELASTIC,
        INELASTIC,
        UNIT
    }

    public record ArcElasticity(BigDecimal fromPrice, BigDecimal toPrice, BigDecimal value) {
    }

    public record Projection(BigDecimal price, BigDecimal quantity) {
    }
}
