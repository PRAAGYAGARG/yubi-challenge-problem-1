package com.yubi.bondengine.application;

import com.yubi.bondengine.application.port.out.FeedCursorRepository;
import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import com.yubi.bondengine.domain.marketdata.SnapshotBuilder;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implements deterministic per-feed market-data ingestion and snapshot commits (Section 10.5, 13.4).
 */
public class MarketDataService {

    private final MarketDataRepository marketDataRepository;
    private final FeedCursorRepository feedCursorRepository;
    private final DlqHandler dlqHandler;
    private final MeterRegistry meterRegistry;
    private final Map<String, FeedBuffer> feedStates = new ConcurrentHashMap<>();
    private final AtomicLong lastCommitEpochMillis = new AtomicLong(0L);

    public MarketDataService(
            MarketDataRepository marketDataRepository,
            FeedCursorRepository feedCursorRepository,
            DlqHandler dlqHandler,
            MeterRegistry meterRegistry) {
        this.marketDataRepository = Objects.requireNonNull(marketDataRepository, "marketDataRepository");
        this.feedCursorRepository = Objects.requireNonNull(feedCursorRepository, "feedCursorRepository");
        this.dlqHandler = dlqHandler;
        this.meterRegistry = meterRegistry;
        if (meterRegistry != null) {
            Gauge.builder("market_data_age_seconds", lastCommitEpochMillis, MarketDataService::ageSecondsFromMillis)
                    .description("Age in seconds since the last committed market-data snapshot")
                    .register(meterRegistry);
        }
    }

    public double marketDataAgeSeconds() {
        return ageSecondsFromMillis(lastCommitEpochMillis);
    }

    private static double ageSecondsFromMillis(AtomicLong lastCommit) {
        long last = lastCommit.get();
        if (last <= 0L) {
            return 0.0;
        }
        return Math.max(0.0, (System.currentTimeMillis() - last) / 1000.0);
    }

    @Transactional
    public void onEvents(List<MarketEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        for (MarketEvent event : events) {
            processOne(event);
        }
    }

    public void resetInMemoryBuffers() {
        feedStates.clear();
    }

    private void processOne(MarketEvent event) {
        FeedBuffer state = feedStates.computeIfAbsent(event.feedId(), k -> new FeedBuffer());
        synchronized (state) {
            if (!state.initialised) {
                state.lastSeq = feedCursorRepository.getLastSeq(event.feedId());
                state.lastSnapshot = marketDataRepository.findLatest(event.feedId()).orElse(null);
                state.initialised = true;
            }
            long bufferedMaxSeq = state.buffer.isEmpty()
                    ? state.lastSeq
                    : state.buffer.get(state.buffer.size() - 1).seq();
            long seq = event.seq();
            if (seq <= state.lastSeq || seq <= bufferedMaxSeq) {
                return; // Duplicate: skip idempotently
            }
            long expectedNext = bufferedMaxSeq + 1L;
            if (seq != expectedNext) {
                // Gap detected: fail closed, discard buffer, DLQ buffer + offending event
                List<MarketEvent> dlqPayload = new ArrayList<>(state.buffer.size() + 1);
                dlqPayload.addAll(state.buffer);
                dlqPayload.add(event);
                state.buffer.clear();
                if (meterRegistry != null) {
                    Counter.builder("market_data_gap_total").register(meterRegistry).increment();
                }
                if (dlqHandler != null) {
                    dlqHandler.publish(
                            event.feedId(),
                            dlqPayload,
                            "SEQUENCE_GAP",
                            "Expected seq " + expectedNext + " but received " + seq);
                }
                return;
            }

            state.buffer.add(event);
            if (event.type() == MarketEvent.EventType.SNAPSHOT_COMMIT) {
                MarketDataSnapshot next = SnapshotBuilder.applyCommit(
                        state.lastSnapshot, event.feedId(), state.buffer);
                MarketDataSnapshot saved = marketDataRepository.saveSnapshotAndAdvanceCursor(next, seq);
                state.lastSnapshot = saved;
                state.lastSeq = seq;
                state.buffer.clear();
                lastCommitEpochMillis.set(System.currentTimeMillis());
            }
        }
    }

    @FunctionalInterface
    public interface DlqHandler {
        void publish(String feedId, List<MarketEvent> events, String errorCode, String errorMessage);
    }

    private static final class FeedBuffer {
        boolean initialised;
        long lastSeq;
        MarketDataSnapshot lastSnapshot;
        final List<MarketEvent> buffer = new ArrayList<>();
    }
}
