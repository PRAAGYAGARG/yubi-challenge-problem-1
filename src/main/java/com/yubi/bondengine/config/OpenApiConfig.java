package com.yubi.bondengine.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Swagger UI metadata configuration (Section 3.4, 9).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI bondEngineOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("High-Precision Bond Pricing Engine")
                        .version("1.0.0")
                        .description("Deterministic fixed-income pricing, replayable SHA-256 traces, "
                                + "dual-solver yield oracle, market-data snapshots, and demand elasticity."));
    }
}
