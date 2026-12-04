package com.yubi.bondengine.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.yubi.bondengine.adapter.out.memory.InMemoryEventBus;
import com.yubi.bondengine.adapter.out.memory.InMemoryFeedCursorRepository;
import com.yubi.bondengine.adapter.out.memory.InMemoryMarketDataRepository;
import com.yubi.bondengine.adapter.out.memory.InMemoryTraceRepository;
import com.yubi.bondengine.application.BatchPricingService;
import com.yubi.bondengine.application.ElasticityService;
import com.yubi.bondengine.application.MarketDataService;
import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.application.ReplayService;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.application.port.out.FeedCursorRepository;
import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.application.port.out.OracleEventRepository;
import com.yubi.bondengine.application.port.out.ReplayAuditRepository;
import com.yubi.bondengine.application.port.out.ResultEventPublisher;
import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.Schedule;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.solver.OracleMode;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Wires application services and profile-appropriate outbound adapters (Section 5.3, 13.3).
 */
@Configuration
public class ProfileConfig {

    @Bean
    @ConditionalOnMissingBean(CalendarRegistry.class)
    public CalendarRegistry calendarRegistry() {
        return CalendarRegistry.defaultRegistry();
    }

    @Bean
    @ConditionalOnMissingBean(DualSolverOracle.class)
    public DualSolverOracle dualSolverOracle() {
        return new DualSolverOracle();
    }

    @Bean
    @Profile("!stack & !integration")
    @ConditionalOnMissingBean(InMemoryEventBus.class)
    public InMemoryEventBus inMemoryEventBus() {
        return new InMemoryEventBus();
    }

    @Bean
    @ConditionalOnMissingBean(TraceRepository.class)
    public TraceRepository inMemoryTraceRepository() {
        return new InMemoryTraceRepository();
    }

    @Bean
    @ConditionalOnMissingBean(FeedCursorRepository.class)
    public FeedCursorRepository inMemoryFeedCursorRepository() {
        return new InMemoryFeedCursorRepository();
    }

    @Bean
    @ConditionalOnMissingBean(MarketDataRepository.class)
    public MarketDataRepository inMemoryMarketDataRepository(FeedCursorRepository cursorRepository) {
        if (cursorRepository instanceof InMemoryFeedCursorRepository memCursor) {
            return new InMemoryMarketDataRepository(memCursor);
        }
        return new InMemoryMarketDataRepository(new InMemoryFeedCursorRepository());
    }

    @Bean
    @ConditionalOnMissingBean(ResultEventPublisher.class)
    public ResultEventPublisher fallbackResultEventPublisher(InMemoryEventBus eventBus) {
        return eventBus;
    }

    @Bean
    @ConditionalOnMissingBean(OracleEventRepository.class)
    public OracleEventRepository fallbackOracleEventRepository(InMemoryEventBus eventBus) {
        return eventBus;
    }

    @Bean
    @ConditionalOnMissingBean(ReplayAuditRepository.class)
    public ReplayAuditRepository fallbackReplayAuditRepository(InMemoryEventBus eventBus) {
        return eventBus;
    }

    @Bean
    public RequestNormaliser requestNormaliser(
            MarketDataRepository marketDataRepository,
            @Value("${bond.oracle.default-mode:ALWAYS}") OracleMode defaultOracleMode) {
        return new RequestNormaliser(marketDataRepository, NumericPolicy.DEFAULT, defaultOracleMode);
    }

    @Bean
    public PricingService pricingService(
            RequestNormaliser normaliser,
            CalendarRegistry calendarRegistry,
            Cache<String, Schedule> scheduleCache,
            DualSolverOracle oracle,
            TraceRepository traceRepository,
            OracleEventRepository oracleEventRepository,
            ResultEventPublisher resultEventPublisher,
            MeterRegistry meterRegistry,
            @Value("${bond.trace.persist:true}") boolean persistTrace) {
        return new PricingService(
                normaliser, calendarRegistry, scheduleCache, oracle,
                traceRepository, oracleEventRepository, resultEventPublisher,
                meterRegistry, persistTrace);
    }

    @Bean
    public BatchPricingService batchPricingService(
            RequestNormaliser normaliser,
            PricingService pricingService,
            ExecutorService pricingExecutor,
            Semaphore batchAdmissionSemaphore,
            @Value("${bond.pricing.max-batch-size:10000}") int maxBatchSize,
            @Value("${bond.pricing.chunk-size:64}") int chunkSize,
            @Value("${bond.pricing.batch-timeout:30s}") Duration batchTimeout) {
        return new BatchPricingService(
                normaliser, pricingService, pricingExecutor, batchAdmissionSemaphore,
                maxBatchSize, chunkSize, batchTimeout);
    }

    @Bean
    public ReplayService replayService(
            TraceRepository traceRepository,
            ReplayAuditRepository replayAuditRepository,
            CalendarRegistry calendarRegistry,
            MeterRegistry meterRegistry) {
        return new ReplayService(traceRepository, replayAuditRepository, calendarRegistry, meterRegistry);
    }

    @Bean
    @ConditionalOnMissingBean(MarketDataService.DlqHandler.class)
    public MarketDataService.DlqHandler inMemoryDlqHandler(InMemoryEventBus eventBus) {
        return eventBus::publishDlq;
    }

    @Bean
    public MarketDataService marketDataService(
            MarketDataRepository marketDataRepository,
            FeedCursorRepository feedCursorRepository,
            MarketDataService.DlqHandler dlqHandler,
            MeterRegistry meterRegistry) {
        return new MarketDataService(marketDataRepository, feedCursorRepository, dlqHandler, meterRegistry);
    }

    @Bean
    public ElasticityService elasticityService(
            RequestNormaliser normaliser,
            CalendarRegistry calendarRegistry) {
        return new ElasticityService(normaliser, calendarRegistry);
    }
}
