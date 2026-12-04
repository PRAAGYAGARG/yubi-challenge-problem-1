package com.yubi.bondengine.adapter.out.memory;

import com.yubi.bondengine.application.port.out.OracleEventRepository;
import com.yubi.bondengine.application.port.out.ReplayAuditRepository;
import com.yubi.bondengine.application.port.out.ResultEventPublisher;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.solver.OracleResult;
import com.yubi.bondengine.domain.trace.PricingTrace;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory event bus for {@code eval} and unit tests, recording published results, DLQ items,
 * oracle events, and replay audit entries (Section 5.3, 13.3).
 */
public class InMemoryEventBus implements ResultEventPublisher, OracleEventRepository, ReplayAuditRepository {

    private final List<PublishedResult> publishedResults = new CopyOnWriteArrayList<>();
    private final List<DlqRecord> dlqRecords = new CopyOnWriteArrayList<>();
    private final List<OracleEventRecord> oracleEvents = new CopyOnWriteArrayList<>();
    private final List<ReplayAuditRecord> replayAudits = new CopyOnWriteArrayList<>();

    @Override
    public void publish(PricingRequest request, PricingTrace trace, PricingEngine.PricingOutcome outcome) {
        publishedResults.add(new PublishedResult(
                trace.inputHash(),
                trace.outputHash(),
                request.termSheet().instrumentId(),
                outcome.result().cleanPrice().toPlainString()));
    }

    public void publishDlq(String feedId, List<MarketEvent> events, String errorCode, String errorMessage) {
        dlqRecords.add(new DlqRecord(feedId, List.copyOf(events), errorCode, errorMessage));
    }

    @Override
    public void save(String inputHash, OracleResult oracleResult) {
        oracleEvents.add(new OracleEventRecord(inputHash, oracleResult));
    }

    @Override
    public void save(String inputHash, ReplayVerifier.ReplayResult result) {
        replayAudits.add(new ReplayAuditRecord(inputHash, result));
    }

    public List<PublishedResult> publishedResults() {
        return List.copyOf(publishedResults);
    }

    public List<DlqRecord> dlqRecords() {
        return List.copyOf(dlqRecords);
    }

    public List<OracleEventRecord> oracleEvents() {
        return List.copyOf(oracleEvents);
    }

    public List<ReplayAuditRecord> replayAudits() {
        return List.copyOf(replayAudits);
    }

    public void clear() {
        publishedResults.clear();
        dlqRecords.clear();
        oracleEvents.clear();
        replayAudits.clear();
    }

    public record PublishedResult(String inputHash, String outputHash, String instrumentId, String cleanPrice) {
    }

    public record DlqRecord(String feedId, List<MarketEvent> events, String errorCode, String errorMessage) {
    }

    public record OracleEventRecord(String inputHash, OracleResult oracleResult) {
    }

    public record ReplayAuditRecord(String inputHash, ReplayVerifier.ReplayResult result) {
    }
}
