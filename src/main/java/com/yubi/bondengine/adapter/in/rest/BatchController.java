package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.adapter.in.rest.dto.PricingDtos;
import com.yubi.bondengine.application.BatchPricingService;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for parallel batch pricing up to 10,000 items (Section 9.3, 11.3).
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
    public PricingDtos.BatchResponseDto priceBatch(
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
