package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.adapter.in.rest.dto.AuxiliaryDtos;
import com.yubi.bondengine.adapter.in.rest.dto.PricingDtos;
import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.Schedule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for schedule generation and single-instrument pricing.
 */
@RestController
@RequestMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Pricing", description = "Bond cash-flow schedules and single-instrument valuation")
public class PricingController {

    private final PricingService pricingService;

    public PricingController(PricingService pricingService) {
        this.pricingService = pricingService;
    }

    @PostMapping(path = "/schedule", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Generate deterministic cash-flow schedule")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Schedule generated"),
            @ApiResponse(responseCode = "400", description = "Malformed or invalid request",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "413", description = "Payload exceeds 5 MB limit",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "422", description = "Schedule or domain validation error",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "429", description = "Rate or concurrency limit exceeded",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "503", description = "Service temporarily unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class)))
    })
    public PricingDtos.ScheduleResponseDto schedule(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            examples = {
                                    @ExampleObject(name = "G5 Amortizing (Annual)", value = SwaggerExamples.G5_SCHEDULE_REQ),
                                    @ExampleObject(name = "G1 Fixed (Semi-Annual)", value = SwaggerExamples.G1_SCHEDULE_REQ)
                            }))
            @RequestBody PricingDtos.ScheduleRequestDto request) {
        if (request == null || request.termSheet() == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "termSheet is required", "termSheet");
        }
        Schedule schedule = pricingService.generateSchedule(DtoMapper.toRawTermSheet(request.termSheet()));
        return DtoMapper.toScheduleResponse(schedule, request.settlementDate());
    }

    @PostMapping(path = "/price", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Price one instrument (YIELD, CLEAN_PRICE, DIRTY_PRICE, or CURVE)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Valuation completed"),
            @ApiResponse(responseCode = "400", description = "Malformed or invalid request",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "404", description = "Referenced market-data snapshot not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "413", description = "Payload exceeds 5 MB limit",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "422", description = "Domain pricing or solver error",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "429", description = "Rate or concurrency limit exceeded",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "503", description = "Service or upstream timeout",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class)))
    })
    public PricingDtos.PriceResponseDto price(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            examples = {
                                    @ExampleObject(name = "G1 Yield to Price", value = SwaggerExamples.G1_YIELD_PRICE_REQ),
                                    @ExampleObject(name = "G1 Clean Price to Yield", value = SwaggerExamples.G1_CLEAN_PRICE_REQ),
                                    @ExampleObject(name = "G5 Amortizing Yield to Price", value = SwaggerExamples.G5_AMORTIZING_PRICE_REQ)
                            }))
            @RequestBody PricingDtos.PriceRequestDto request) {
        PricingService.PricedResult result = pricingService.price(DtoMapper.toRawPricingInput(request));
        return DtoMapper.toPriceResponse(result);
    }
}
