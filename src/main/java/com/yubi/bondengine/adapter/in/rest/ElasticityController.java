package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.adapter.in.rest.dto.AuxiliaryDtos;
import com.yubi.bondengine.application.ElasticityService;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.domain.elasticity.ElasticityResult;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for price elasticity of demand and bond yield-elasticity link (Section 6.9, 9.4).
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
    public AuxiliaryDtos.ElasticityResponseDto estimate(@RequestBody AuxiliaryDtos.ElasticityRequestDto request) {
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
