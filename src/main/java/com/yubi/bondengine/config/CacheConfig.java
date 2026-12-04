package com.yubi.bondengine.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.yubi.bondengine.domain.model.Schedule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Size-bounded in-process schedule cache (Section 11.4, ADR-16).
 */
@Configuration
public class CacheConfig {

    @Bean
    public Cache<String, Schedule> scheduleCache(
            @Value("${bond.cache.schedule.max-size:50000}") long maxSize) {
        return Caffeine.newBuilder()
                .maximumSize(Math.max(1L, maxSize))
                .recordStats()
                .build();
    }
}
