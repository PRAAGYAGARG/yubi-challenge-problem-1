package com.yubi.bondengine.adapter.rest;

import com.yubi.bondengine.adapter.in.rest.SwaggerExamples;
import com.yubi.bondengine.application.MarketDataService;
import com.yubi.bondengine.domain.marketdata.MarketEvent;
import com.yubi.bondengine.domain.model.EngineVersion;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PricingApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MarketDataService marketDataService;

    private static final String G1_TERMSHEET = """
            {
              "instrumentId": "EXCEL-PARITY-1",
              "type": "FIXED",
              "currency": "USD",
              "faceValue": "100",
              "issueDate": "2007-11-15",
              "maturityDate": "2017-11-15",
              "couponFrequency": "SEMI_ANNUAL",
              "couponRates": [{"effectiveFrom": "2007-11-15", "rate": "0.0575"}],
              "dayCount": "THIRTY_360_US",
              "businessDayConvention": "UNADJUSTED",
              "calendarId": "WEEKENDS",
              "endOfMonth": false,
              "stubRule": "NONE",
              "redemptionPercent": "100"
            }
            """;

    @Test
    void schedulePriceTraceReplayBatchElasticityMarketDataAndSwaggerEndpointsWork() throws Exception {
        // 1. Schedule
        mockMvc.perform(post("/v1/schedule")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"termSheet\":" + G1_TERMSHEET + ",\"settlementDate\":\"2008-02-15\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Engine-Version", EngineVersion.ENGINE_NUMERIC_VERSION))
                .andExpect(jsonPath("$.cashflows", hasSize(20)))
                .andExpect(jsonPath("$.cashflows[0].remaining", is(true)));

        // 2. Price (YIELD) with trace + verify string decimals and idempotent hashes
        String priceReq = SwaggerExamples.G1_YIELD_PRICE_REQ;

        MvcResult priceRes = mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(priceReq))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Engine-Version", EngineVersion.ENGINE_NUMERIC_VERSION))
                .andExpect(jsonPath("$.engineVersion", is(EngineVersion.ENGINE_NUMERIC_VERSION)))
                .andExpect(jsonPath("$.result.cleanPrice", is("94.6343616213")))
                .andExpect(jsonPath("$.result.dirtyPrice", is("96.0718616213")))
                .andExpect(jsonPath("$.result.accruedInterest", is("1.4375")))
                .andExpect(jsonPath("$.result.solver").doesNotExist())
                .andExpect(jsonPath("$.result.cashflows[0].remaining").doesNotExist())
                .andExpect(jsonPath("$.diagnostics.computeMicros").isNumber())
                .andExpect(jsonPath("$.diagnostics.persistMicros").isNumber())
                .andExpect(jsonPath("$.diagnostics.totalMicros").isNumber())
                .andExpect(jsonPath("$.diagnostics.illConditioned").doesNotExist())
                .andExpect(jsonPath("$.diagnostics.residualRaw").doesNotExist())
                .andExpect(jsonPath("$.diagnostics.yieldGapRaw").doesNotExist())
                .andExpect(jsonPath("$.trace", notNullValue()))
                .andReturn();

        MvcResult priceRes2 = mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(priceReq))
                .andExpect(status().isOk())
                .andReturn();

        com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
        com.fasterxml.jackson.databind.JsonNode root = om.readTree(priceRes.getResponse().getContentAsString());
        com.fasterxml.jackson.databind.JsonNode root2 = om.readTree(priceRes2.getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(root.get("result").get("cleanPrice").isTextual()).isTrue();
        org.assertj.core.api.Assertions.assertThat(root.get("result").get("dirtyPrice").isTextual()).isTrue();
        org.assertj.core.api.Assertions.assertThat(root.get("result").get("accruedInterest").isTextual()).isTrue();
        org.assertj.core.api.Assertions.assertThat(root.get("inputHash")).isEqualTo(root2.get("inputHash"));
        org.assertj.core.api.Assertions.assertThat(root.get("outputHash")).isEqualTo(root2.get("outputHash"));
        String inputHash = root.get("inputHash").asText();

        // 3. Fetch trace (ETag, Cache-Control, raw body SHA-256 == traceHash, 304) + Replay
        String expectedTraceHash = root.get("traceHash").asText();
        MvcResult traceGet = mockMvc.perform(get("/v1/traces/" + inputHash))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Engine-Version", EngineVersion.ENGINE_NUMERIC_VERSION))
                .andExpect(header().string("Cache-Control", "public, max-age=31536000, immutable"))
                .andExpect(header().string("ETag", "\"" + expectedTraceHash + "\""))
                .andExpect(jsonPath("$.inputHash", is(inputHash)))
                .andReturn();
        String rawTraceBody = traceGet.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String recomputedBodyHash = com.yubi.bondengine.domain.trace.Sha256.hex(rawTraceBody);
        org.assertj.core.api.Assertions.assertThat(recomputedBodyHash).isEqualTo(expectedTraceHash);

        mockMvc.perform(get("/v1/traces/" + inputHash)
                        .header("If-None-Match", "\"" + expectedTraceHash + "\""))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", "\"" + expectedTraceHash + "\""))
                .andExpect(header().string("Cache-Control", "public, max-age=31536000, immutable"));

        MvcResult replayHashRes = mockMvc.perform(post("/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inputHash\":\"" + inputHash + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome", is("MATCH")))
                .andExpect(jsonPath("$.firstDiffPath").doesNotExist())
                .andReturn();
        org.assertj.core.api.Assertions.assertThat(om.readTree(replayHashRes.getResponse().getContentAsString())
                .has("firstDiffPath")).isFalse();

        mockMvc.perform(post("/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trace\":" + traceGet.getResponse().getContentAsString() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome", is("MATCH")));

        mockMvc.perform(post("/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SwaggerExamples.REPLAY_BY_TRACE_REQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome", is("MATCH")));

        // 4. Clean price -> Yield + G5 Amortizing Schedule & Dirty Price
        String cleanReq = SwaggerExamples.G1_CLEAN_PRICE_REQ;
        mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cleanReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.yield", is("0.065")))
                .andExpect(jsonPath("$.result.solver.verdict", is("AGREE")))
                .andExpect(jsonPath("$.diagnostics.illConditioned", is(false)))
                .andExpect(jsonPath("$.diagnostics.residualRaw").isString())
                .andExpect(jsonPath("$.diagnostics.yieldGapRaw").isString());

        mockMvc.perform(post("/v1/schedule")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SwaggerExamples.G5_SCHEDULE_REQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cashflows", hasSize(3)));

        MvcResult g5Res = mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SwaggerExamples.G5_AMORTIZING_PRICE_REQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.dirtyPrice", is("98.369646882")))
                .andReturn();
        org.assertj.core.api.Assertions.assertThat(om.readTree(g5Res.getResponse().getContentAsString())
                .get("result").get("dirtyPrice").isTextual()).isTrue();

        // 5. Batch (valid example + non-null omission on mixed batch)
        mockMvc.perform(post("/v1/price/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SwaggerExamples.G1_BATCH_REQ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count", is(2)))
                .andExpect(jsonPath("$.succeeded", is(2)))
                .andExpect(jsonPath("$.failed", is(0)))
                .andExpect(jsonPath("$.results[0].response", notNullValue()))
                .andExpect(jsonPath("$.results[0].error").doesNotExist())
                .andExpect(jsonPath("$.batchHash", notNullValue()));

        String badItem = "{\"termSheet\":{\"instrumentId\":\"BAD\",\"type\":\"FIXED\",\"currency\":\"USD\","
                + "\"faceValue\":\"100\",\"issueDate\":\"2020-01-15\",\"maturityDate\":\"2023-01-15\","
                + "\"couponFrequency\":\"ANNUAL\",\"couponRates\":[{\"effectiveFrom\":\"2020-01-15\",\"rate\":\"0.05\"}],"
                + "\"dayCount\":\"THIRTY_360_US\",\"amortization\":[{\"date\":\"2021-01-15\",\"principalFraction\":\"0.4\"}]},"
                + "\"settlementDate\":\"2020-01-15\",\"pricing\":{\"mode\":\"YIELD\",\"yield\":\"0.05\"}}";
        mockMvc.perform(post("/v1/price/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[" + priceReq + "," + badItem + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.succeeded", is(1)))
                .andExpect(jsonPath("$.failed", is(1)))
                .andExpect(jsonPath("$.results[0].error").doesNotExist())
                .andExpect(jsonPath("$.results[1].response").doesNotExist())
                .andExpect(jsonPath("$.results[1].error.code", is("VALIDATION_ERROR")));

        // 6. Elasticity
        String elasticityReq = """
                {
                  "observations": [
                    {"price": "98", "quantity": "1062482"},
                    {"price": "99", "quantity": "1030610"},
                    {"price": "100", "quantity": "1000000"},
                    {"price": "101", "quantity": "970590"},
                    {"price": "102", "quantity": "942322"}
                  ],
                  "projectionPrices": ["99.5", "100.5"]
                }
                """;
        mockMvc.perform(post("/v1/elasticity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(elasticityReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.n", is(5)))
                .andExpect(jsonPath("$.classification", is("ELASTIC")));

        // 7. Market-data snapshots + CURVE mode
        marketDataService.onEvents(List.of(
                MarketEvent.curvePoint("ev1", "API-FEED", 1, "t1", "INR-GSEC", "INR",
                        new BigDecimal("1"), new BigDecimal("0.05")),
                MarketEvent.curvePoint("ev2", "API-FEED", 2, "t2", "INR-GSEC", "INR",
                        new BigDecimal("10"), new BigDecimal("0.05")),
                MarketEvent.snapshotCommit("ev3", "API-FEED", 3, "t3", LocalDate.of(2026, 12, 4))
        ));

        mockMvc.perform(get("/v1/market-data/snapshots/latest").param("feedId", "API-FEED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feedId", is("API-FEED")));

        String curveReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2008-02-15",
                  "pricing": {"mode": "CURVE", "curveId": "INR-GSEC", "snapshotId": "latest", "feedId": "API-FEED", "spreadBps": "0"}
                }
                """.formatted(G1_TERMSHEET);
        mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(curveReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.dirtyPrice", notNullValue()));

        // 8. OpenAPI docs + Actuator health + decimal string schema & error responses
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.TermSheetDto.properties.faceValue.type", is("string")))
                .andExpect(jsonPath("$.components.schemas.ResultDto.properties.cleanPrice.type", is("string")))
                .andExpect(jsonPath("$.components.schemas.ResultDto.properties.dirtyPrice.type", is("string")))
                .andExpect(jsonPath("$.components.schemas.ResultDto.properties.compoundingFrequency.example", is(2)))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail").exists())
                .andExpect(jsonPath("$.paths['/v1/price'].post.responses['422']").exists())
                .andExpect(jsonPath("$.paths['/v1/traces/{inputHash}'].get.parameters[0].schema.pattern",
                        is("^[0-9a-f]{64}$")))
                .andExpect(jsonPath("$.paths['/v1/traces/{inputHash}'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/v1/traces/{inputHash}'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/v1/traces/{inputHash}'].get.responses['503']").exists())
                .andExpect(jsonPath("$.paths['/v1/price/batch'].post.requestBody.content['application/json'].examples").exists());
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));
    }
}
