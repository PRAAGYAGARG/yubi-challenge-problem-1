package com.yubi.bondengine.adapter.in.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.yubi.bondengine.adapter.in.rest.DtoMapper;
import com.yubi.bondengine.adapter.in.rest.JacksonConfig;
import com.yubi.bondengine.adapter.in.rest.dto.PricingDtos;
import com.yubi.bondengine.application.BatchPricingService;
import com.yubi.bondengine.application.MarketDataService;
import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.application.ReplayService;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.application.port.out.FeedCursorRepository;
import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.calendar.BusinessDayConvention;
import com.yubi.bondengine.domain.calendar.CalendarRegistry;
import com.yubi.bondengine.domain.daycount.DayCountConvention;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import com.yubi.bondengine.domain.model.CouponRounding;
import com.yubi.bondengine.domain.model.Frequency;
import com.yubi.bondengine.domain.model.InstrumentType;
import com.yubi.bondengine.domain.model.NumericPolicy;
import com.yubi.bondengine.domain.model.PricingMode;
import com.yubi.bondengine.domain.model.PricingRequest;
import com.yubi.bondengine.domain.model.RateStep;
import com.yubi.bondengine.domain.model.StubRule;
import com.yubi.bondengine.domain.solver.DualSolverOracle;
import com.yubi.bondengine.domain.solver.OracleMode;
import com.yubi.bondengine.domain.trace.JsonValue;
import com.yubi.bondengine.domain.trace.PricingTrace;
import com.yubi.bondengine.domain.trace.ReplayOutcome;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import com.yubi.bondengine.domain.trace.Sha256;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.stereotype.Component;

/**
 * Self-verifying CLI entry point active in {@code eval} profile or when {@code bond.eval.mode} / {@code --replay-file} is set.
 */
@Component
@Conditional(EvalRunner.EvalActivationCondition.class)
public class EvalRunner implements CommandLineRunner, ExitCodeGenerator {

    private final Path outputDir;
    private final long seed;
    private final String mode;
    private final String inputPath;
    private final String replayFileProp;
    private final int portfolioSize;

    private final PricingService pricingService;
    private final BatchPricingService batchPricingService;
    private final ReplayService replayService;
    private final MarketDataService marketDataService;
    private final MarketDataRepository marketDataRepository;
    private final CalendarRegistry calendarRegistry;
    private final ObjectMapper objectMapper;

    private int exitCode;

    @Autowired
    public EvalRunner(
            @Value("${bond.eval.output-dir:/app/out}") Path outputDir,
            @Value("${bond.eval.seed:20261204}") long seed,
            @Value("${bond.eval.mode:full}") String mode,
            @Value("${bond.eval.input:}") String inputPath,
            @Value("${replay-file:}") String replayFileProp,
            @Value("${bond.eval.random-portfolio-size:1000}") int portfolioSize,
            PricingService pricingService,
            BatchPricingService batchPricingService,
            ReplayService replayService,
            MarketDataService marketDataService,
            MarketDataRepository marketDataRepository,
            CalendarRegistry calendarRegistry,
            ObjectMapper objectMapper) {
        this.outputDir = outputDir;
        this.seed = seed;
        this.mode = mode == null ? "full" : mode.trim().toLowerCase();
        this.inputPath = inputPath;
        this.replayFileProp = replayFileProp;
        this.portfolioSize = Math.max(10, portfolioSize);
        this.pricingService = pricingService;
        this.batchPricingService = batchPricingService;
        this.replayService = replayService;
        this.marketDataService = marketDataService;
        this.marketDataRepository = marketDataRepository;
        this.calendarRegistry = calendarRegistry;
        this.objectMapper = objectMapper;
    }

