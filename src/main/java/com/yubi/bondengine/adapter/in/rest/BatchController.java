package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.adapter.in.rest.dto.AuxiliaryDtos;
import com.yubi.bondengine.adapter.in.rest.dto.PricingDtos;
import com.yubi.bondengine.application.BatchPricingService;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for parallel batch pricing up to 10,000 items.
 */
@RestController
@RequestMapping(path = "/v1", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Batch", description = "Deterministic parallel batch pricing")
public class BatchController {

    private final BatchPricingService batchPricingService;

    public BatchController(BatchPricingService batchPricingService) {
        this.batchPricingService = batchPricingService;
    }

    @PostMapping(path = "/price/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Price up to 10,000 requests in parallel preserving input order")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Batch processed (item-level errors embedded per index)"),
            @ApiResponse(responseCode = "400", description = "Malformed or empty batch request",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "404", description = "Not found",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "413", description = "Payload exceeds 5 MB or 10,000-item limit",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "422", description = "Unprocessable batch configuration",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "429", description = "Batch semaphore capacity saturated",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class))),
            @ApiResponse(responseCode = "503", description = "Batch compute timeout",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AuxiliaryDtos.ProblemDetailDto.class)))
    })
    public PricingDtos.BatchResponseDto priceBatch(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            examples = {
                                    @ExampleObject(name = "G1 Yield & Clean Price Batch", value = SwaggerExamples.G1_BATCH_REQ)
                            }))
            @RequestBody PricingDtos.BatchRequestDto request,
            HttpServletRequest httpRequest) {
        if (request == null || request.items() == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "items array is required", "items");
        }
        List<RequestNormaliser.RawPricingInput> items = request.items().stream()
                .map(DtoMapper::toRawPricingInput)
                .toList();
        BatchPricingService.BatchOutcome outcome = batchPricingService.priceBatch(items);
        return DtoMapper.toBatchResponse(outcome, httpRequest.getRequestURI());
    }
}
