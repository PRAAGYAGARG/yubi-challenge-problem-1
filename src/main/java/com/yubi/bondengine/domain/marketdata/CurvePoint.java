package com.yubi.bondengine.domain.marketdata;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Single point on a continuously compounded zero-rate curve (Section 6.1, 6.8).
 */
public record CurvePoint(BigDecimal tenorYears, BigDecimal zeroRate) {

    public CurvePoint {
        Objects.requireNonNull(tenorYears, "tenorYears");
        Objects.requireNonNull(zeroRate, "zeroRate");
    }
}
