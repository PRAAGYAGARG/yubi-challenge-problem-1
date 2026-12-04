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
 * Formats and persists evaluation & benchmark artifacts ({@code eval-report.md}, {@code eval-report.json}, {@code benchmark.json}) per Section 14.6.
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
            int replayMatch,
            int replayMismatch,
            int replayVersionMismatch,
            boolean batchMatched,
            int batchSize,
            int curveCount,
            boolean curveReplayMatched,
            BenchmarkRunner.BenchmarkSuite benchmarks,
            List<String> failureMessages,
            ObjectMapper mapper) {
        String ts = Instant.now().toString();
        String resultStr = passed ? "PASS" : "FAIL (" + failureMessages.size() + " failures)";
        int replayChecked = replayMatch + replayMismatch + replayVersionMismatch;
        BenchmarkRunner.BenchmarkEnvironment env = benchmarks.environment();

        StringBuilder md = new StringBuilder();
        md.append("# Bond Engine Evaluation Report\n\n")
                .append("- Engine Version: ").append(EngineVersion.ENGINE_NUMERIC_VERSION).append('\n')
                .append("- JVM: ").append(env.jvmName()).append(" ").append(env.jvmVersion()).append('\n')
                .append("- Processors: ").append(env.logicalCores()).append('\n')
                .append("- Seed: ").append(seed).append('\n')
                .append("- Timestamp (UTC): ").append(ts).append('\n')
                .append("- Profile: eval (").append(mode).append(")\n")
                .append("- Elapsed (ms): ").append(elapsedMs).append("\n\n")
                .append("## Step Verification Summary\n\n")
                .append("| Step | Checks Run | Passed | Failed | Status | Details |\n")
                .append("|---|---:|---:|---:|---|---|\n");

        int sampleFail = golden.failures().stream().anyMatch(f -> f.startsWith("Sample")) ? 1 : 0;
        md.append(String.format(Locale.ROOT,
                "| 1. Sample Portfolio Round-Trip | %d | %d | %d | %s | max abs(y_solved - y_orig) = %.3e (tol 1e-10) |%n",
                golden.sampleCount(), Math.max(0, golden.sampleCount() - sampleFail), sampleFail,
                sampleFail == 0 ? "PASS" : "FAIL", golden.sampleMaxRoundTripError()));

        int goldenPass = (int) golden.goldenResults().stream().filter(GoldenVerifier.GoldenCaseResult::passed).count();
        int goldenFail = golden.goldenResults().size() - goldenPass;
        md.append(String.format(Locale.ROOT,
                "| 2. Golden Cases (G1-G8) | %d | %d | %d | %s | max price err = %.3e (tol 1e-8), max rel risk = %.3e (tol 1e-6) |%n",
                golden.goldenCount(), goldenPass, goldenFail,
                goldenFail == 0 ? "PASS" : "FAIL", golden.maxPriceError(), golden.maxRelRiskError()));

        int invViolations = audit.totalInvariantViolations();
        int invPassed = Math.max(0, audit.casesChecked() - Math.min(audit.casesChecked(), invViolations));
        md.append(String.format(Locale.ROOT,
                "| 3. Random Portfolio Invariants | %d | %d | %d | %s | violations = %d (03=%d,04=%d,05=%d,06=%d,07=%d,08=%d,11=%d), max RT = %.3e, p99 RT = %.3e |%n",
                audit.casesChecked(), invPassed, invViolations,
                invViolations == 0 ? "PASS" : "FAIL",
                invViolations,
                audit.inv03Failures(), audit.inv04Failures(), audit.inv05Failures(),
                audit.inv06Failures(), audit.inv07Failures(), audit.inv08Failures(), audit.inv11Failures(),
                audit.maxRoundTripError(), audit.p99RoundTripError()));

        int replayFail = replayMismatch + replayVersionMismatch;
        md.append(String.format(Locale.ROOT,
                "| 4. Deterministic Replay Verification | %d | %d | %d | %s | %d / %d MATCH |%n",
                replayChecked, replayMatch, replayFail,
                replayFail == 0 ? "PASS" : "FAIL", replayMatch, replayChecked));

        int oracleFail = audit.oracleDiverged() + audit.oracleBothFailed();
        int oraclePass = Math.max(0, audit.casesChecked() - oracleFail);
        md.append(String.format(Locale.ROOT,
                "| 5. Dual-Solver Oracle Audit | %d | %d | %d | %s | AGREE=%d, BRENT=%d, DIVERGED=%d, BOTH_FAILED=%d |%n",
                audit.casesChecked(), oraclePass, oracleFail,
                oracleFail == 0 ? "PASS" : "FAIL",
                audit.oracleAgreed(), audit.oracleBrentUsed(), audit.oracleDiverged(), audit.oracleBothFailed()));

        md.append(String.format(Locale.ROOT,
                "| 6. Parallel Batch Parity | %d | %d | %d | %s | batchHash + all outputHashes equal = %s |%n",
                batchSize, batchMatched ? batchSize : 0, batchMatched ? 0 : 1,
                batchMatched ? "PASS" : "FAIL", batchMatched));

        md.append(String.format(Locale.ROOT,
                "| 7. Feed Simulator + Historical Replay | %d | %d | %d | %s | %d CURVE prices, replay = %s |%n",
                curveCount, curveReplayMatched ? curveCount : 0, curveReplayMatched ? 0 : 1,
                curveReplayMatched ? "PASS" : "FAIL", curveCount, curveReplayMatched ? "MATCH" : "MISMATCH"));

        int elastFail = golden.failures().stream().anyMatch(f -> f.startsWith("E1.") || f.startsWith("E2.")) ? 1 : 0;
        md.append(String.format(Locale.ROOT,
                "| 8. Elasticity Estimator (E1-E2) | 2 | %d | %d | %s | max error = %.3e (tol 1e-6) |%n",
                2 - elastFail, elastFail, elastFail == 0 ? "PASS" : "FAIL", golden.elasticityMaxError()));

        md.append("\n## Golden Verification Table (G1-G8)\n\n")
                .append("| ID | Expected | Actual | Absolute Difference | Status |\n")
                .append("|---|---|---|---:|---|\n");
        for (GoldenVerifier.GoldenCaseResult g : golden.goldenResults()) {
            md.append(String.format(Locale.ROOT,
                    "| %s | %s | %s | %.3e | %s |%n",
                    g.id(), g.expected(), g.actual(), g.absDiff(), g.passed() ? "PASS" : "FAIL"));
        }

        md.append("\n## Oracle Verdict Histogram\n\n")
                .append("| Verdict | Count |\n")
                .append("|---|---:|\n")
                .append("| AGREE | ").append(audit.oracleAgreed()).append(" |\n")
                .append("| NEWTON_FAILED_BRENT_USED | ").append(audit.oracleBrentUsed()).append(" |\n")
                .append("| DIVERGED | ").append(audit.oracleDiverged()).append(" |\n")
                .append("| BOTH_FAILED | ").append(audit.oracleBothFailed()).append(" |\n")
                .append("| SKIPPED | 0 |\n");

        md.append("\n## Replay Outcome Histogram\n\n")
                .append("| Outcome | Count |\n")
                .append("|---|---:|\n")
                .append("| MATCH | ").append(replayMatch).append(" |\n")
                .append("| MISMATCH | ").append(replayMismatch).append(" |\n")
                .append("| ENGINE_VERSION_MISMATCH | ").append(replayVersionMismatch).append(" |\n");

        md.append("\n## Benchmarks (").append(benchmarks.budgetMode()).append(")\n\n")
                .append("- Hardware / OS: ").append(env.cpuModel()).append(" | ").append(env.os()).append('\n')
                .append("- Container Limits: cpu=").append(env.containerCpuLimit())
                .append(", memory=").append(env.containerMemoryLimit())
                .append(", maxHeapMb=").append(env.maxHeapMb()).append('\n')
                .append("- JVM Flags: ").append(env.jvmFlags().isEmpty() ? "(default)" : String.join(" ", env.jvmFlags())).append("\n\n")
                .append("| Benchmark | Description | Ops | Mean (us) | p50 (us) | p95 (us) | p99 (us) | Max (us) | Throughput (ops/s) | StdDev | CV (%) | Heap (MB) | GC Pause (ms) |\n")
                .append("|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");

        for (BenchmarkRunner.BenchmarkEntry b : benchmarks.entries()) {
            md.append(String.format(Locale.ROOT,
                    "| %s | %s | %d | %.2f | %.2f | %.2f | %.2f | %.2f | %.0f | %.0f | %.2f%s | %.1f | %d |\n",
                    b.id(), b.description(), b.operations(),
                    b.meanMicros(), b.p50Micros(), b.p95Micros(), b.p99Micros(), b.maxMicros(),
                    b.throughputOpsPerSec(), b.throughputStdDevOpsPerSec(),
                    b.cvPercent(), b.cvUnstable() ? " (UNSTABLE)" : "",
                    b.heapUsedMb(), b.gcPauseMs()));
        }

        if (!failureMessages.isEmpty()) {
            md.append("\n## Failures (first ")
                    .append(Math.min(10, failureMessages.size()))
                    .append(" of ")
                    .append(failureMessages.size())
                    .append(")\n\n");
            for (int i = 0; i < Math.min(10, failureMessages.size()); i++) {
                md.append("- ").append(failureMessages.get(i)).append('\n');
            }
        }
        md.append("\nRESULT: ").append(resultStr).append('\n');

        System.out.println(md);

        Map<String, Object> json = new LinkedHashMap<>();
        json.put("engineVersion", EngineVersion.ENGINE_NUMERIC_VERSION);
        json.put("jvm", env.jvmName() + " " + env.jvmVersion());
        json.put("processors", env.logicalCores());
        json.put("seed", seed);
        json.put("mode", mode);
        json.put("timestampUtc", ts);
        json.put("elapsedMs", elapsedMs);
        json.put("result", passed ? "PASS" : "FAIL");
        json.put("failureCount", failureMessages.size());
        json.put("sampleCount", golden.sampleCount());
        json.put("sampleMaxRoundTripError", golden.sampleMaxRoundTripError());
        json.put("goldenCount", golden.goldenCount());
        json.put("goldenResults", golden.goldenResults());
        json.put("goldenMaxPriceError", golden.maxPriceError());
        json.put("goldenMaxRelRiskError", golden.maxRelRiskError());
        json.put("elasticityMaxError", golden.elasticityMaxError());
        json.put("portfolioSize", audit.casesChecked());
        json.put("invariantViolations", audit.totalInvariantViolations());
        json.put("oracle", Map.of(
                "AGREE", audit.oracleAgreed(),
                "NEWTON_FAILED_BRENT_USED", audit.oracleBrentUsed(),
                "DIVERGED", audit.oracleDiverged(),
                "BOTH_FAILED", audit.oracleBothFailed(),
                "SKIPPED", 0));
        json.put("replay", Map.of(
                "checked", replayChecked,
                "MATCH", replayMatch,
                "MISMATCH", replayMismatch,
                "ENGINE_VERSION_MISMATCH", replayVersionMismatch));
        json.put("batchParity", Map.of("size", batchSize, "matched", batchMatched));
        json.put("marketDataCurveReplay", Map.of("priced", curveCount, "matched", curveReplayMatched));
        json.put("failures", failureMessages.subList(0, Math.min(10, failureMessages.size())));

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
        payload.put("environment", suite.environment());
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
