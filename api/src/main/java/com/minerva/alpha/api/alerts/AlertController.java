package com.minerva.alpha.api.alerts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.alerts.AlertInboxService;
import com.minerva.alpha.alerts.AlertKind;
import com.minerva.alpha.alerts.AlertService;
import com.minerva.alpha.marketdata.query.StockQueryService;
import com.minerva.alpha.marketdata.query.SymbolSummary;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/v1/alerts")
@Tag(name = "Alerts")
@SecurityRequirement(name = "bearer")
class AlertController {

    private final AlertService alerts;
    private final AlertInboxService inbox;
    private final StockQueryService stocks;

    AlertController(AlertService alerts, AlertInboxService inbox, StockQueryService stocks) {
        this.alerts = alerts;
        this.inbox = inbox;
        this.stocks = stocks;
    }

    @GetMapping
    @Operation(summary = "The user's alerts, oldest first")
    List<AlertResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return withNames(alerts.list(userId(jwt)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an alert (403 for score alerts below Pro; 409 at the plan's active-alert limit)",
            description = "PRICE_ABOVE / PRICE_BELOW: threshold is a price. SCORE_ABOVE / SCORE_BELOW: threshold is a "
                    + "score from 0 to 100. These fire once and then switch off. PERCENT_UP / PERCENT_DOWN: threshold "
                    + "is a percent move from 0 to 100 against the previous close; fires at most once per trading day "
                    + "and stays on. SCORE_RISES_BY / SCORE_FALLS_BY: threshold is a score move from 5 to 100 points "
                    + "since the previous score; fires each time it happens. LABEL_CHANGE: no threshold; fires every "
                    + "time the setup label changes.")
    AlertResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateRequest request) {
        return withNames(List.of(alerts.create(userId(jwt), request.ticker(), request.kind(), request.threshold())))
                .getFirst();
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Switch an alert on or off, or change its threshold (switching on re-arms a fired alert)")
    AlertResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
            @RequestBody UpdateRequest request) {
        return withNames(List.of(alerts.update(userId(jwt), id, request.active(), request.threshold()))).getFirst();
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete an alert (its past events stay in the inbox)")
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        alerts.delete(userId(jwt), id);
    }

    @GetMapping("/events")
    @Operation(summary = "Alerts that fired, newest first, with the unread count",
            description = "Page with `before`: the triggeredAt of the last event of the previous page.")
    AlertInboxService.Page events(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant before,
            @RequestParam(defaultValue = "50") int limit) {
        return inbox.list(userId(jwt), before, limit);
    }

    @PostMapping("/events/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark one event read")
    void markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        inbox.markRead(userId(jwt), id);
    }

    @PostMapping("/events/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark every event read")
    void markAllRead(@AuthenticationPrincipal Jwt jwt) {
        inbox.markAllRead(userId(jwt));
    }

    private List<AlertResponse> withNames(List<AlertService.AlertView> views) {
        Map<String, SymbolSummary> names = stocks.summaries(
                views.stream().map(AlertService.AlertView::ticker).distinct().toList());
        return views.stream().map(v -> {
            SymbolSummary symbol = names.get(v.ticker());
            return new AlertResponse(v.id(), v.ticker(), symbol == null ? null : symbol.name(), v.kind(),
                    v.threshold(), v.active(), v.createdAt(), v.lastTriggeredAt());
        }).toList();
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    record CreateRequest(@NotBlank String ticker, @NotNull AlertKind kind, BigDecimal threshold) {
    }

    /** Both fields optional; omitted ones are left as they are. */
    record UpdateRequest(Boolean active, BigDecimal threshold) {
    }

    record AlertResponse(
            UUID id,
            String ticker,
            String name,
            AlertKind kind,
            BigDecimal threshold,
            boolean active,
            Instant createdAt,
            Instant lastTriggeredAt) {
    }
}
