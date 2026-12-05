package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.adapter.in.rest.dto.AuxiliaryDtos;
import com.yubi.bondengine.adapter.in.rest.dto.PricingDtos;
import com.yubi.bondengine.application.BatchPricingService;
import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.domain.elasticity.DemandObservation;
import com.yubi.bondengine.domain.elasticity.ElasticityResult;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.ZeroCurve;
import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.CouponPeriod;
import com.yubi.bondengine.domain.model.EngineVersion;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.trace.JsonValue;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure mapping between REST DTOs and application/domain models.
 */
public final class DtoMapper {

    private DtoMapper() {
    }

    public static RequestNormaliser.RawTermSheet toRawTermSheet(PricingDtos.TermSheetDto dto) {
        if (dto == null) {
            return null;
        }
        List<RateStep> rates = dto.couponRates() == null ? null : dto.couponRates().stream()
                .map(r -> {
                    if (r == null || r.effectiveFrom() == null || r.rate() == null) {
                        throw new DomainException(
                                ErrorCode.VALIDATION_ERROR, "RateStep requires effectiveFrom and rate", "termSheet.couponRates");
                    }
                    return new RateStep(r.effectiveFrom(), r.rate());
                })
                .toList();
        List<AmortStep> amort = dto.amortization() == null ? null : dto.amortization().stream()
                .map(a -> {
                    if (a == null || a.date() == null || a.principalFraction() == null) {
                        throw new DomainException(
                                ErrorCode.VALIDATION_ERROR, "AmortStep requires date and principalFraction", "termSheet.amortization");
                    }
                    return new AmortStep(a.date(), a.principalFraction());
                })
                .toList();
        return new RequestNormaliser.RawTermSheet(
                dto.instrumentId(),
                dto.type(),
                dto.currency(),
                dto.faceValue(),
                dto.issueDate(),
                dto.maturityDate(),
                dto.couponFrequency(),
                rates,
                dto.dayCount(),
                dto.businessDayConvention(),
                dto.calendarId(),
                dto.endOfMonth(),
                dto.stubRule(),
                amort,
                dto.redemptionPercent(),
                dto.couponRounding());
    }

    public static RequestNormaliser.RawPricingInput toRawPricingInput(PricingDtos.PriceRequestDto dto) {
        if (dto == null) {
            return null;
        }
        PricingDtos.PricingInputDto p = dto.pricing();
        PricingDtos.OptionsDto o = dto.options();
        return new RequestNormaliser.RawPricingInput(
                toRawTermSheet(dto.termSheet()),
                dto.settlementDate(),
                dto.compoundingFrequency(),
                p == null ? null : p.mode(),
                p == null ? null : p.yield(),
                p == null ? null : p.cleanPrice(),
                p == null ? null : p.dirtyPrice(),
                p == null ? null : p.curveId(),
                p == null ? null : p.snapshotId(),
                p == null ? null : p.feedId(),
                p == null ? null : p.spreadBps(),
                o == null ? null : o.tier(),
                o == null ? null : o.oracle(),
                o == null ? null : o.includeTrace(),
                o == null ? null : o.includeCashflows());
    }

    public static PricingDtos.ScheduleResponseDto toScheduleResponse(Schedule schedule, LocalDate settlementDate) {
        List<PricingDtos.CashflowDto> flows = schedule.periods().stream()
                .map(cp -> toCashflowDto(
                        cp,
                        settlementDate == null ? null : cp.accrualEnd().isAfter(settlementDate)))
                .toList();
        return new PricingDtos.ScheduleResponseDto(schedule.termSheetHash(), schedule.faceValue(), flows);
    }

    public static PricingDtos.PriceResponseDto toPriceResponse(PricingService.PricedResult priced) {
        PricingResult r = priced.outcome().result();
        PricingDtos.RiskDto riskDto = r.risk() == null ? null : new PricingDtos.RiskDto(
                r.risk().modifiedDuration(),
                r.risk().macaulayDuration(),
                r.risk().convexity(),
                r.risk().dv01());
        PricingDtos.SolverDto solverDto = r.solver() == null ? null : new PricingDtos.SolverDto(
                r.solver().verdict(),
                r.solver().yield(),
                r.solver().residual(),
                r.solver().tier());
        List<PricingDtos.PriceCashflowDto> cashflows = r.cashflows() == null ? null
                : r.cashflows().stream().map(DtoMapper::toPriceCashflowDto).toList();

        PricingDtos.ResultDto resultDto = new PricingDtos.ResultDto(
                r.settlementDate(),
                r.tier(),
                r.compoundingFrequency(),
                r.outstandingAtSettlement(),
                r.yield(),
                r.cleanPrice(),
                r.dirtyPrice(),
                r.accruedInterest(),
                riskDto,
                solverDto,
                cashflows);

        Map<String, Object> traceMap = priced.request().includeTrace()
                ? toJavaMap(priced.trace().traceJson())
                : null;

        PricingDtos.DiagnosticsDto diag = new PricingDtos.DiagnosticsDto(
                priced.computeMicros(),
                priced.persistMicros(),
                priced.totalMicros(),
                priced.tracePersisted(),
                priced.cacheHit(),
                priced.illConditioned(),
                priced.residualRaw(),
                priced.yieldGapRaw());

        return new PricingDtos.PriceResponseDto(
                EngineVersion.ENGINE_NUMERIC_VERSION,
                priced.trace().inputHash(),
                priced.trace().outputHash(),
                priced.trace().traceHash(),
                resultDto,
                traceMap,
                diag);
    }

