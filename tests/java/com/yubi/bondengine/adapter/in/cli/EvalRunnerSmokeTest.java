package com.yubi.bondengine.adapter.in.cli;

import com.yubi.bondengine.BondEngineApplication;
import com.yubi.bondengine.domain.model.EngineVersion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class EvalRunnerSmokeTest {

    @Test
    void writesEvaluationReportAndExitsZero(@TempDir Path tempDir) throws Exception {
        EvalRunner runner = new EvalRunner(tempDir, 20261204L, "full");
        runner.run();

        assertThat(runner.getExitCode()).isEqualTo(0);
        String report = Files.readString(tempDir.resolve("eval-report.md"));
        assertThat(report)
                .contains("RESULT: PASS")
                .contains("Golden Verification Table (G1-G8)")
                .contains("Oracle Verdict Histogram")
                .contains("Replay Outcome Histogram")
                .contains(EngineVersion.ENGINE_NUMERIC_VERSION);
        assertThat(Files.readString(tempDir.resolve("eval-report.json")))
                .contains("\"result\"")
                .contains("\"PASS\"");
        assertThat(Files.exists(tempDir.resolve("benchmark.json"))).isTrue();
    }

    @Test
    void replaysSavedTraceFileFromCliFlag(@TempDir Path tempDir) throws Exception {
        com.yubi.bondengine.domain.model.TermSheet g1 = new com.yubi.bondengine.domain.model.TermSheet(
                "REPLAY-CLI",
                com.yubi.bondengine.domain.model.InstrumentType.FIXED,
                "USD",
                java.math.BigDecimal.valueOf(100),
                java.time.LocalDate.of(2007, 11, 15),
                java.time.LocalDate.of(2017, 11, 15),
                com.yubi.bondengine.domain.model.Frequency.SEMI_ANNUAL,
                java.util.List.of(new com.yubi.bondengine.domain.model.RateStep(
                        java.time.LocalDate.of(2007, 11, 15),
                        new java.math.BigDecimal("0.0575"))),
                com.yubi.bondengine.domain.daycount.DayCountConvention.THIRTY_360_US,
                com.yubi.bondengine.domain.calendar.BusinessDayConvention.UNADJUSTED,
                "WEEKENDS",
                false,
                com.yubi.bondengine.domain.model.StubRule.NONE,
                java.util.List.of(),
                java.math.BigDecimal.valueOf(100),
                com.yubi.bondengine.domain.model.CouponRounding.NONE);
        com.yubi.bondengine.domain.model.PricingRequest req =
                com.yubi.bondengine.domain.model.PricingRequest.forYield(
                        g1,
                        java.time.LocalDate.of(2008, 2, 15),
                        com.yubi.bondengine.domain.model.Frequency.SEMI_ANNUAL,
                        new java.math.BigDecimal("0.065"),
                        com.yubi.bondengine.domain.model.NumericPolicy.DEFAULT);
        com.yubi.bondengine.domain.pricing.PricingEngine.PricingOutcome out =
                com.yubi.bondengine.domain.pricing.PricingEngine.price(
                        req, com.yubi.bondengine.domain.calendar.CalendarRegistry.defaultRegistry());
        com.yubi.bondengine.domain.trace.PricingTrace trace =
                com.yubi.bondengine.domain.trace.TraceBuilder.build(req, out);
        Path traceFile = tempDir.resolve("trace.json");
        Files.writeString(traceFile, trace.traceCanonical());

        EvalRunner runner = new EvalRunner(tempDir, 20261204L, "full");
        runner.run("--replay-file", traceFile.toString());
        assertThat(runner.getExitCode()).isZero();
    }

    @Test
    void continuesWhenOutputDirectoryIsNotWritable(@TempDir Path tempDir) throws Exception {
        Path blockingFile = tempDir.resolve("not-a-dir");
        Files.writeString(blockingFile, "x");
        EvalRunner runner = new EvalRunner(blockingFile.resolve("child"), 20261204L, "full");
        runner.run();

        assertThat(runner.getExitCode()).isEqualTo(0);
    }

    @Test
    void bootsSpringContextInEvalProfile(@TempDir Path tempDir) throws Exception {
        AtomicInteger exitCode = new AtomicInteger(-1);
        BondEngineApplication.mainWithExit(
                new String[]{
                        "--spring.profiles.active=eval",
                        "--bond.eval.output-dir=" + tempDir
                },
                exitCode::set);
        assertThat(exitCode.get()).isZero();
        assertThat(Files.exists(tempDir.resolve("eval-report.md"))).isTrue();
    }
}
