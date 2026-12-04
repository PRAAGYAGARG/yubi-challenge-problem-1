package com.yubi.bondengine.adapter.in.rest.dto;

import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.model.Tier;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.solver.OracleVerdict;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * REST request and response DTOs for pricing, schedules, and batches (Section 9.1-9.3).
 */
public final class PricingDtos {

    private PricingDtos() {
    }

    public record RateStepDto(
            @Schema(example = "2007-11-15") LocalDate effectiveFrom,
            @Schema(example = "0.0575") BigDecimal rate) {
    }

    public record AmortStepDto(
            @Schema(example = "2021-01-15") LocalDate date,
            @Schema(example = "0.4") BigDecimal principalFraction) {
    }

    public record TermSheetDto(
            @Schema(example = "EXCEL-PARITY-1") String instrumentId,
            @Schema(example = "FIXED") InstrumentType type,
            @Schema(example = "USD") String currency,
            @Schema(example = "100") BigDecimal faceValue,
            @Schema(example = "2007-11-15") LocalDate issueDate,
            @Schema(example = "2017-11-15") LocalDate maturityDate,
            @Schema(example = "SEMI_ANNUAL") Frequency couponFrequency,
            List<RateStepDto> couponRates,
            @Schema(example = "THIRTY_360_US") DayCountConvention dayCount,
            @Schema(example = "UNADJUSTED") BusinessDayConvention businessDayConvention,
            @Schema(example = "WEEKENDS") String calendarId,
            @Schema(example = "false") Boolean endOfMonth,
            @Schema(example = "NONE") StubRule stubRule,
            List<AmortStepDto> amortization,
            @Schema(example = "100") BigDecimal redemptionPercent,
            @Schema(example = "NONE") CouponRounding couponRounding) {
    }

    public record PricingInputDto(
            @Schema(example = "YIELD") PricingMode mode,
            @Schema(example = "0.065") BigDecimal yield,
            @Schema(example = "94.63436162") BigDecimal cleanPrice,
            @Schema(example = "96.07186162") BigDecimal dirtyPrice,
            @Schema(example = "INR-GSEC") String curveId,
            @Schema(example = "latest") String snapshotId,
            String feedId,
            @Schema(example = "0") BigDecimal spreadBps) {
    }

    public record OptionsDto(
            @Schema(example = "EXACT") Tier tier,
            @Schema(example = "ALWAYS") OracleMode oracle,
            @Schema(example = "true") Boolean includeTrace,
            @Schema(example = "true") Boolean includeCashflows) {
    }

    public record PriceRequestDto(
            TermSheetDto termSheet,
            @Schema(example = "2008-02-15") LocalDate settlementDate,
            @Schema(example = "2") Integer compoundingFrequency,
            PricingInputDto pricing,
            OptionsDto options) {
    }

    public record ScheduleRequestDto(
            TermSheetDto termSheet,
            @Schema(example = "2008-02-15") LocalDate settlementDate) {
    }

    public record CashflowDto(
            int index,
            LocalDate accrualStart,
            LocalDate accrualEnd,
            LocalDate paymentDate,
            BigDecimal dcf,
            BigDecimal rate,
            BigDecimal outstandingStart,
            BigDecimal couponAmount,
            BigDecimal principalAmount,
            BigDecimal totalCashflow,
            Boolean remaining) {
    }

    public record ScheduleResponseDto(
            String termSheetHash,
            BigDecimal faceValue,
            List<CashflowDto> cashflows) {
    }

    public record RiskDto(
            BigDecimal modifiedDuration,
            BigDecimal macaulayDuration,
            BigDecimal convexity,
            BigDecimal dv01) {
    }

    public record SolverDto(
            OracleVerdict verdict,
            BigDecimal yield,
            BigDecimal residual,
            Tier tier) {
    }

    public record ResultDto(
            LocalDate settlementDate,
            Tier tier,
            int compoundingFrequency,
            BigDecimal outstandingAtSettlement,
            BigDecimal yield,
            BigDecimal cleanPrice,
            BigDecimal dirtyPrice,
            BigDecimal accruedInterest,
            RiskDto risk,
            SolverDto solver,
            List<CashflowDto> cashflows) {
    }

    public record DiagnosticsDto(
            long latencyMicros,
            boolean tracePersisted,
            boolean cacheHit,
            boolean illConditioned) {
    }

    public record PriceResponseDto(
            String engineVersion,
            String inputHash,
            String outputHash,
            String traceHash,
            ResultDto result,
            Map<String, Object> trace,
            DiagnosticsDto diagnostics) {
    }

    public record BatchRequestDto(
            List<PriceRequestDto> items) {
    }

    public record BatchItemDto(
            int index,
            PriceResponseDto response,
            Map<String, Object> error) {
    }

    public record BatchResponseDto(
            int count,
            int succeeded,
            int failed,
            List<BatchItemDto> results,
            String batchHash) {
    }
}
