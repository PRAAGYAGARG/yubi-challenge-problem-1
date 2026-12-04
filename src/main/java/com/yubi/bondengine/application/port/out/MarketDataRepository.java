package com.yubi.bondengine.application.port.out;

import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import java.util.Optional;

/**
 * Outbound port for immutable market-data snapshot persistence (Section 5.2, 10.1, 10.5).
 */
public interface MarketDataRepository {

    MarketDataSnapshot saveSnapshotAndAdvanceCursor(MarketDataSnapshot snapshot, long commitSeq);

    Optional<MarketDataSnapshot> findLatest(String feedId);

    Optional<MarketDataSnapshot> findById(long snapshotId);
}