    public static PricingDtos.BatchResponseDto toBatchResponse(
            BatchPricingService.BatchOutcome outcome, String instancePath) {
        List<PricingDtos.BatchItemDto> items = outcome.results().stream()
                .map(item -> {
                    if (item.error() == null) {
                        return new PricingDtos.BatchItemDto(
                                item.index(), toPriceResponse(item.priced()), null);
                    }
                    return new PricingDtos.BatchItemDto(
                            item.index(),
                            null,
                            GlobalExceptionHandler.problemBody(item.error(), instancePath));
                })
                .toList();
        return new PricingDtos.BatchResponseDto(
                outcome.count(), outcome.succeeded(), outcome.failed(), items, outcome.batchHash());
    }

    public static AuxiliaryDtos.ReplayResponseDto toReplayResponse(ReplayVerifier.ReplayResult result) {
        return new AuxiliaryDtos.ReplayResponseDto(
                result.outcome(),
                result.expectedOutputHash(),
                result.actualOutputHash(),
                result.engineVersion(),
                result.firstDiffPath());
    }

    public static List<DemandObservation> toDemandObservations(List<AuxiliaryDtos.DemandObservationDto> dtos) {
        if (dtos == null) {
            return null;
        }
        return dtos.stream()
                .map(d -> {
                    if (d == null || d.price() == null || d.quantity() == null) {
                        throw new DomainException(
                                ErrorCode.INSUFFICIENT_DEMAND_DATA,
                                "Observation requires non-null price and quantity",
                                "observations");
                    }
                    return new DemandObservation(d.price(), d.quantity());
                })
                .toList();
    }

    public static AuxiliaryDtos.ElasticityResponseDto toElasticityResponse(ElasticityResult r) {
        return new AuxiliaryDtos.ElasticityResponseDto(
                r.model(),
                r.n(),
                r.epsilon(),
                r.alpha(),
                r.standardError(),
                r.tStatistic(),
                r.rSquared(),
                r.classification(),
                r.arcElasticities().stream()
                        .map(a -> new AuxiliaryDtos.ArcElasticityDto(a.fromPrice(), a.toPrice(), a.value()))
                        .toList(),
                r.projections().stream()
                        .map(p -> new AuxiliaryDtos.ProjectionDto(p.price(), p.quantity()))
                        .toList(),
                r.yieldElasticity(),
                r.warnings(),
                r.synthetic());
    }

    public static AuxiliaryDtos.MarketDataSnapshotDto toSnapshotDto(MarketDataSnapshot snap) {
        List<AuxiliaryDtos.ZeroCurveDto> curves = snap.curves().values().stream()
                .map(DtoMapper::toCurveDto)
                .toList();
        List<AuxiliaryDtos.BondQuoteDto> quotes = snap.quotes().stream()
                .map(q -> new AuxiliaryDtos.BondQuoteDto(
                        q.instrumentId(), q.bid(), q.ask(), q.cleanPrice(), q.yield()))
                .toList();
        List<AuxiliaryDtos.SnapshotDemandDto> demand = snap.demandObservations().stream()
                .map(d -> new AuxiliaryDtos.SnapshotDemandDto(d.instrumentId(), d.price(), d.quantity()))
                .toList();
        return new AuxiliaryDtos.MarketDataSnapshotDto(
                snap.snapshotId(),
                snap.feedId(),
                snap.feedSeqTo(),
                snap.asOfDate(),
                snap.contentHash(),
                curves,
                quotes,
                demand);
    }

    private static AuxiliaryDtos.ZeroCurveDto toCurveDto(ZeroCurve c) {
        return new AuxiliaryDtos.ZeroCurveDto(
                c.curveId(),
                c.currency(),
                c.points().stream()
                        .map(p -> new AuxiliaryDtos.CurvePointDto(p.tenorYears(), p.zeroRate()))
                        .toList());
    }

    private static PricingDtos.CashflowDto toCashflowDto(CouponPeriod cp, Boolean remaining) {
        return new PricingDtos.CashflowDto(
                cp.index(),
                cp.accrualStart(),
                cp.accrualEnd(),
                cp.paymentDate(),
                cp.dcf(),
                cp.rate(),
                cp.outstandingStart(),
                cp.couponAmount(),
                cp.principalAmount(),
                cp.totalCashflow(),
                remaining);
    }

    private static PricingDtos.PriceCashflowDto toPriceCashflowDto(CouponPeriod cp) {
        return new PricingDtos.PriceCashflowDto(
                cp.index(),
                cp.accrualStart(),
                cp.accrualEnd(),
                cp.paymentDate(),
                cp.dcf(),
                cp.rate(),
                cp.outstandingStart(),
                cp.couponAmount(),
                cp.principalAmount(),
                cp.totalCashflow());
    }

    public static Map<String, Object> toJavaMap(JsonValue.JsonObject obj) {
        Map<String, Object> out = new LinkedHashMap<>();
        obj.fields().forEach((k, v) -> out.put(k, toJavaValue(v)));
        return out;
    }

    private static Object toJavaValue(JsonValue val) {
        return switch (val) {
            case JsonValue.JsonObject obj -> toJavaMap(obj);
            case JsonValue.JsonArray arr -> arr.elements().stream().map(DtoMapper::toJavaValue).toList();
            case JsonValue.JsonString str -> str.value();
            case JsonValue.JsonInteger num -> num.value();
            case JsonValue.JsonBoolean bool -> bool.value();
            case JsonValue.JsonNull ignored -> null;
        };
    }
}
