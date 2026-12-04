package com.yubi.bondengine.application;

import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.elasticity.DemandObservation;
import com.yubi.bondengine.domain.elasticity.ElasticityEstimator;
import com.yubi.bondengine.domain.elasticity.ElasticityResult;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.model.TermSheet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Application orchestration for price elasticity of demand estimation (Section 6.9, 9.4).
 */
public class ElasticityService {

    private final RequestNormaliser normaliser;
    private final CalendarRegistry calendarRegistry;

    public ElasticityService(RequestNormaliser normaliser, CalendarRegistry calendarRegistry) {
        this.normaliser = Objects.requireNonNull(normaliser, "normaliser");
        this.calendarRegistry = Objects.requireNonNull(calendarRegistry, "calendarRegistry");
    }

    public ElasticityResult estimate(
            List<DemandObservation> inlineObservations,
            String snapshotId,
            String feedId,
            String instrumentId,
            List<BigDecimal> projectionPrices,
            RequestNormaliser.RawTermSheet rawBond,
            LocalDate settlementDate,
            BigDecimal referencePrice,
            boolean synthetic) {
        List<DemandObservation> observations;
        boolean effectiveSynthetic = synthetic;
        if (inlineObservations != null && !inlineObservations.isEmpty()) {
            observations = inlineObservations;
        } else if (snapshotId != null && !snapshotId.isBlank()) {
            MarketDataSnapshot snap = normaliser.resolveSnapshot(snapshotId, feedId);
            observations = snap.demandObservations().stream()
                    .filter(d -> instrumentId == null || instrumentId.isBlank() || instrumentId.equals(d.instrumentId()))
                    .map(d -> new DemandObservation(d.price(), d.quantity()))
                    .toList();
            effectiveSynthetic = true;
        } else {
            throw new DomainException(
                    ErrorCode.INSUFFICIENT_DEMAND_DATA,
                    "Either observations or snapshotId must be supplied",
                    "observations");
        }

        TermSheet ts = rawBond != null ? normaliser.normaliseTermSheet(rawBond) : null;
        return ElasticityEstimator.estimate(
                observations, projectionPrices, ts, settlementDate, referencePrice,
                calendarRegistry, effectiveSynthetic);
    }
}
