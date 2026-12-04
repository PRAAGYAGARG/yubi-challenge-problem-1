package com.yubi.bondengine.adapter.in.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.adapter.in.kafka.MarketEventJsonCodec;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

/**
 * Deterministic synthetic market-data stream generator (Section 10.3, 10.6, 13.4).
 * Generates 3 commits for {@code SIM-FEED-1}: INR-GSEC 11 tenors, 20 bond quotes, 200 demand observations per commit.
 */
@Component
@Profile("feed-sim")
public class FeedSimulator implements CommandLineRunner {

    private static final Logger LOG = LoggerFactory.getLogger(FeedSimulator.class);

    public static final String DEFAULT_FEED_ID = "SIM-FEED-1";
    public static final long DEFAULT_SEED = 20261204L;

    private static final BigDecimal[] INR_GSEC_TENORS = {
            new BigDecimal("0.25"), new BigDecimal("0.5"), new BigDecimal("1"),
            new BigDecimal("2"), new BigDecimal("3"), new BigDecimal("5"),
            new BigDecimal("7"), new BigDecimal("10"), new BigDecimal("15"),
            new BigDecimal("20"), new BigDecimal("30")
    };

    private static final long[] BASE_ZERO_RATE_MICROS = {
            64000, 65000, 66500, 68000, 69000, 70500, 71500, 72500, 73500, 74000, 74500
    };

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String marketDataTopic;
    private final long seed;

    public FeedSimulator(
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${bond.kafka.topics.market-data:market-data.events}") String marketDataTopic,
            @Value("${bond.eval.seed:20261204}") long seed) {
        this.kafkaTemplate = Objects.requireNonNull(kafkaTemplate, "kafkaTemplate");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.marketDataTopic = Objects.requireNonNull(marketDataTopic, "marketDataTopic");
        this.seed = seed;
    }

    @Override
    public void run(String... args) throws Exception {
        List<MarketEvent> events = generateEvents(seed, DEFAULT_FEED_ID, 3);
        List<CompletableFuture<SendResult<String, String>>> futures = new ArrayList<>(events.size());
        for (MarketEvent event : events) {
            String json = MarketEventJsonCodec.encode(objectMapper, event);
            futures.add(kafkaTemplate.send(marketDataTopic, event.feedId(), json));
        }
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).get(30, TimeUnit.SECONDS);
        kafkaTemplate.flush();
        LOG.info("Published {} deterministic market-data events (3 commits) to {}", events.size(), marketDataTopic);
    }

    public static List<MarketEvent> generateEvents() {
        return generateEvents(DEFAULT_SEED, DEFAULT_FEED_ID, 3);
    }

    public static List<MarketEvent> generateEvents(long seed, String feedId, int commits) {
        SplittableRandom rng = new SplittableRandom(seed);
        LocalDate baseDate = LocalDate.of(2026, 12, 4);
        List<MarketEvent> events = new ArrayList<>(commits * 232);
        long seq = 0L;

        for (int commit = 0; commit < commits; commit++) {
            LocalDate asOfDate = baseDate.plusDays(commit);
            String ts = asOfDate + "T09:3" + commit + ":00Z";
            long commitShiftMicros = commit * 500L;

            for (int t = 0; t < INR_GSEC_TENORS.length; t++) {
                seq++;
                long jitter = rng.nextLong(-200L, 201L);
                BigDecimal zeroRate = BigDecimal.valueOf(BASE_ZERO_RATE_MICROS[t] + commitShiftMicros + jitter, 6);
                events.add(MarketEvent.curvePoint(
                        "ev-" + feedId + "-" + seq,
                        feedId,
                        seq,
                        ts,
                        "INR-GSEC",
                        "INR",
                        INR_GSEC_TENORS[t],
                        zeroRate));
            }

            for (int b = 1; b <= 20; b++) {
                seq++;
                String instrId = String.format("IN-SIM-%02d", b);
                long midPriceMicros = 99_500_000L + (b - 10) * 150_000L + rng.nextLong(-50_000L, 50_001L);
                BigDecimal bid = BigDecimal.valueOf(midPriceMicros - 50_000L, 6);
                BigDecimal ask = BigDecimal.valueOf(midPriceMicros + 50_000L, 6);
                BigDecimal cleanPrice = BigDecimal.valueOf(midPriceMicros, 6);
                BigDecimal yield = BigDecimal.valueOf(68_000L + b * 250L + commitShiftMicros, 6);
                events.add(MarketEvent.bondQuote(
                        "ev-" + feedId + "-" + seq,
                        feedId,
                        seq,
                        ts,
                        instrId,
                        bid,
                        ask,
                        cleanPrice,
                        yield));
            }

            for (int d = 0; d < 200; d++) {
                seq++;
                String instrId = String.format("IN-SIM-%02d", (d % 20) + 1);
                long priceMicros = 98_000_000L + (d % 10) * 500_000L + rng.nextLong(-10_000L, 10_001L);
                BigDecimal price = BigDecimal.valueOf(priceMicros, 6);
                // Strictly monotone decreasing mean demand with price + bounded small deterministic noise
                double ratio = priceMicros / 100_000_000.0;
                long qtyUnits = Math.max(100L, Math.round(1_000_000.0 * Math.pow(ratio, -2.5)) + rng.nextLong(-50L, 51L));
                events.add(MarketEvent.demandObs(
                        "ev-" + feedId + "-" + seq,
                        feedId,
                        seq,
                        ts,
                        instrId,
                        price,
                        BigDecimal.valueOf(qtyUnits)));
            }

            seq++;
            events.add(MarketEvent.snapshotCommit(
                    "ev-" + feedId + "-" + seq,
                    feedId,
                    seq,
                    ts,
                    asOfDate));
        }
        return events;
    }
}
