package com.yubi.bondengine.adapter.in.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.domain.model.EngineVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Formats and persists evaluation & benchmark artifacts ({@code eval-report.md}, {@code eval-report.json}, {@code benchmark.json}).
 */
public final class ReportWriter {

    private ReportWriter() {
    }

    public static void writeEvalReports(
            Path outputDir,
            long seed,
            String mode,
            boolean passed,
            long elapsedMs,
            GoldenVerifier.GoldenReport golden,
            InvariantAudit.AuditReport audit,
            int replayChecked,
            int replayMatches,
            boolean batchMatched,
            int batchSize,
            int curveCount,
            boolean curveReplayMatched,
            BenchmarkRunner.BenchmarkSuite benchmarks,
            List<String> failureMessages,
            ObjectMapper mapper) {
        String ts = Instant.now().toString();
        String resultStr = passed ? "PASS" : "FAIL";

        StringBuilder md = new StringBuilder();
        md.append("# Bond Engine Evaluation Report\n\n")
                .append("- Engine Version: ").append(EngineVersion.ENGINE_NUMERIC_VERSION).append('\n')
                .append("- JVM: ").append(System.getProperty("java.version")).append('\n')
                .append("- Processors: ").append(Runtime.getRuntime().availableProcessors()).append('\n')
                .append("- Seed: ").append(seed).append('\n')
                .append("- Timestamp (UTC): ").append(ts).append('\n')
                .append("- Profile: eval (").append(mode).append(")\n")
                .append("- Elapsed (ms): ").append(elapsedMs).append("\n\n")
                .append("## Verification Summary\n\n")
                .append("| Check | Result | Metric |\n")
                .append("|---|---|---|\n")
                .append(String.format(Locale.ROOT,
                        "| 1. Sample Portfolio (%d) Round-Trip | %s | max |y_solved - y_orig| = %.3e (tol 1e-10) |%n",
                        golden.sampleCount(), golden.failures().isEmpty() ? "PASS" : "FAIL", golden.sampleMaxRoundTripError()))
                .append(String.format(Locale.ROOT,
                        "| 2. Golden Cases (G1-G%d) | %s | max price err = %.3e (tol 1e-8), max rel risk = %.3e (tol 1e-6) |%n",
                        golden.goldenCount(), golden.failures().isEmpty() ? "PASS" : "FAIL",
                        golden.maxPriceError(), golden.maxRelRiskError()))
                .append(String.format(Locale.ROOT,
                        "| 3. Random Portfolio (%d) Invariants | %s | violations = %d (03=%d,04=%d,05=%d,06=%d,07=%d,08=%d,11=%d), max RT = %.3e, p99 RT = %.3e |%n",
                        audit.casesChecked(), audit.totalInvariantViolations() == 0 ? "PASS" : "FAIL",
                        audit.totalInvariantViolations(),
                        audit.inv03Failures(), audit.inv04Failures(), audit.inv05Failures(),
                        audit.inv06Failures(), audit.inv07Failures(), audit.inv08Failures(), audit.inv11Failures(),
                        audit.maxRoundTripError(), audit.p99RoundTripError()))
                .append(String.format(Locale.ROOT,
                        "| 4. Deterministic Replay Verification | %s | %d / %d MATCH |%n",
                        replayMatches == replayChecked ? "PASS" : "FAIL", replayMatches, replayChecked))
                .append(String.format(Locale.ROOT,
                        "| 5. Dual-Solver Oracle Audit (%d) | %s | AGREE=%d, BRENT=%d, DIVERGED=%d, BOTH_FAILED=%d |%n",
                        audit.casesChecked(),
                        (audit.oracleDiverged() == 0 && audit.oracleBothFailed() == 0) ? "PASS" : "FAIL",
                        audit.oracleAgreed(), audit.oracleBrentUsed(), audit.oracleDiverged(), audit.oracleBothFailed()))
                .append(String.format(Locale.ROOT,
                        "| 6. Parallel Batch Parity (N=%d) | %s | batchHash + all outputHashes equal = %s |%n",
                        batchSize, batchMatched ? "PASS" : "FAIL", batchMatched))
                .append(String.format(Locale.ROOT,
                        "| 7. Feed Simulator + Historical Replay | %s | %d CURVE prices, replay = %s |%n",
                        curveReplayMatched ? "PASS" : "FAIL", curveCount, curveReplayMatched ? "MATCH" : "MISMATCH"))
                .append(String.format(Locale.ROOT,
                        "| 8. Elasticity Estimator (E1-E2) | %s | max error = %.3e (tol 1e-6) |%n",
                        golden.failures().isEmpty() ? "PASS" : "FAIL", golden.elasticityMaxError()))
                .append("\n## Benchmarks (").append(benchmarks.budgetMode()).append(")\n\n")
                .append("| Benchmark | Description | Ops | p50 (us) | p95 (us) | p99 (us) | Throughput (ops/s) | Heap (MB) | GC Pause (ms) |\n")
                .append("|---|---|---:|---:|---:|---:|---:|---:|---:|\n");

        for (BenchmarkRunner.BenchmarkEntry b : benchmarks.entries()) {
            md.append(String.format(Locale.ROOT,
                    "| %s | %s | %d | %.2f | %.2f | %.2f | %.0f | %.1f | %d |\n",
                    b.id(), b.description(), b.operations(),
                    b.p50Micros(), b.p95Micros(), b.p99Micros(),
                    b.throughputOpsPerSec(), b.heapUsedMb(), b.gcPauseMs()));
        }

        if (!failureMessages.isEmpty()) {
            md.append("\n## Failures\n\n");
            for (String f : failureMessages) {
                md.append("- ").append(f).append('\n');
            }
        }
        md.append("\nRESULT: ").append(resultStr).append('\n');

        System.out.println(md);

        Map<String, Object> json = new LinkedHashMap<>();
        json.put("engineVersion", EngineVersion.ENGINE_NUMERIC_VERSION);
        json.put("seed", seed);
        json.put("mode", mode);
        json.put("timestampUtc", ts);
        json.put("elapsedMs", elapsedMs);
        json.put("result", resultStr);
        json.put("sampleCount", golden.sampleCount());
        json.put("sampleMaxRoundTripError", golden.sampleMaxRoundTripError());
        json.put("goldenCount", golden.goldenCount());
        json.put("goldenMaxPriceError", golden.maxPriceError());
        json.put("goldenMaxRelRiskError", golden.maxRelRiskError());
        json.put("elasticityMaxError", golden.elasticityMaxError());
        json.put("portfolioSize", audit.casesChecked());
        json.put("invariantViolations", audit.totalInvariantViolations());
        json.put("oracle", Map.of(
                "agreed", audit.oracleAgreed(),
                "brentUsed", audit.oracleBrentUsed(),
                "diverged", audit.oracleDiverged(),
                "bothFailed", audit.oracleBothFailed()));
        json.put("replay", Map.of("checked", replayChecked, "matches", replayMatches));
        json.put("batchParity", Map.of("size", batchSize, "matched", batchMatched));
        json.put("marketDataCurveReplay", Map.of("priced", curveCount, "matched", curveReplayMatched));
        json.put("failures", failureMessages);

        try {
            Files.createDirectories(outputDir);
            Files.writeString(outputDir.resolve("eval-report.md"), md.toString(), StandardCharsets.UTF_8);
            Files.writeString(outputDir.resolve("eval-report.json"),
                    mapper.writerWithDefaultPrettyPrinter().writeValueAsString(json) + "\n",
                    StandardCharsets.UTF_8);
            writeBenchmarkJson(outputDir, benchmarks, mapper);
        } catch (IOException ex) {
            System.err.println("Output directory not writable (" + outputDir + "): " + ex.getMessage());
        }
    }

    public static void writeBenchmarkJson(
            Path outputDir, BenchmarkRunner.BenchmarkSuite suite, ObjectMapper mapper) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("engineVersion", EngineVersion.ENGINE_NUMERIC_VERSION);
        payload.put("jvm", System.getProperty("java.version"));
        payload.put("processors", Runtime.getRuntime().availableProcessors());
        payload.put("budgetMode", suite.budgetMode());
        payload.put("timestampUtc", Instant.now().toString());
        payload.put("benchmarks", suite.entries());
        try {
            Files.createDirectories(outputDir);
            Files.writeString(outputDir.resolve("benchmark.json"),
                    mapper.writerWithDefaultPrettyPrinter().writeValueAsString(payload) + "\n",
                    StandardCharsets.UTF_8);
        } catch (IOException ex) {
            System.err.println("Benchmark output directory not writable (" + outputDir + "): " + ex.getMessage());
        }
    }
}
