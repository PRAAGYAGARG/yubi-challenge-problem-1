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
 * REST request and response DTOs for pricing, schedules, and batches.
 */
public final class PricingDtos {

    private PricingDtos() {
    }

    public record RateStepDto(
            @Schema(example = "2007-11-15") LocalDate effectiveFrom,
            @Schema(type = "string", example = "0.0575") BigDecimal rate) {
    }

    public record AmortStepDto(
            @Schema(example = "2021-01-15") LocalDate date,
            @Schema(type = "string", example = "0.4") BigDecimal principalFraction) {
    }

    public record TermSheetDto(
            @Schema(example = "EXCEL-PARITY-1") String instrumentId,
            @Schema(example = "FIXED") InstrumentType type,
            @Schema(example = "USD") String currency,
            @Schema(type = "string", example = "100") BigDecimal faceValue,
            @Schema(example = "2007-11-15") LocalDate issueDate,
            @Schema(example = "2017-11-15") LocalDate maturityDate,
            @Schema(example = "SEMI_ANNUAL") Frequency couponFrequency,
            List<RateStepDto> couponRates,
            @Schema(example = "THIRTY_360_US") DayCountConvention dayCount,
            @Schema(example = "UNADJUSTED") BusinessDayConvention businessDayConvention,
            @Schema(example = "WEEKENDS") String calendarId,
            @Schema(example = "false") Boolean endOfMonth,
            @Schema(example = "NONE") StubRule stubRule,
            @Schema(description = "Amortization steps (required only for AMORTIZING instruments; omit otherwise)")
            List<AmortStepDto> amortization,
            @Schema(type = "string", example = "100") BigDecimal redemptionPercent,
            @Schema(example = "NONE") CouponRounding couponRounding) {
    }

    public record PricingInputDto(
            @Schema(example = "YIELD") PricingMode mode,
            @Schema(type = "string", example = "0.065") BigDecimal yield,
            @Schema(type = "string", nullable = true) BigDecimal cleanPrice,
            @Schema(type = "string", nullable = true) BigDecimal dirtyPrice,
            @Schema(nullable = true) String curveId,
            @Schema(nullable = true) String snapshotId,
            @Schema(nullable = true) String feedId,
            @Schema(type = "string", nullable = true) BigDecimal spreadBps) {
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
            @Schema(example = "2020-01-15") LocalDate settlementDate) {
    }

    public record CashflowDto(
            @Schema(example = "1") int index,
            @Schema(example = "2007-11-15") LocalDate accrualStart,
            @Schema(example = "2008-05-15") LocalDate accrualEnd,
            @Schema(example = "2008-05-15") LocalDate paymentDate,
            @Schema(type = "string", example = "0.5") BigDecimal dcf,
            @Schema(type = "string", example = "0.0575") BigDecimal rate,
            @Schema(type = "string", example = "100") BigDecimal outstandingStart,
            @Schema(type = "string", example = "2.875") BigDecimal couponAmount,
            @Schema(type = "string", example = "0") BigDecimal principalAmount,
            @Schema(type = "string", example = "2.875") BigDecimal totalCashflow,
            @Schema(example = "true") Boolean remaining) {
    }

    public record PriceCashflowDto(
            @Schema(example = "1") int index,
            @Schema(example = "2007-11-15") LocalDate accrualStart,
            @Schema(example = "2008-05-15") LocalDate accrualEnd,
            @Schema(example = "2008-05-15") LocalDate paymentDate,
            @Schema(type = "string", example = "0.5") BigDecimal dcf,
            @Schema(type = "string", example = "0.0575") BigDecimal rate,
            @Schema(type = "string", example = "100") BigDecimal outstandingStart,
            @Schema(type = "string", example = "2.875") BigDecimal couponAmount,
            @Schema(type = "string", example = "0") BigDecimal principalAmount,
            @Schema(type = "string", example = "2.875") BigDecimal totalCashflow) {
    }

    public record ScheduleResponseDto(
            @Schema(example = "8f4b2c1a9e7d6c5b4a3f2e1d0c9b8a7f6e5d4c3b2a1f0e9d8c7b6a5f4e3d2c1b")
            String termSheetHash,
            @Schema(type = "string", example = "100") BigDecimal faceValue,
            List<CashflowDto> cashflows) {
    }

    public record RiskDto(
            @Schema(type = "string", example = "7.1830360255") BigDecimal modifiedDuration,
            @Schema(type = "string", example = "7.4164846964") BigDecimal macaulayDuration,
            @Schema(type = "string", example = "64.8977445731") BigDecimal convexity,
            @Schema(type = "string", example = "0.0690087643") BigDecimal dv01) {
    }

    public record SolverDto(
            @Schema(example = "AGREE") OracleVerdict verdict,
            @Schema(type = "string", example = "0.065") BigDecimal yield,
            @Schema(type = "string", example = "0") BigDecimal residual,
            @Schema(example = "EXACT") Tier tier) {
    }

    public record ResultDto(
            @Schema(example = "2008-02-15") LocalDate settlementDate,
            @Schema(example = "EXACT") Tier tier,
            @Schema(example = "2") int compoundingFrequency,
            @Schema(type = "string", example = "100") BigDecimal outstandingAtSettlement,
            @Schema(type = "string", example = "0.065") BigDecimal yield,
            @Schema(type = "string", example = "94.6343616213") BigDecimal cleanPrice,
            @Schema(type = "string", example = "96.0718616213") BigDecimal dirtyPrice,
            @Schema(type = "string", example = "1.4375") BigDecimal accruedInterest,
            RiskDto risk,
            @Schema(nullable = true) SolverDto solver,
            @Schema(nullable = true) List<PriceCashflowDto> cashflows) {
    }

    public record DiagnosticsDto(
            @Schema(example = "180") long computeMicros,
            @Schema(example = "420") long persistMicros,
            @Schema(example = "600") long totalMicros,
            @Schema(example = "true") boolean tracePersisted,
            @Schema(example = "false") boolean cacheHit,
            @Schema(nullable = true, description = "Present when yield solver ran; omitted in YIELD/CURVE modes")
            Boolean illConditioned,
            @Schema(type = "string", nullable = true, description = "Unrounded 16-decimal solver price residual (not hashed)")
            BigDecimal residualRaw,
            @Schema(type = "string", nullable = true, description = "Raw unrounded |y_newton - y_brent| gap (not hashed)")
            BigDecimal yieldGapRaw) {
    }

    public record PriceResponseDto(
            @Schema(example = "1.0.0") String engineVersion,
            @Schema(example = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90")
            String inputHash,
            @Schema(example = "b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1")
            String outputHash,
            @Schema(example = "c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2")
            String traceHash,
            ResultDto result,
            @Schema(type = "object", nullable = true) Map<String, Object> trace,
            DiagnosticsDto diagnostics) {
    }

    public record BatchRequestDto(
            List<PriceRequestDto> items) {
    }

    public record BatchItemDto(
            @Schema(example = "0") int index,
            @Schema(nullable = true) PriceResponseDto response,
            @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class, nullable = true)
            Map<String, Object> error) {
    }

    public record BatchResponseDto(
            @Schema(example = "2") int count,
            @Schema(example = "2") int succeeded,
            @Schema(example = "0") int failed,
            List<BatchItemDto> results,
            @Schema(example = "d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3")
            String batchHash) {
    }
}
