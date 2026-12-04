package com.yubi.bondengine.domain.marketdata;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;

/**
 * Linear interpolation in zero rate with flat extrapolation outside quoted tenors (Section 6.8, A-08).
 */
public final class CurveInterpolator {

    private CurveInterpolator() {
    }

    public static BigDecimal interpolate(ZeroCurve curve, BigDecimal tenorYears, MathContext mc) {
        List<CurvePoint> pts = curve.points();
        if (tenorYears.compareTo(pts.get(0).tenorYears()) <= 0) {
            return pts.get(0).zeroRate();
        }
        int last = pts.size() - 1;
        if (tenorYears.compareTo(pts.get(last).tenorYears()) >= 0) {
            return pts.get(last).zeroRate();
        }
        for (int i = 0; i < last; i++) {
            CurvePoint left = pts.get(i);
            CurvePoint right = pts.get(i + 1);
            if (tenorYears.compareTo(right.tenorYears()) <= 0) {
                BigDecimal dt = right.tenorYears().subtract(left.tenorYears(), mc);
                BigDecimal weight = tenorYears.subtract(left.tenorYears(), mc).divide(dt, mc);
                BigDecimal dr = right.zeroRate().subtract(left.zeroRate(), mc);
                return left.zeroRate().add(dr.multiply(weight, mc), mc);
            }
        }
        return pts.get(last).zeroRate();
    }
}
