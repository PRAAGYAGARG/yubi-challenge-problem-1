package com.yubi.bondengine.adapter.in.rest;

import com.yubi.bondengine.adapter.in.rest.dto.AuxiliaryDtos;
import com.yubi.bondengine.application.RequestNormaliser;
import com.yubi.bondengine.application.port.out.MarketDataRepository;
import com.yubi.bondengine.domain.error.DomainException;
import com.yubi.bondengine.domain.error.ErrorCode;
import com.yubi.bondengine.domain.marketdata.MarketDataSnapshot;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for inspecting immutable market-data snapshots (Section 9).
 */
@RestController
@RequestMapping(path = "/v1/market-data", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Market Data", description = "Versioned immutable market-data snapshots")
public class MarketDataController {

    private final MarketDataRepository marketDataRepository;

    public MarketDataController(MarketDataRepository marketDataRepository) {
        this.marketDataRepository = marketDataRepository;
    }

    @GetMapping("/snapshots/latest")
    @Operation(summary = "Fetch latest market-data snapshot for a feed")
    public AuxiliaryDtos.MarketDataSnapshotDto latest(
            @RequestParam(name = "feedId", defaultValue = RequestNormaliser.DEFAULT_FEED_ID) String feedId) {
        MarketDataSnapshot snap = marketDataRepository.findLatest(feedId)
                .orElseThrow(() -> new DomainException(
                        ErrorCode.SNAPSHOT_NOT_FOUND,
                        "No snapshot found for feed " + feedId,
                        "feedId"));
        return DtoMapper.toSnapshotDto(snap);
    }

    @GetMapping("/snapshots/{id}")
    @Operation(summary = "Fetch market-data snapshot by numeric id")
    public AuxiliaryDtos.MarketDataSnapshotDto byId(@PathVariable("id") long id) {
        MarketDataSnapshot snap = marketDataRepository.findById(id)
                .orElseThrow(() -> new DomainException(
                        ErrorCode.SNAPSHOT_NOT_FOUND,
                        "Snapshot not found: " + id,
                        "id"));
        return DtoMapper.toSnapshotDto(snap);
    }
}
