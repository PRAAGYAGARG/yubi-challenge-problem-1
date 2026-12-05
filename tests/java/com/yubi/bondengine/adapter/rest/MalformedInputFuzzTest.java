package com.yubi.bondengine.adapter.rest;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Adversarial and malformed-input fuzz suite.
 * No invalid input may ever yield HTTP 500.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MalformedInputFuzzTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void hostileAndMalformedJsonPayloadsNeverReturn500() throws Exception {
        String longDigits = "9".repeat(150);
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            deep.append("{\"a\":");
        }
        deep.append("1");
        for (int i = 0; i < 80; i++) {
            deep.append("}");
        }

        List<byte[]> hostile = List.of(
                "{}".getBytes(StandardCharsets.UTF_8),
                "null".getBytes(StandardCharsets.UTF_8),
                "[]".getBytes(StandardCharsets.UTF_8),
                "{\"unknownField\":123}".getBytes(StandardCharsets.UTF_8),
                "{\"settlementDate\":\"2020-01-01\",\"settlementDate\":\"2020-01-02\"}".getBytes(StandardCharsets.UTF_8),
                ("{\"termSheet\":{\"faceValue\":" + longDigits + "}}").getBytes(StandardCharsets.UTF_8),
                "{\"pricing\":{\"mode\":\"YIELD\",\"yield\":NaN}}".getBytes(StandardCharsets.UTF_8),
                "{\"pricing\":{\"mode\":\"YIELD\",\"yield\":Infinity}}".getBytes(StandardCharsets.UTF_8),
                "{\"pricing\":{\"mode\":\"YIELD\",\"yield\":1e3}}".getBytes(StandardCharsets.UTF_8),
                "{\"termSheet\":{\"type\":123,\"couponRates\":[],\"amortization\":[]}}".getBytes(StandardCharsets.UTF_8),
                deep.toString().getBytes(StandardCharsets.UTF_8),
                new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, '{', '}'},
                new byte[]{(byte) 0xFF, (byte) 0xFE, 0x00, '{', (byte) 0x80, '}'}
        );

        String[] endpoints = {"/v1/price", "/v1/schedule", "/v1/price/batch", "/v1/replay", "/v1/elasticity"};
        for (String endpoint : endpoints) {
            for (byte[] payload : hostile) {
                MvcResult res = mockMvc.perform(post(endpoint)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn();
                int status = res.getResponse().getStatus();
                assertThat(status)
                        .as("Endpoint %s returned %d for payload", endpoint, status)
                        .isBetween(400, 422);
            }
        }
    }

    @Test
    void seededRandomMutationsNeverReturn500() throws Exception {
        SplittableRandom rng = new SplittableRandom(20261204L);
        String template = "{\"termSheet\":{\"instrumentId\":\"X\",\"type\":\"FIXED\",\"currency\":\"USD\","
                + "\"issueDate\":\"2020-01-15\",\"maturityDate\":\"2025-01-15\",\"couponFrequency\":\"ANNUAL\","
                + "\"couponRates\":[{\"effectiveFrom\":\"2020-01-15\",\"rate\":\"0.05\"}],\"dayCount\":\"ACT_365F\"},"
                + "\"settlementDate\":\"2020-01-15\",\"pricing\":{\"mode\":\"YIELD\",\"yield\":\"0.05\"}}";
        byte[] base = template.getBytes(StandardCharsets.UTF_8);

        for (int i = 0; i < 60; i++) {
            byte[] mutated = base.clone();
            int mutations = 1 + rng.nextInt(5);
            for (int m = 0; m < mutations; m++) {
                int pos = rng.nextInt(mutated.length);
                mutated[pos] = (byte) rng.nextInt(256);
            }
            MvcResult res = mockMvc.perform(post("/v1/price")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mutated))
                    .andReturn();
            assertThat(res.getResponse().getStatus()).isLessThan(500);
        }
    }

    @Test
    void malformedTracePathInputsReturnProblemJsonNeverHtmlOr500() throws Exception {
        java.util.List<String> paths = java.util.List.of(
                "/v1/traces/a/b",
                "/v1/traces/a%2Fb",
                "/v1/traces/abc%20def",
                "/v1/traces/" + "0".repeat(1200)
        );
        for (String path : paths) {
            MvcResult res = mockMvc.perform(get(java.net.URI.create(path))).andReturn();
            int status = res.getResponse().getStatus();
            assertThat(status).as("Path %s returned %d", path, status).isBetween(400, 422);
            assertThat(res.getResponse().getContentType()).contains("application/problem+json");
        }
    }
}
