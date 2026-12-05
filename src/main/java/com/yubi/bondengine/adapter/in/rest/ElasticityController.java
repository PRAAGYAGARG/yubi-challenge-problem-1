package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.adapter.in.rest.dto.AuxiliaryDtos;
import com.yubi.bondengine.application.ElasticityService;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.domain.elasticity.ElasticityResult;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for price elasticity of demand and bond yield-elasticity link.
 */
@RestController
@RequestMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Elasticity", description = "Log-log demand elasticity estimation")
public class ElasticityController {

    private final ElasticityService elasticityService;

    public ElasticityController(ElasticityService elasticityService) {
        this.elasticityService = elasticityService;
    }

    @PostMapping(path = "/elasticity", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Estimate constant price elasticity of demand")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Elasticity regression completed"),
            @ApiResponse(responseCode = "400", description = "Malformed or invalid request",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "404", description = "Referenced market-data snapshot not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "413", description = "Payload exceeds 5 MB limit",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "422", description = "Insufficient or invalid demand observations",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "429", description = "Rate or concurrency limit exceeded",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "503", description = "Service unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class)))
    })
    public AuxiliaryDtos.ElasticityResponseDto estimate(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            examples = {
                                    @ExampleObject(name = "E1 Demand + G1 Yield Elasticity", value = SwaggerExamples.ELASTICITY_REQ)
                            }))
            @RequestBody AuxiliaryDtos.ElasticityRequestDto request) {
        if (request == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "Elasticity request is required");
        }
        RequestNormaliser.RawTermSheet rawBond = request.bond() == null
                ? null
                : DtoMapper.toRawTermSheet(request.bond().termSheet());
        LocalDate settle = request.bond() == null ? null : request.bond().settlementDate();
        boolean synthetic = request.synthetic() != null && request.synthetic();
        ElasticityResult result = elasticityService.estimate(
                DtoMapper.toDemandObservations(request.observations()),
                request.snapshotId(),
                request.feedId(),
                request.instrumentId(),
                request.projectionPrices(),
                rawBond,
                settle,
                request.referencePrice(),
                synthetic);
        return DtoMapper.toElasticityResponse(result);
    }
}
