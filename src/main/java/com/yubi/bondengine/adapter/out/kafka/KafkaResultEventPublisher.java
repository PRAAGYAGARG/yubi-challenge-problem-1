package com.yubi.bondengine.adapter.out.kafka;

import com.yubi.bondengine.application.port.out.ResultEventPublisher;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.PricingResult;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.trace.CanonicalJson;
import com.yubi.bondengine.domain.trace.JsonValue;
import com.yubi.bondengine.domain.trace.PricingTrace;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Best-effort asynchronous publisher emitting pricing result summaries to {@code pricing.results} (Section 10.4).
 */
@Component
@Profile({"stack", "integration"})
public class KafkaResultEventPublisher implements ResultEventPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String resultsTopic;

    public KafkaResultEventPublisher(
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${bond.kafka.topics.results:pricing.results}") String resultsTopic) {
        this.kafkaTemplate = Objects.requireNonNull(kafkaTemplate, "kafkaTemplate");
        this.resultsTopic = Objects.requireNonNull(resultsTopic, "resultsTopic");
    }

    @Override
    public void publish(PricingRequest request, PricingTrace trace, PricingEngine.PricingOutcome outcome) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(trace, "trace");
        Objects.requireNonNull(outcome, "outcome");
        PricingResult res = outcome.result();
        JsonValue.ObjectBuilder builder = JsonValue.objectBuilder()
                .putString("inputHash", trace.inputHash())
                .putString("outputHash", trace.outputHash())
                .putString("engineVersion", trace.engineVersion())
                .putString("instrumentId", request.termSheet().instrumentId())
                .putDecimal("cleanPrice", res.cleanPrice())
                .putDecimal("dirtyPrice", res.dirtyPrice())
                .putDecimal("yield", res.yield());
        if (outcome.oracleResult() != null && outcome.oracleResult().verdict() != null) {
            builder.putString("oracleVerdict", outcome.oracleResult().verdict().name());
        }
        if (request.snapshotId() != null) {
            builder.putInt("snapshotId", request.snapshotId());
        }
        String payload = CanonicalJson.write(builder.build());
        kafkaTemplate.send(resultsTopic, request.termSheet().instrumentId(), payload);
    }
}
