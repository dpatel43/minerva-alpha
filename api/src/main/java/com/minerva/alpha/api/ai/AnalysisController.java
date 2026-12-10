package com.minerva.alpha.api.ai;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.ai.StockAnalysis;
import com.minerva.alpha.ai.StockAnalysisService;
import com.minerva.alpha.common.market.Tickers;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "AI analysis")
@SecurityRequirement(name = "bearer")
class AnalysisController {

    private final StockAnalysisService analyses;

    AnalysisController(StockAnalysisService analyses) {
        this.analyses = analyses;
    }

    @GetMapping("/api/v1/stocks/{ticker}/analysis")
    @Operation(summary = "AI explanation of the latest score. Free: 3 different stocks a day (opening one again is "
            + "free); Pro and Premium: unlimited. 409 when the day's allowance is used up, 503 while AI analysis is "
            + "unavailable")
    StockAnalysis analysis(@AuthenticationPrincipal Jwt jwt, @PathVariable String ticker) {
        return analyses.analysisFor(UUID.fromString(jwt.getSubject()), Tickers.normalize(ticker));
    }
}
