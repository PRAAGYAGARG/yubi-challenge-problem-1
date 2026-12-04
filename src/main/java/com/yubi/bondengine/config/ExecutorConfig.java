package com.yubi.bondengine.config;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures CPU-bound platform thread pool and batch admission semaphore (Section 11.2, ADR-10).
 */
@Configuration
public class ExecutorConfig {

    @Bean(destroyMethod = "shutdown")
    public ExecutorService pricingExecutor(
            @Value("${bond.pricing.parallelism:#{T(java.lang.Runtime).getRuntime().availableProcessors()}}") int parallelism) {
        int threads = Math.max(1, parallelism);
        AtomicInteger counter = new AtomicInteger(0);
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "pricing-" + counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        return new ThreadPoolExecutor(
                threads,
                threads,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1024),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    @Bean
    public Semaphore batchAdmissionSemaphore(
            @Value("${bond.pricing.max-concurrent-batches:4}") int maxConcurrentBatches) {
        return new Semaphore(Math.max(1, maxConcurrentBatches));
    }
}
