package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.NumericPolicy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Actual/Actual ICMA day-count convention (Section 6.2).
 */
public final class ActActIcma implements DayCount {

    @Override
    public BigDecimal fraction(LocalDate start, LocalDate end, AccrualContext ctx) {
        if (ctx == null || ctx.frequency() == null || ctx.refStart() == null || ctx.refEnd() == null) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "ACT_ACT_ICMA requires reference period and frequency",
                    "termSheet.dayCount");
        }
        long refDays = ChronoUnit.DAYS.between(ctx.refStart(), ctx.refEnd());
        if (refDays <= 0L) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "ACT_ACT_ICMA requires refStart < refEnd",
                    "termSheet.dayCount");
        }
        long days = ChronoUnit.DAYS.between(start, end);
        if (days == 0L) {
            return BigDecimal.ZERO;
        }
        BigDecimal denom = BigDecimal.valueOf(ctx.frequency().periodsPerYear())
                .multiply(BigDecimal.valueOf(refDays), NumericPolicy.DEFAULT_MATH_CONTEXT);
        return BigDecimal.valueOf(days).divide(denom, NumericPolicy.DEFAULT_MATH_CONTEXT);
    }
}
