package com.yubi.bondengine.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers core operational Micrometer counters (Section 8.6, 5.6).
 */
@Configuration
public class MetricsConfig {

    @Bean
    @ConditionalOnMissingBean(MeterRegistry.class)
    public MeterRegistry fallbackMeterRegistry() {
        return new SimpleMeterRegistry();
    }

    @Bean
    public Counter tracePersistFailedCounter(MeterRegistry registry) {
        return Counter.builder("trace_persist_failed_total").register(registry);
    }

    @Bean
    public Counter resultsPublishFailedCounter(MeterRegistry registry) {
        return Counter.builder("results_publish_failed_total").register(registry);
    }

    @Bean
    public Counter replayMismatchCounter(MeterRegistry registry) {
        return Counter.builder("replay_mismatch_total").register(registry);
    }

    @Bean
    public Counter marketDataGapCounter(MeterRegistry registry) {
        return Counter.builder("market_data_gap_total").register(registry);
    }
}
