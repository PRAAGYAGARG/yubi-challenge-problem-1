package com.yubi.bondengine.adapter.in.rest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.adapter.in.rest.dto.AuxiliaryDtos;
import com.yubi.bondengine.application.ReplayService;
import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import com.yubi.bondengine.domain.trace.Sha256;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for fetching stored traces and running deterministic replay verification.
 */
@RestController
@RequestMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Trace & Replay", description = "Content-addressed trace lookup and deterministic replay")
public class ReplayController {

    private static final String TRACE_CACHE_CONTROL = "public, max-age=31536000, immutable";

    private final ReplayService replayService;
    private final ObjectMapper objectMapper;

    public ReplayController(ReplayService replayService, ObjectMapper objectMapper) {
        this.replayService = replayService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/traces/{inputHash}")
    @Operation(
            summary = "Fetch a stored pricing trace by inputHash",
            description = "Returns the immutable canonical trace JSON. The ETag header equals the quoted SHA-256 "
                    + "(traceHash returned by POST /v1/price) of the exact UTF-8 response body bytes.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Stored canonical trace JSON (ETag equals quoted SHA-256 of response bytes)"),
            @ApiResponse(responseCode = "304", description = "Not Modified (If-None-Match matches trace ETag)"),
            @ApiResponse(responseCode = "400", description = "Invalid inputHash format (must match ^[0-9a-f]{64}$)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class),
                            examples = @ExampleObject(name = "Invalid Hash", value = """
                                    {"type":"https://bond-engine/errors/validation-error","title":"Validation error","status":400,"code":"VALIDATION_ERROR","detail":"must be 64 lowercase hex characters","instance":"/v1/traces/abc","errors":[{"field":"inputHash","message":"must be 64 lowercase hex characters"}]}"""))),
            @ApiResponse(responseCode = "404", description = "Trace not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class),
                            examples = @ExampleObject(name = "Trace Not Found", value = """
                                    {"type":"https://bond-engine/errors/trace-not-found","title":"Trace not found","status":404,"code":"TRACE_NOT_FOUND","detail":"Trace not found","instance":"/v1/traces/0000000000000000000000000000000000000000000000000000000000000000"}"""))),
            @ApiResponse(responseCode = "503", description = "Storage unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class),
                            examples = @ExampleObject(name = "Storage Unavailable", value = """
                                    {"type":"https://bond-engine/errors/dependency-unavailable","title":"Dependency unavailable","status":503,"code":"DEPENDENCY_UNAVAILABLE","detail":"Trace repository is unavailable","instance":"/v1/traces/624d9a1749758fb5dd72dcb91cf1818edaac79dddf5739c26c700f5fe3178145"}""")))
    })
    public ResponseEntity<String> getTrace(
            @Parameter(
                    description = "64-character lowercase hex inputHash returned by POST /v1/price",
                    example = "624d9a1749758fb5dd72dcb91cf1818edaac79dddf5739c26c700f5fe3178145",
                    schema = @Schema(pattern = "^[0-9a-f]{64}$"))
            @PathVariable("inputHash") String inputHash,
            @Parameter(description = "Optional quoted ETag from a prior GET /v1/traces/{inputHash} response")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        TraceRepository.StoredTrace trace = replayService.fetchTrace(inputHash);
        String canonical = trace.traceCanonical();
        String traceHash = Sha256.hex(canonical);
        if (matchesIfNoneMatch(ifNoneMatch, traceHash)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(traceHash)
                    .header(HttpHeaders.CACHE_CONTROL, TRACE_CACHE_CONTROL)
                    .build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .eTag(traceHash)
                .header(HttpHeaders.CACHE_CONTROL, TRACE_CACHE_CONTROL)
                .body(canonical);
    }

    private static boolean matchesIfNoneMatch(String header, String traceHash) {
        if (header == null || header.isBlank()) {
            return false;
        }
        for (String raw : header.split(",")) {
            String candidate = raw.trim();
            if ("*".equals(candidate)) {
                return true;
            }
            if (candidate.startsWith("W/")) {
                candidate = candidate.substring(2).trim();
            }
            if (candidate.length() >= 2 && candidate.startsWith("\"") && candidate.endsWith("\"")) {
                candidate = candidate.substring(1, candidate.length() - 1);
            }
            if (traceHash.equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    @PostMapping(path = "/replay", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Replay by stored inputHash or by supplied trace JSON (mutually exclusive)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Replay verification result"),
            @ApiResponse(responseCode = "400", description = "Both or neither of inputHash and trace supplied, or malformed JSON",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "404", description = "Trace not found for inputHash",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "413", description = "Payload exceeds 5 MB limit",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "422", description = "Domain validation error during recomputation",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "429", description = "Rate or concurrency limit exceeded",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "503", description = "Service unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class)))
    })
    public AuxiliaryDtos.ReplayResponseDto replay(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            examples = {
                                    @ExampleObject(name = "Replay by inputHash", value = SwaggerExamples.REPLAY_BY_HASH_REQ),
                                    @ExampleObject(name = "Replay by Trace JSON", value = SwaggerExamples.REPLAY_BY_TRACE_REQ)
                            }))
            @RequestBody AuxiliaryDtos.ReplayRequestDto request) {
        if (request == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Replay request is required");
        }
        boolean hasHash = request.inputHash() != null && !request.inputHash().isBlank();
        boolean hasTrace = request.trace() != null && !request.trace().isNull();
        if (hasHash == hasTrace) {
            throw new DomainException(
                    ErrorCode.VALIDATION_ERROR,
                    "Exactly one of inputHash or trace must be supplied",
                    hasHash ? "trace" : "inputHash");
        }
        if (hasHash) {
            ReplayVerifier.ReplayResult res = replayService.replayByHash(request.inputHash());
            return DtoMapper.toReplayResponse(res);
        }
        try {
            String json = objectMapper.writeValueAsString(request.trace());
            ReplayVerifier.ReplayResult res = replayService.replayTraceJson(json);
            return DtoMapper.toReplayResponse(res);
        } catch (JsonProcessingException ex) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Invalid trace JSON", "trace");
        }
    }
}
