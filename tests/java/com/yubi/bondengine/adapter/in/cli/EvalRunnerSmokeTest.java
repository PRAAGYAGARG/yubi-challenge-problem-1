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
        assertThat(Files.readString(tempDir.resolve("eval-report.md")))
                .contains("RESULT: PASS")
                .contains(EngineVersion.ENGINE_NUMERIC_VERSION);
        assertThat(Files.readString(tempDir.resolve("eval-report.json")))
                .contains("\"result\"")
                .contains("\"PASS\"");
        assertThat(Files.exists(tempDir.resolve("benchmark.json"))).isTrue();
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
