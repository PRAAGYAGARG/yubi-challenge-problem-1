package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.adapter.in.rest.dto.PricingDtos;
import com.yubi.bondengine.application.PricingService;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.model.Schedule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for schedule generation and single-instrument pricing (Section 9).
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
    public PricingDtos.ScheduleResponseDto schedule(@RequestBody PricingDtos.ScheduleRequestDto request) {
        if (request == null || request.termSheet() == null) {
            throw new DomainException(ErrorCode.VALIDATION_ERROR, "termSheet is required", "termSheet");
        }
        Schedule schedule = pricingService.generateSchedule(DtoMapper.toRawTermSheet(request.termSheet()));
        return DtoMapper.toScheduleResponse(schedule, request.settlementDate());
    }

    @PostMapping(path = "/price", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Price one instrument (YIELD, CLEAN_PRICE, DIRTY_PRICE, or CURVE)")
    public PricingDtos.PriceResponseDto price(@RequestBody PricingDtos.PriceRequestDto request) {
        PricingService.PricedResult result = pricingService.price(DtoMapper.toRawPricingInput(request));
        return DtoMapper.toPriceResponse(result);
    }
}
