package com.minerva.alpha.api.signals;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.common.error.NotFoundException;
import com.minerva.alpha.signals.backtest.BacktestRequest;
import com.minerva.alpha.signals.backtest.BacktestService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/v1/admin/backtests")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin")
@SecurityRequirement(name = "bearer")
class BacktestController {

    private final BacktestService backtests;

    BacktestController(BacktestService backtests) {
        this.backtests = backtests;
    }

    @PostMapping
    @Operation(summary = "Start a backtest of the scoring model (admin). Poll the returned run for the report")
    ResponseEntity<Map<String, Object>> start(@Valid @RequestBody StartRequest request) {
        long id = backtests.start(new BacktestRequest(request.from(), request.to(), request.holdDays(),
                request.costBps() == null ? 10 : request.costBps(),
                request.slippageBps() == null ? 5 : request.slippageBps()));
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/admin/backtests/" + id))
                .body(Map.of("id", id, "status", "RUNNING"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "A backtest run's status and report (admin)")
    BacktestService.Run get(@PathVariable long id) {
        return backtests.find(id).orElseThrow(() -> new NotFoundException("No backtest " + id));
    }

    /** Costs are per side, in basis points; defaults 10 (cost) and 5 (slippage). */
    record StartRequest(@NotNull LocalDate from, @NotNull LocalDate to, List<Integer> holdDays, Double costBps,
            Double slippageBps) {
    }
}