    /**
     * Standalone constructor for direct unit tests outside Spring context.
     */
    public EvalRunner(Path outputDir, long seed, String mode) {
        this.outputDir = outputDir;
        this.seed = seed;
        this.mode = mode == null ? "full" : mode.trim().toLowerCase();
        this.inputPath = "";
        this.replayFileProp = "";
        this.portfolioSize = 1000;
        this.calendarRegistry = CalendarRegistry.defaultRegistry();

        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        new JacksonConfig().strictJacksonCustomizer().customize(builder);
        this.objectMapper = builder.build();

        StandaloneStores stores = new StandaloneStores();
        this.marketDataRepository = stores;
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        RequestNormaliser normaliser = new RequestNormaliser(stores, NumericPolicy.DEFAULT, OracleMode.ALWAYS);
        this.pricingService = new PricingService(
                normaliser,
                calendarRegistry,
                Caffeine.newBuilder().maximumSize(50_000).build(),
                new DualSolverOracle(),
                stores,
                null,
                null,
                meters,
                true);
        this.batchPricingService = new BatchPricingService(
                normaliser,
                pricingService,
                Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors()),
                new Semaphore(4),
                10_000,
                64,
                Duration.ofSeconds(30));
        this.replayService = new ReplayService(stores, null, calendarRegistry, meters);
        this.marketDataService = new MarketDataService(stores, stores, null, meters);
    }

    @Override
    public void run(String... args) {
        try {
            String replayFile = resolveReplayFileArg(args, replayFileProp);
            if (replayFile != null && !replayFile.isBlank()) {
                runReplayFile(replayFile);
                return;
            }
            switch (mode) {
                case "bench" -> runBenchOnly();
                case "input" -> runInputFile();
                default -> runFullEval();
            }
        } catch (Exception ex) {
            ex.printStackTrace(System.err);
            exitCode = 1;
        }
    }

    private static String resolveReplayFileArg(String[] args, String propValue) {
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                if ("--replay-file".equals(a) && i + 1 < args.length) {
                    return args[i + 1];
                }
                if (a != null && a.startsWith("--replay-file=")) {
                    return a.substring("--replay-file=".length());
                }
            }
        }
        return propValue;
    }

    private void runReplayFile(String replayPath) throws Exception {
        String traceJson = Files.readString(Path.of(replayPath), StandardCharsets.UTF_8);
        ReplayVerifier.ReplayResult res = replayService.replayTraceJson(traceJson);
        System.out.println(objectMapper.writerWithDefaultPrettyPrinter()
                .writeValueAsString(DtoMapper.toReplayResponse(res)));
        exitCode = res.outcome() == ReplayOutcome.MATCH ? 0 : 1;
    }

    private void runBenchOnly() {
        List<PricingRequest> pool = RandomPortfolio.generate(seed, Math.min(200, portfolioSize), calendarRegistry);
        BenchmarkRunner.BenchmarkSuite suite = BenchmarkRunner.run(pool, calendarRegistry, true);
        ReportWriter.writeBenchmarkJson(outputDir, suite, objectMapper);
        for (BenchmarkRunner.BenchmarkEntry b : suite.entries()) {
            System.out.printf("%s (%s): ops=%d mean=%.2fus p50=%.2fus p95=%.2fus p99=%.2fus throughput=%.0f/s cv=%.2f%%%n",
                    b.id(), b.description(), b.operations(),
                    b.meanMicros(), b.p50Micros(), b.p95Micros(), b.p99Micros(),
                    b.throughputOpsPerSec(), b.cvPercent());
        }
        exitCode = 0;
    }

    private void runInputFile() throws Exception {
        if (inputPath == null || inputPath.isBlank()) {
            throw new IllegalArgumentException("--bond.eval.input=<path> is required when mode=input");
        }
        String raw = Files.readString(Path.of(inputPath));
        JsonNode root = objectMapper.readTree(raw);
        if (root.has("items")) {
            PricingDtos.BatchRequestDto batchDto = objectMapper.treeToValue(root, PricingDtos.BatchRequestDto.class);
            List<RequestNormaliser.RawPricingInput> rawItems = batchDto.items().stream()
                    .map(DtoMapper::toRawPricingInput)
                    .toList();
            BatchPricingService.BatchOutcome out = batchPricingService.priceBatch(rawItems);
            System.out.println(objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(DtoMapper.toBatchResponse(out, inputPath)));
            exitCode = out.failed() == 0 ? 0 : 1;
        } else {
            PricingDtos.PriceRequestDto reqDto = objectMapper.treeToValue(root, PricingDtos.PriceRequestDto.class);
            PricingService.PricedResult priced = pricingService.price(DtoMapper.toRawPricingInput(reqDto));
            System.out.println(objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(DtoMapper.toPriceResponse(priced)));
            exitCode = 0;
        }
    }

    private void runFullEval() throws Exception {
        long t0 = System.currentTimeMillis();
        List<String> failures = new ArrayList<>();

        // Steps 1, 2, 8: Bundled samples, Golden G1-G8, Elasticity E1-E2
        GoldenVerifier.GoldenReport golden = GoldenVerifier.verifySamplesAndGolden(
                objectMapper, pricingService, calendarRegistry);
        failures.addAll(golden.failures());

        // Steps 3 & 5: Random portfolio + Mathematical invariants + Dual-solver oracle audit
        List<PricingRequest> portfolio = RandomPortfolio.generate(seed, portfolioSize, calendarRegistry);
        InvariantAudit.AuditReport audit = InvariantAudit.audit(portfolio, calendarRegistry);
        if (audit.totalInvariantViolations() > 0) {
            failures.add("Invariant violations found: " + audit.totalInvariantViolations());
        }
        if (audit.oracleDiverged() > 0 || audit.oracleBothFailed() > 0) {
            failures.add("Oracle failures: diverged=" + audit.oracleDiverged()
                    + ", bothFailed=" + audit.oracleBothFailed());
        }

        // Step 4: Deterministic replay on every trace from Steps 1-3
        List<PricingTrace> allTraces = new ArrayList<>(golden.traces().size() + audit.traces().size());
        allTraces.addAll(golden.traces());
        allTraces.addAll(audit.traces());
        int replayMatch = 0;
        int replayMismatch = 0;
        int replayVersionMismatch = 0;
        for (PricingTrace t : allTraces) {
            ReplayOutcome outcome = replayService.replayTraceJson(t.traceCanonical()).outcome();
            switch (outcome) {
                case MATCH -> replayMatch++;
                case MISMATCH -> replayMismatch++;
                case ENGINE_VERSION_MISMATCH -> replayVersionMismatch++;
            }
        }
        if (replayMatch != allTraces.size()) {
            failures.add("Replay mismatches: " + (allTraces.size() - replayMatch) + " of " + allTraces.size());
        }

        // Step 6: 5,000 requests sequential vs BatchPricingService parity
        List<PricingRequest> fiveK = RandomPortfolio.enrichForThroughputMix(portfolio, 5_000, seed + 1L);
        StringBuilder seqHashBuilder = new StringBuilder(5_000 * 64);
        List<String> seqOutputHashes = new ArrayList<>(5_000);
        for (int i = 0; i < fiveK.size(); i++) {
            String h = pricingService.priceNormalised(fiveK.get(i)).trace().outputHash();
            seqOutputHashes.add(h);
            seqHashBuilder.append(i).append(':').append(h).append('\n');
        }
        String seqBatchHash = Sha256.hex(seqHashBuilder.toString());
        BatchPricingService.BatchOutcome batchOutcome = batchPricingService.priceNormalisedBatch(fiveK);
        boolean batchMatched = batchOutcome.failed() == 0
                && seqBatchHash.equals(batchOutcome.batchHash());
        if (batchMatched) {
            for (int i = 0; i < 5_000; i++) {
                if (!seqOutputHashes.get(i).equals(batchOutcome.results().get(i).priced().trace().outputHash())) {
                    batchMatched = false;
                    break;
                }
            }
        }
        if (!batchMatched) {
            failures.add("5,000-request sequential vs parallel batch hash parity failed");
        }

        // Step 7: FeedSimulator -> MarketDataService -> 20 CURVE prices -> newer commit -> replay
        marketDataService.resetInMemoryBuffers();
        List<MarketEvent> simEvents = FeedSimulator.generateEvents(seed, "EVAL-SIM-FEED", 3);
        int perCommit = simEvents.size() / 3;
        marketDataService.onEvents(simEvents.subList(0, perCommit * 2));
        MarketDataSnapshot snapCommit2 = marketDataRepository.findLatest("EVAL-SIM-FEED")
                .orElseThrow(() -> new IllegalStateException("Missing commit-2 snapshot"));

        List<String> curveInputHashes = new ArrayList<>(20);
        for (int i = 0; i < 20; i++) {
            RequestNormaliser.RawPricingInput curveInput = new RequestNormaliser.RawPricingInput(
                    new RequestNormaliser.RawTermSheet(
                            String.format("INR-CURVE-%02d", i + 1),
                            InstrumentType.FIXED,
                            "INR",
                            BigDecimal.valueOf(100),
                            LocalDate.of(2023, 12, 4),
                            LocalDate.of(2028 + (i % 5), 12, 4),
                            Frequency.SEMI_ANNUAL,
                            List.of(new RateStep(LocalDate.of(2023, 12, 4),
                                    BigDecimal.valueOf(650L + i * 10L, 4))),
                            DayCountConvention.ACT_365F,
                            BusinessDayConvention.MODIFIED_FOLLOWING,
                            "IN-SAMPLE",
                            false,
                            StubRule.NONE,
                            List.of(),
                            BigDecimal.valueOf(100),
                            CouponRounding.NONE),
                    LocalDate.of(2026, 12, 4),
                    2,
                    PricingMode.CURVE,
                    null,
                    null,
                    null,
                    "INR-GSEC",
                    String.valueOf(snapCommit2.snapshotId()),
                    "EVAL-SIM-FEED",
                    BigDecimal.valueOf(10L + i * 2L),
                    null,
                    OracleMode.ALWAYS,
                    true,
                    false);
            curveInputHashes.add(pricingService.price(curveInput).trace().inputHash());
        }

        // Commit 3 shifts the latest curve snapshot; replaying commit-2 priced bond must still MATCH
        marketDataService.onEvents(simEvents.subList(perCommit * 2, simEvents.size()));
        boolean curveReplayMatched = true;
        for (String h : curveInputHashes) {
            if (replayService.replayByHash(h).outcome() != ReplayOutcome.MATCH) {
                curveReplayMatched = false;
                break;
            }
        }
        if (!curveReplayMatched) {
            failures.add("Historical CURVE-mode replay failed after subsequent snapshot commit");
        }

        // Step 9: Benchmark suite B1-B8 (reduced eval budget)
        BenchmarkRunner.BenchmarkSuite benchmarks = BenchmarkRunner.run(portfolio, calendarRegistry, false);

        boolean passed = failures.isEmpty();
        long elapsedMs = System.currentTimeMillis() - t0;
        ReportWriter.writeEvalReports(
                outputDir, seed, mode, passed, elapsedMs,
                golden, audit, replayMatch, replayMismatch, replayVersionMismatch,
                batchMatched, fiveK.size(), curveInputHashes.size(), curveReplayMatched,
                benchmarks, failures, objectMapper);
        exitCode = passed ? 0 : 1;
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    static final class EvalActivationCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            Environment env = context.getEnvironment();
            if (env.acceptsProfiles(Profiles.of("eval"))) {
                return true;
            }
            String modeProp = env.getProperty("bond.eval.mode");
            if (modeProp != null && !modeProp.isBlank()) {
                return true;
            }
            String replayProp = env.getProperty("replay-file");
            return replayProp != null && !replayProp.isBlank();
        }
    }

    /**
     * Minimal self-contained in-memory store used ONLY by the 3-arg unit-test constructor.
     */
    private static final class StandaloneStores
            implements MarketDataRepository, FeedCursorRepository, TraceRepository {

        private final Map<Long, MarketDataSnapshot> snapshots = new ConcurrentHashMap<>();
        private final Map<String, MarketDataSnapshot> latestByFeed = new ConcurrentHashMap<>();
        private final Map<String, Long> cursors = new ConcurrentHashMap<>();
        private final Map<String, StoredTrace> traces = new ConcurrentHashMap<>();
        private long nextId = 1L;

        @Override
        public synchronized MarketDataSnapshot saveSnapshotAndAdvanceCursor(MarketDataSnapshot s, long seq) {
            MarketDataSnapshot saved = s.withSnapshotId(nextId++);
            snapshots.put(saved.snapshotId(), saved);
            latestByFeed.put(saved.feedId(), saved);
            cursors.merge(saved.feedId(), seq, Math::max);
            return saved;
        }

        @Override
        public Optional<MarketDataSnapshot> findLatest(String feedId) {
            return Optional.ofNullable(latestByFeed.get(feedId));
        }

        @Override
        public Optional<MarketDataSnapshot> findById(long snapshotId) {
            return Optional.ofNullable(snapshots.get(snapshotId));
        }

        @Override
        public long getLastSeq(String feedId) {
            return cursors.getOrDefault(feedId, 0L);
        }

        @Override
        public void saveIfAbsent(PricingTrace trace) {
            Long sid = trace.traceJson().get("marketData") instanceof JsonValue.JsonObject md
                    && md.get("snapshotId") instanceof JsonValue.JsonInteger id
                    ? id.value()
                    : null;
            traces.putIfAbsent(trace.inputHash(), new StoredTrace(
                    trace.inputHash(),
                    trace.engineVersion(),
                    "{}",
                    trace.requestCanonical(),
                    trace.traceCanonical(),
                    trace.outputHash(),
                    sid));
        }

        @Override
        public Optional<StoredTrace> findByInputHash(String inputHash) {
            return Optional.ofNullable(traces.get(inputHash));
        }
    }
}
