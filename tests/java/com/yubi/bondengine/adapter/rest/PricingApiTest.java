package com.yubi.bondengine.adapter.rest;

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

        // 2. Price (YIELD) with trace
        String priceReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2008-02-15",
                  "compoundingFrequency": 2,
                  "pricing": {"mode": "YIELD", "yield": 0.065},
                  "options": {"tier": "EXACT", "oracle": "ALWAYS", "includeTrace": true}
                }
                """.formatted(G1_TERMSHEET);

        MvcResult priceRes = mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(priceReq))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Engine-Version", EngineVersion.ENGINE_NUMERIC_VERSION))
                .andExpect(jsonPath("$.engineVersion", is(EngineVersion.ENGINE_NUMERIC_VERSION)))
                .andExpect(jsonPath("$.result.cleanPrice", is("94.6343616213")))
                .andExpect(jsonPath("$.result.dirtyPrice", is("96.0718616213")))
                .andExpect(jsonPath("$.result.accruedInterest", is("1.4375")))
                .andExpect(jsonPath("$.trace", notNullValue()))
                .andReturn();

        com.fasterxml.jackson.databind.JsonNode root =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(priceRes.getResponse().getContentAsString());
        String inputHash = root.get("inputHash").asText();

        // 3. Fetch trace + Replay by inputHash + Replay by trace body
        MvcResult traceGet = mockMvc.perform(get("/v1/traces/" + inputHash))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inputHash", is(inputHash)))
                .andReturn();

        mockMvc.perform(post("/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inputHash\":\"" + inputHash + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome", is("MATCH")));

        mockMvc.perform(post("/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trace\":" + traceGet.getResponse().getContentAsString() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome", is("MATCH")));

        // 4. Clean price -> Yield
        String cleanReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2008-02-15",
                  "pricing": {"mode": "CLEAN_PRICE", "cleanPrice": "94.6343616213"}
                }
                """.formatted(G1_TERMSHEET);
        mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cleanReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.yield", is("0.065")))
                .andExpect(jsonPath("$.result.solver.verdict", is("AGREE")));

        // 5. Batch
        mockMvc.perform(post("/v1/price/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[" + priceReq + "," + cleanReq + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count", is(2)))
                .andExpect(jsonPath("$.succeeded", is(2)))
                .andExpect(jsonPath("$.failed", is(0)))
                .andExpect(jsonPath("$.batchHash", notNullValue()));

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

        // 8. OpenAPI docs + Actuator health
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));
    }
}
