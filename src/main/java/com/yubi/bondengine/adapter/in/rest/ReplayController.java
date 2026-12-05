package com.yubi.bondengine.adapter.in.rest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubi.bondengine.adapter.in.rest.dto.AuxiliaryDtos;
import com.yubi.bondengine.application.ReplayService;
import com.yubi.bondengine.application.port.out.TraceRepository;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.trace.ReplayVerifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for fetching stored traces and running deterministic replay verification.
 */
@RestController
@RequestMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Trace & Replay", description = "Content-addressed trace lookup and deterministic replay")
public class ReplayController {

    private final ReplayService replayService;
    private final ObjectMapper objectMapper;

    public ReplayController(ReplayService replayService, ObjectMapper objectMapper) {
        this.replayService = replayService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/traces/{inputHash}")
    @Operation(summary = "Fetch a stored pricing trace by inputHash")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Stored canonical trace JSON"),
            @ApiResponse(responseCode = "400", description = "Invalid inputHash format",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "404", description = "Trace not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "429", description = "Rate or concurrency limit exceeded",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "503", description = "Storage unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class)))
    })
    public ResponseEntity<String> getTrace(@PathVariable("inputHash") String inputHash) {
        TraceRepository.StoredTrace trace = replayService.fetchTrace(inputHash);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(trace.traceCanonical());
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
