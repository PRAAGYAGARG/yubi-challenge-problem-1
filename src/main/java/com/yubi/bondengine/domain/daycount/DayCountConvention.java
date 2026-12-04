package com.yubi.bondengine.domain.daycount;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Supported day-count conventions delegating to pure {@link DayCount} implementations (Section 6.2, 13.4).
 */
public enum DayCountConvention implements DayCount {
    THIRTY_360_US(new Thirty360Us()),
    THIRTY_E_360(new ThirtyE360()),
    ACT_360(new Act360()),
    ACT_365F(new Act365Fixed()),
    ACT_ACT_ISDA(new ActActIsda()),
    ACT_ACT_ICMA(new ActActIcma());

    private final DayCount delegate;

    DayCountConvention(DayCount delegate) {
        this.delegate = delegate;
    }

    @Override
    public BigDecimal fraction(LocalDate start, LocalDate end, AccrualContext ctx) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (start.isAfter(end)) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Day-count start date " + start + " must not be after end date " + end,
                    "dayCount");
        }
        return delegate.fraction(start, end, ctx == null ? AccrualContext.EMPTY : ctx);
    }
}
