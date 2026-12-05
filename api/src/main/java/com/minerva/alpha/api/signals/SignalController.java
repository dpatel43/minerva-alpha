package com.minerva.alpha.api.signals;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.api.security.RequiresPlan;
import com.minerva.alpha.auth.token.AccessTokenService;
import com.minerva.alpha.common.error.InvalidRequestException;
import com.minerva.alpha.common.error.NotFoundException;
import com.minerva.alpha.common.market.Tickers;
import com.minerva.alpha.common.plan.PlanTier;
import com.minerva.alpha.signals.scoring.Factor;
import com.minerva.alpha.signals.scoring.Part;
import com.minerva.alpha.signals.scoring.PartScore;
import com.minerva.alpha.signals.scoring.SignalScore;
import com.minerva.alpha.signals.service.SignalService;
import com.minerva.alpha.signals.store.StoredScore;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@Tag(name = "Signals")
@SecurityRequirement(name = "bearer")
class SignalController {

    private final SignalService signals;

    SignalController(SignalService signals) {
        this.signals = signals;
    }

    @GetMapping("/api/v1/stocks/{ticker}/signal")
    @Operation(summary = "Latest opportunity score. Free: total and parts; Pro: + technical and momentum factors; "
            + "Premium: + fundamental and news factors")
    SignalResponse signal(@AuthenticationPrincipal Jwt jwt, @PathVariable String ticker) {
        String symbol = Tickers.normalize(ticker);
        StoredScore score = signals.latest(symbol)
                .orElseThrow(() -> new NotFoundException("No score yet for " + symbol));
        return SignalResponse.of(score, plan(jwt));
    }

    @GetMapping("/api/v1/stocks/{ticker}/signal/history")
    @RequiresPlan(PlanTier.PRO)
    @Operation(summary = "Daily score history (Pro and Premium)")
    List<HistoryPoint> history(@PathVariable String ticker, @RequestParam(defaultValue = "90") int days) {
        if (days < 1 || days > 365) {
            throw new InvalidRequestException("days must be between 1 and 365");
        }
        return signals.history(Tickers.normalize(ticker), days).stream().map(HistoryPoint::of).toList();
    }

    @GetMapping("/api/v1/signals/top")
    @RequiresPlan(PlanTier.PREMIUM)
    @Operation(summary = "Scanner: highest-scoring tracked stocks (Premium)")
    List<TopEntry> top(@RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > 50) {
            throw new InvalidRequestException("limit must be between 1 and 50");
        }
        return signals.top(limit).stream()
                .map(s -> new TopEntry(s.ticker(), s.asOfDate(), s.total(), s.label(), partScores(s.parts())))
                .toList();
    }

    private static PlanTier plan(Jwt jwt) {
        try {
            return PlanTier.valueOf(jwt.getClaimAsString(AccessTokenService.CLAIM_PLAN));
        } catch (IllegalArgumentException | NullPointerException e) {
            return PlanTier.FREE;
        }
    }

    static Map<Part, Double> partScores(Map<Part, PartScore> parts) {
        Map<Part, Double> result = new java.util.EnumMap<>(Part.class);
        parts.forEach((part, score) -> result.put(part, score.score()));
        return result;
    }

    /**
     * {@code factors} holds what the user's plan includes; {@code upgradeTo} names the plan that shows more (null on
     * Premium).
     */
    record SignalResponse(
            String ticker,
            LocalDate asOfDate,
            String modelVersion,
            double total,
            String label,
            Map<Part, PartScore> parts,
            List<Factor> factors,
            Double volatilityPercent,
            PlanTier upgradeTo,
            String disclaimer) {

        static SignalResponse of(StoredScore s, PlanTier plan) {
            List<Factor> factors = switch (plan) {
                case FREE -> null;
                case PRO -> s.factors().stream()
                        .filter(f -> f.part() == Part.TECHNICAL || f.part() == Part.MOMENTUM)
                        .toList();
                case PREMIUM -> s.factors();
            };
            PlanTier upgrade = switch (plan) {
                case FREE -> PlanTier.PRO;
                case PRO -> PlanTier.PREMIUM;
                case PREMIUM -> null;
            };
            return new SignalResponse(s.ticker(), s.asOfDate(), s.modelVersion(), s.total(), s.label(), s.parts(),
                    factors, plan == PlanTier.FREE ? null : s.volatilityPercent(), upgrade, SignalScore.DISCLAIMER);
        }
    }

    record HistoryPoint(LocalDate asOfDate, double total, String label, Map<Part, Double> parts) {

        static HistoryPoint of(StoredScore s) {
            return new HistoryPoint(s.asOfDate(), s.total(), s.label(), partScores(s.parts()));
        }
    }

    record TopEntry(String ticker, LocalDate asOfDate, double total, String label, Map<Part, Double> parts) {
    }
}
