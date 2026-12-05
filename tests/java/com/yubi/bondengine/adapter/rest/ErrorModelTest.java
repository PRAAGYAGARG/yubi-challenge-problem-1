package com.yubi.bondengine.adapter.rest;

import com.yubi.bondengine.adapter.in.rest.GlobalExceptionHandler;
import com.yubi.bondengine.domain.model.EngineVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ErrorModelTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void returnsRfc9457ProblemDetailsForDomainAndHttpErrors() throws Exception {
        // 404 TRACE_NOT_FOUND (only well-formed 64-hex hashes, no errors[] array, no raw echo)
        mockMvc.perform(get("/v1/traces/0000000000000000000000000000000000000000000000000000000000000000"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Engine-Version", EngineVersion.ENGINE_NUMERIC_VERSION))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("TRACE_NOT_FOUND")))
                .andExpect(jsonPath("$.detail", is("Trace not found")))
                .andExpect(jsonPath("$.status", is(404)))
                .andExpect(jsonPath("$.errors").doesNotExist());

        // 400 VALIDATION_ERROR for invalid GET /v1/traces/{inputHash} formats
        String[] invalidHashes = {
                "abc",
                "a".repeat(63),
                "a".repeat(65),
                "A".repeat(64),
                "g" + "0".repeat(63)
        };
        for (String bad : invalidHashes) {
            mockMvc.perform(get("/v1/traces/" + bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")))
                    .andExpect(jsonPath("$.errors[0].field", is("inputHash")))
                    .andExpect(jsonPath("$.errors[0].message", is("must be 64 lowercase hex characters")));
        }

        // 404 SNAPSHOT_NOT_FOUND
        mockMvc.perform(get("/v1/market-data/snapshots/999999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("SNAPSHOT_NOT_FOUND")));

        // 422 SCHEDULE_IRREGULAR
        String irregular = """
                {
                  "termSheet": {
                    "instrumentId": "IRR-1",
                    "type": "FIXED",
                    "currency": "USD",
                    "issueDate": "2025-10-10",
                    "maturityDate": "2027-02-28",
                    "couponFrequency": "SEMI_ANNUAL",
                    "couponRates": [{"effectiveFrom": "2025-10-10", "rate": "0.05"}],
                    "dayCount": "THIRTY_360_US",
                    "stubRule": "NONE"
                  },
                  "settlementDate": "2025-11-01"
                }
                """;
        mockMvc.perform(post("/v1/schedule")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(irregular))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("SCHEDULE_IRREGULAR")))
                .andExpect(jsonPath("$.status", is(422)))
                .andExpect(jsonPath("$.errors[0].field", is("termSheet.stubRule")));

        // 415 unsupported media type & 405 method not allowed
        mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));

        mockMvc.perform(get("/v1/price"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));

        // 413 oversized payload guard (> 5 MB)
        byte[] oversized = new byte[GlobalExceptionHandler.MAX_BODY_BYTES + 10];
        java.util.Arrays.fill(oversized, (byte) ' ');
        oversized[0] = '{';
        oversized[oversized.length - 1] = '}';
        mockMvc.perform(post("/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));

        // 400 VALIDATION_ERROR on /v1/replay when both or neither of inputHash and trace are provided
        mockMvc.perform(post("/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));

        mockMvc.perform(post("/v1/replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inputHash\":\"abc\",\"trace\":{\"inputHash\":\"abc\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));
    }
}
