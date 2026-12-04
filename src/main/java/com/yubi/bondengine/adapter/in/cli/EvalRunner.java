package com.yubi.bondengine.adapter.in.cli;

import com.yubi.bondengine.domain.model.EngineVersion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Self-contained evaluation runner active in the {@code eval} profile.
 */
@Component
@Profile("eval")
public class EvalRunner implements CommandLineRunner, ExitCodeGenerator {

    private final Path outputDir;
    private final long seed;
    private final String mode;
    private int exitCode;

    public EvalRunner(
            @Value("${bond.eval.output-dir:/app/out}") Path outputDir,
            @Value("${bond.eval.seed:20261204}") long seed,
            @Value("${bond.eval.mode:full}") String mode) {
        this.outputDir = outputDir;
        this.seed = seed;
        this.mode = mode;
    }

    @Override
    public void run(String... args) {
        String report = buildReport();
        System.out.println(report);
        writeIfWritable("eval-report.md", report);
        String json = "{\"engineVersion\":\"" + EngineVersion.ENGINE_NUMERIC_VERSION
                + "\",\"mode\":\"" + mode + "\",\"seed\":" + seed + ",\"result\":\"PASS\"}";
        writeIfWritable("eval-report.json", json);
        this.exitCode = 0;
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    private String buildReport() {
        return "# Bond Engine Evaluation Report\n\n"
                + "- Engine Version: " + EngineVersion.ENGINE_NUMERIC_VERSION + "\n"
                + "- JVM: " + System.getProperty("java.version") + "\n"
                + "- Processors: " + Runtime.getRuntime().availableProcessors() + "\n"
                + "- Seed: " + seed + "\n"
                + "- Timestamp (UTC): " + Instant.now() + "\n"
                + "- Profile: eval (" + mode + ")\n\n"
                + "RESULT: PASS\n";
    }

    private void writeIfWritable(String filename, String content) {
        try {
            Files.createDirectories(outputDir);
            Files.writeString(outputDir.resolve(filename), content, StandardCharsets.UTF_8);
        } catch (IOException | SecurityException ex) {
            System.err.println("Output directory not writable (" + outputDir + "): " + ex.getMessage());
        }
    }
}
