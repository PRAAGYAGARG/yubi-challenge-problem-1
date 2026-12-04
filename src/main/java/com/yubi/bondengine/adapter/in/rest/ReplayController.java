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
 * REST endpoints for fetching stored traces and running deterministic replay verification (Section 7.6, 9).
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
    public ResponseEntity<String> getTrace(@PathVariable("inputHash") String inputHash) {
        TraceRepository.StoredTrace trace = replayService.fetchTrace(inputHash);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(trace.traceCanonical());
    }

    @PostMapping(path = "/replay", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Replay by stored inputHash or by supplied trace JSON")
    public AuxiliaryDtos.ReplayResponseDto replay(@RequestBody AuxiliaryDtos.ReplayRequestDto request) {
        if (request == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Replay request is required");
        }
        if (request.inputHash() != null && !request.inputHash().isBlank()) {
            ReplayVerifier.ReplayResult res = replayService.replayByHash(request.inputHash());
            return DtoMapper.toReplayResponse(res);
        }
        if (request.trace() != null) {
            try {
                String json = objectMapper.writeValueAsString(request.trace());
                ReplayVerifier.ReplayResult res = replayService.replayTraceJson(json);
                return DtoMapper.toReplayResponse(res);
            } catch (JsonProcessingException ex) {
                throw new DomainException(ErrorCode.VALIDATION_ERROR, "Invalid trace JSON", "trace");
            }
        }
        throw new DomainException(
                ErrorCode.VALIDATION_ERROR,
                "Either inputHash or trace must be supplied",
                "inputHash");
    }
}
