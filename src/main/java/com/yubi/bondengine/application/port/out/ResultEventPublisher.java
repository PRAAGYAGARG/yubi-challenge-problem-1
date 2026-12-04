package com.yubi.bondengine.application.port.out;

import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.pricing.PricingEngine;
import com.yubi.bondengine.domain.trace.PricingTrace;

/**
 * Outbound port for best-effort publishing of pricing result events (Section 5.6, 10.4).
 */
public interface ResultEventPublisher {

    void publish(PricingRequest request, PricingTrace trace, PricingEngine.PricingOutcome outcome);
}
