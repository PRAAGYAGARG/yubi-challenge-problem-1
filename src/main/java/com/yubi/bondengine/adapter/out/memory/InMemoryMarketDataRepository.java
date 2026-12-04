package com.yubi.bondengine.adapter.out.memory;

import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory immutable market-data snapshot store sharing cursor updates cleanly (Section 10.5, 13.3).
 */
public class InMemoryMarketDataRepository implements MarketDataRepository {

    private final InMemoryFeedCursorRepository cursorRepository;
    private final AtomicLong idSeq = new AtomicLong(0);
    private final Map<Long, MarketDataSnapshot> byId = new ConcurrentHashMap<>();
    private final Map<String, MarketDataSnapshot> latestByFeed = new ConcurrentHashMap<>();
    private final Map<String, MarketDataSnapshot> byFeedAndSeq = new ConcurrentHashMap<>();

    public InMemoryMarketDataRepository(InMemoryFeedCursorRepository cursorRepository) {
        this.cursorRepository = cursorRepository;
    }

    @Override
    public synchronized MarketDataSnapshot saveSnapshotAndAdvanceCursor(MarketDataSnapshot snapshot, long commitSeq) {
        String key = snapshot.feedId() + "#" + commitSeq;
        MarketDataSnapshot existing = byFeedAndSeq.get(key);
        if (existing != null) {
            cursorRepository.setLastSeq(snapshot.feedId(), commitSeq);
            return existing;
        }
        long id = idSeq.incrementAndGet();
        MarketDataSnapshot persisted = snapshot.withSnapshotId(id);
        byId.put(id, persisted);
        byFeedAndSeq.put(key, persisted);
        latestByFeed.put(snapshot.feedId(), persisted);
        cursorRepository.setLastSeq(snapshot.feedId(), commitSeq);
        return persisted;
    }

    @Override
    public Optional<MarketDataSnapshot> findLatest(String feedId) {
        return Optional.ofNullable(latestByFeed.get(feedId));
    }

    @Override
    public Optional<MarketDataSnapshot> findById(long snapshotId) {
        return Optional.ofNullable(byId.get(snapshotId));
    }

    public void clear() {
        byId.clear();
        latestByFeed.clear();
        byFeedAndSeq.clear();
        idSeq.set(0);
        cursorRepository.clear();
    }
}
