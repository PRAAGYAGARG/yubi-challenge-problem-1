package com.yubi.bondengine.adapter.out.memory;

import com.yubi.bondengine.application.port.out.ResultEventPublisher;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.trace.PricingTrace;

/**
 * No-op result publisher for contexts where result fan-out is disabled (Section 13.3).
 */
public class NoopResultEventPublisher implements ResultEventPublisher {

    @Override
    public void publish(PricingRequest request, PricingTrace trace, PricingEngine.PricingOutcome outcome) {
        // Intentional no-op
    }
}
