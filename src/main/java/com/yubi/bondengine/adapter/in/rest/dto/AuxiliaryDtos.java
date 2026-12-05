package com.yubi.bondengine.adapter.in.rest.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.yubi.bondengine.domain.elasticity.ElasticityResult;
import com.yubi.bondengine.domain.trace.ReplayOutcome;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * REST DTOs for replay, elasticity, and market-data endpoints.
 */
public final class AuxiliaryDtos {

    private AuxiliaryDtos() {
    }

    @Schema(name = "ProblemFieldError")
    public record ProblemFieldErrorDto(
            @Schema(example = "termSheet.stubRule") String field,
            @Schema(example = "Schedule is irregular for stubRule NONE") String message) {
    }

    @Schema(name = "ProblemDetail", description = "RFC 9457 Problem Details payload")
    public record ProblemDetailDto(
            @Schema(example = "https://yubi.bondengine/errors/VALIDATION_ERROR") String type,
            @Schema(example = "Validation error") String title,
            @Schema(example = "400") int status,
            @Schema(example = "VALIDATION_ERROR") String code,
            @Schema(example = "Exactly one of inputHash or trace must be supplied") String detail,
            @Schema(example = "/v1/replay") String instance,
            List<ProblemFieldErrorDto> errors) {
    }

    public record ReplayRequestDto(
            @Schema(description = "64-hex SHA-256 inputHash (mutually exclusive with trace)", nullable = true)
            String inputHash,
            @Schema(type = "object", description = "Canonical PricingTrace JSON object (mutually exclusive with inputHash)", nullable = true)
            JsonNode trace) {
    }

    public record ReplayResponseDto(
            @Schema(example = "MATCH") ReplayOutcome outcome,
            @Schema(example = "b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1")
            String expectedOutputHash,
            @Schema(example = "b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1")
            String actualOutputHash,
            @Schema(example = "1.0.0") String engineVersion,
            @Schema(nullable = true) String firstDiffPath) {
    }

    public record DemandObservationDto(
            @Schema(type = "string", example = "98") BigDecimal price,
            @Schema(type = "string", example = "1062482") BigDecimal quantity) {
    }

    public record BondReferenceDto(
            PricingDtos.TermSheetDto termSheet,
            @Schema(example = "2008-02-15") LocalDate settlementDate) {
    }

    public record ElasticityRequestDto(
            List<DemandObservationDto> observations,
            @Schema(nullable = true) String snapshotId,
            @Schema(nullable = true) String feedId,
            @Schema(nullable = true) String instrumentId,
            @Schema(type = "string", example = "94.6343616213") BigDecimal referencePrice,
            @Schema(example = "[\"99.5\", \"100.5\"]") List<BigDecimal> projectionPrices,
            BondReferenceDto bond,
            @Schema(example = "false") Boolean synthetic) {
    }

    public record ArcElasticityDto(
            @Schema(type = "string", example = "98") BigDecimal fromPrice,
            @Schema(type = "string", example = "99") BigDecimal toPrice,
            @Schema(type = "string", example = "-3") BigDecimal value) {
    }

    public record ProjectionDto(
            @Schema(type = "string", example = "99.5") BigDecimal price,
            @Schema(type = "string", example = "1015075.376884422") BigDecimal quantity) {
    }

    public record ElasticityResponseDto(
            @Schema(example = "LOG_LOG_OLS") String model,
            @Schema(example = "5") int n,
            @Schema(type = "string", example = "-3") BigDecimal epsilon,
            @Schema(type = "string", example = "27.63102111592855") BigDecimal alpha,
            @Schema(type = "string", example = "0.000001") BigDecimal standardError,
            @Schema(type = "string", example = "-3000000") BigDecimal tStatistic,
            @Schema(type = "string", example = "1") BigDecimal rSquared,
            @Schema(example = "ELASTIC") ElasticityResult.Classification classification,
            List<ArcElasticityDto> arcElasticities,
            List<ProjectionDto> projections,
            @Schema(type = "string", example = "20.39289012") BigDecimal yieldElasticity,
            List<String> warnings,
            @Schema(example = "false") boolean synthetic) {
    }

    public record CurvePointDto(
            @Schema(type = "string", example = "5") BigDecimal tenorYears,
            @Schema(type = "string", example = "0.065") BigDecimal zeroRate) {
    }

    public record ZeroCurveDto(
            @Schema(example = "INR-GSEC") String curveId,
            @Schema(example = "INR") String currency,
            List<CurvePointDto> points) {
    }

    public record BondQuoteDto(
            @Schema(example = "EXCEL-PARITY-1") String instrumentId,
            @Schema(type = "string", example = "94.6") BigDecimal bid,
            @Schema(type = "string", example = "94.66") BigDecimal ask,
            @Schema(type = "string", example = "94.6343616213") BigDecimal cleanPrice,
            @Schema(type = "string", example = "0.065") BigDecimal yield) {
    }

    public record SnapshotDemandDto(
            @Schema(example = "EXCEL-PARITY-1") String instrumentId,
            @Schema(type = "string", example = "98") BigDecimal price,
            @Schema(type = "string", example = "1062482") BigDecimal quantity) {
    }

    public record MarketDataSnapshotDto(
            @Schema(example = "1") Long snapshotId,
            @Schema(example = "DEFAULT") String feedId,
            @Schema(example = "232") long feedSeqTo,
            @Schema(example = "2026-12-04") LocalDate asOfDate,
            @Schema(example = "e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4")
            String contentHash,
            List<ZeroCurveDto> curves,
            List<BondQuoteDto> quotes,
            List<SnapshotDemandDto> demand) {
    }
}
