package com.yubi.bondengine.domain.marketdata;

import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Validated, sorted continuously compounded zero-rate curve (Section 6.1, 6.8).
 */
public record ZeroCurve(String curveId, String currency, List<CurvePoint> points) {

    public static final int MAX_POINTS = 200;
    private static final BigDecimal MIN_RATE = new BigDecimal("-1");
    private static final BigDecimal MAX_RATE = new BigDecimal("10");

    public ZeroCurve {
        Objects.requireNonNull(curveId, "curveId");
        Objects.requireNonNull(currency, "currency");
        points = List.copyOf(Objects.requireNonNull(points, "points"));
        validatePoints(points);
    }

    private static void validatePoints(List<CurvePoint> pts) {
        if (pts.isEmpty() || pts.size() > MAX_POINTS) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "ZeroCurve must have between 1 and " + MAX_POINTS + " points",
                    "curve.points");
        }
        BigDecimal prevTenor = null;
        for (int i = 0; i < pts.size(); i++) {
            CurvePoint pt = pts.get(i);
            if (pt.tenorYears().compareTo(BigDecimal.ZERO) <= 0) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Curve tenorYears must be > 0",
                        "curve.points[" + i + "].tenorYears");
            }
            if (prevTenor != null && pt.tenorYears().compareTo(prevTenor) <= 0) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Curve tenors must be strictly increasing",
                        "curve.points[" + i + "].tenorYears");
            }
            if (pt.zeroRate().compareTo(MIN_RATE) < 0 || pt.zeroRate().compareTo(MAX_RATE) > 0) {
                throw new DomainException(
                        ErrorCode.VALIDATION_ERROR,
                        "Curve zeroRate must be in [-1, 10]",
                        "curve.points[" + i + "].zeroRate");
            }
            prevTenor = pt.tenorYears();
        }
    }
}
