package com.yubi.bondengine.domain.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Immutable generated bond cash-flow schedule (Section 6.1).
 */
public record Schedule(
        List<CouponPeriod> periods,
        BigDecimal faceValue,
        String termSheetHash) {

    public Schedule {
        periods = List.copyOf(Objects.requireNonNull(periods, "periods"));
        Objects.requireNonNull(faceValue, "faceValue");
        Objects.requireNonNull(termSheetHash, "termSheetHash");
    }
}
