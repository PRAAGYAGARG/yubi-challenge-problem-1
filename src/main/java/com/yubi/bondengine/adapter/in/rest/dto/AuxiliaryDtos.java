package com.yubi.bondengine.adapter.in.rest.dto;

import com.yubi.bondengine.domain.elasticity.ElasticityResult;
import com.yubi.bondengine.domain.trace.ReplayOutcome;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * REST DTOs for replay, elasticity, and market-data endpoints (Section 7.6, 9.4).
 */
public final class AuxiliaryDtos {

    private AuxiliaryDtos() {
    }

    public record ReplayRequestDto(
            String inputHash,
            Map<String, Object> trace) {
    }

    public record ReplayResponseDto(
            ReplayOutcome outcome,
            String expectedOutputHash,
            String actualOutputHash,
            String engineVersion,
            String firstDiffPath) {
    }

    public record DemandObservationDto(
            @Schema(example = "98") BigDecimal price,
            @Schema(example = "1062482") BigDecimal quantity) {
    }

    public record BondReferenceDto(
            PricingDtos.TermSheetDto termSheet,
            @Schema(example = "2008-02-15") LocalDate settlementDate) {
    }

    public record ElasticityRequestDto(
            List<DemandObservationDto> observations,
            String snapshotId,
            String feedId,
            String instrumentId,
            @Schema(example = "94.6343616213") BigDecimal referencePrice,
            List<BigDecimal> projectionPrices,
            BondReferenceDto bond,
            Boolean synthetic) {
    }

    public record ArcElasticityDto(BigDecimal fromPrice, BigDecimal toPrice, BigDecimal value) {
    }

    public record ProjectionDto(BigDecimal price, BigDecimal quantity) {
    }

    public record ElasticityResponseDto(
            String model,
            int n,
            BigDecimal epsilon,
            BigDecimal alpha,
            BigDecimal standardError,
            BigDecimal tStatistic,
            BigDecimal rSquared,
            ElasticityResult.Classification classification,
            List<ArcElasticityDto> arcElasticities,
            List<ProjectionDto> projections,
            BigDecimal yieldElasticity,
            List<String> warnings,
            boolean synthetic) {
    }

    public record CurvePointDto(BigDecimal tenorYears, BigDecimal zeroRate) {
    }

    public record ZeroCurveDto(String curveId, String currency, List<CurvePointDto> points) {
    }

    public record BondQuoteDto(
            String instrumentId,
            BigDecimal bid,
            BigDecimal ask,
            BigDecimal cleanPrice,
            BigDecimal yield) {
    }

    public record SnapshotDemandDto(String instrumentId, BigDecimal price, BigDecimal quantity) {
    }

    public record MarketDataSnapshotDto(
            Long snapshotId,
            String feedId,
            long feedSeqTo,
            LocalDate asOfDate,
            String contentHash,
            List<ZeroCurveDto> curves,
            List<BondQuoteDto> quotes,
            List<SnapshotDemandDto> demand) {
    }
}
