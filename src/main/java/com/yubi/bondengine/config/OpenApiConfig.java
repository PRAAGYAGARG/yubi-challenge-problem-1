package com.yubi.bondengine.config;

import com.fasterxml.jackson.databind.JavaType;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import java.math.BigDecimal;
import org.springdoc.core.customizers.PropertyCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Swagger UI metadata configuration.
 */
@Configuration
public class OpenApiConfig {

    static {
        SpringDocUtils.getConfig().replaceWithSchema(BigDecimal.class, new StringSchema());
    }

    @Bean
    public OpenAPI bondEngineOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("High-Precision Bond Pricing Engine")
                        .version("1.0.0")
                        .description("Deterministic fixed-income pricing, replayable SHA-256 traces, "
                                + "dual-solver yield oracle, market-data snapshots, and demand elasticity."));
    }

    @Bean
    @SuppressWarnings({"rawtypes", "unchecked"})
    public PropertyCustomizer bigDecimalAsStringPropertyCustomizer() {
        return (property, type) -> {
            if (property != null && type != null) {
                boolean isDecimal = type.getType() == BigDecimal.class
                        || (type.getType() instanceof JavaType jt && jt.hasRawClass(BigDecimal.class));
                if (isDecimal) {
                    property.setType("string");
                    property.setFormat(null);
                }
            }
            return property;
        };
    }
}
