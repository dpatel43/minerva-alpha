package com.minerva.alpha.api.market;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.common.error.InvalidRequestException;
import com.minerva.alpha.marketdata.query.StockQueryService;
import com.minerva.alpha.marketdata.query.SymbolSummary;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/symbols")
@Tag(name = "Market data")
@SecurityRequirement(name = "bearer")
class SymbolController {

    private static final int MAX_RESULTS = 20;

    private final StockQueryService stocks;

    SymbolController(StockQueryService stocks) {
        this.stocks = stocks;
    }

    @GetMapping
    @Operation(summary = "Search US symbols by ticker or company name prefix")
    List<SymbolSummary> search(@RequestParam String query) {
        String prefix = query.strip();
        if (prefix.isEmpty() || prefix.length() > 64) {
            throw new InvalidRequestException("query must be 1 to 64 characters");
        }
        return stocks.search(prefix, MAX_RESULTS);
    }
}
