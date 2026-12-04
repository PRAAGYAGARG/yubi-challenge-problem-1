package com.yubi.bondengine.domain.schedule;

import com.yubi.bondengine.domain.model.AmortStep;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Computes deterministic content hashes of normalised term sheets plus calendar versions (Section 6.3, 13.4).
 */
public final class TermSheetHasher {

    private static final HexFormat HEX = HexFormat.of();

    private TermSheetHasher() {
    }

    public static String sha256Hex(String utf8Text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(md.digest(utf8Text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String hash(TermSheet ts, String calendarVersionHash) {
        StringBuilder sb = new StringBuilder(256);
        sb.append(ts.instrumentId()).append('|')
                .append(ts.type().name()).append('|')
                .append(ts.currency()).append('|')
                .append(norm(ts.faceValue())).append('|')
                .append(ts.issueDate()).append('|')
                .append(ts.maturityDate()).append('|')
                .append(ts.couponFrequency() == null ? "NONE" : ts.couponFrequency().name()).append('|')
                .append(ts.dayCount().name()).append('|')
                .append(ts.businessDayConvention().name()).append('|')
                .append(ts.calendarId()).append('|')
                .append(calendarVersionHash).append('|')
                .append(ts.endOfMonth()).append('|')
                .append(ts.stubRule().name()).append('|')
                .append(norm(ts.redemptionPercent())).append('|')
                .append(ts.couponRounding().name()).append('|');
        sb.append('[');
        for (int i = 0; i < ts.couponRates().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            RateStep r = ts.couponRates().get(i);
            sb.append(r.effectiveFrom()).append(':').append(norm(r.rate()));
        }
        sb.append("]|[");
        for (int i = 0; i < ts.amortization().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            AmortStep a = ts.amortization().get(i);
            sb.append(a.date()).append(':').append(norm(a.principalFraction()));
        }
        sb.append(']');
        return sha256Hex(sb.toString());
    }

    private static String norm(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return stripped.toPlainString();
    }
}
