package com.yubi.bondengine;

import java.util.function.IntConsumer;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Entry point for the deterministic bond pricing engine across all runtime profiles.
 */
@SpringBootApplication
public class BondEngineApplication {

    public static void main(String[] args) {
        mainWithExit(args, System::exit);
    }

    public static void mainWithExit(String[] args, IntConsumer exitHandler) {
        ConfigurableApplicationContext context = SpringApplication.run(BondEngineApplication.class, args);
        if (!context.getBeansOfType(ExitCodeGenerator.class).isEmpty()) {
            exitHandler.accept(SpringApplication.exit(context));
        }
    }
}
