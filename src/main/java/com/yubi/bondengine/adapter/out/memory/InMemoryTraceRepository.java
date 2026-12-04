package com.yubi.bondengine.adapter.out.memory;

import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.trace.CanonicalJson;
import com.yubi.bondengine.domain.trace.PricingRequestCodec;
import com.yubi.bondengine.domain.trace.PricingTrace;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory idempotent trace store for {@code eval} and unit test profiles (Section 5.3, 13.3).
 */
public class InMemoryTraceRepository implements TraceRepository {

    private final Map<String, StoredTrace> store = new ConcurrentHashMap<>();

    @Override
    public void saveIfAbsent(PricingTrace trace) {
        String policyCanonical = CanonicalJson.write(
                PricingRequestCodec.encodeNumericPolicy(
                        PricingRequestCodec.decodeEnvelope(
                                com.yubi.bondengine.domain.trace.CanonicalJsonParser.parse(trace.requestCanonical()))
                                .numericPolicy()));
        Long snapshotId = null;
        if (trace.traceJson().get("marketData") instanceof com.yubi.bondengine.domain.trace.JsonValue.JsonObject md
                && md.get("snapshotId") instanceof com.yubi.bondengine.domain.trace.JsonValue.JsonInteger sid) {
            snapshotId = sid.value();
        }
        store.putIfAbsent(trace.inputHash(), new StoredTrace(
                trace.inputHash(),
                trace.engineVersion(),
                policyCanonical,
                trace.requestCanonical(),
                trace.traceCanonical(),
                trace.outputHash(),
                snapshotId));
    }

    @Override
    public Optional<StoredTrace> findByInputHash(String inputHash) {
        return Optional.ofNullable(store.get(inputHash));
    }

    public int size() {
        return store.size();
    }

    public void clear() {
        store.clear();
    }
}
