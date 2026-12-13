package com.minerva.alpha.alerts;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.common.error.InvalidRequestException;
import com.minerva.alpha.common.error.NotFoundException;
import com.minerva.alpha.common.error.PlanLimitExceededException;
import com.minerva.alpha.common.error.PlanUpgradeRequiredException;
import com.minerva.alpha.common.event.UserDeletedEvent;
import com.minerva.alpha.common.market.SymbolCatalog;
import com.minerva.alpha.common.market.Tickers;
import com.minerva.alpha.common.plan.EntitlementLookup;
import com.minerva.alpha.common.plan.UserPlanLookup;

/** A user's alert rules. Creating an alert also starts tracking its symbol, so its prices get loaded. */
@Service
public class AlertService {

    private static final BigDecimal MAX_PRICE = new BigDecimal("1000000");
    private static final BigDecimal MAX_SCORE = new BigDecimal("100");
    private static final BigDecimal MAX_PERCENT = new BigDecimal("100");
    private static final BigDecimal MIN_SCORE_MOVE = BigDecimal.valueOf(AlertKind.MIN_SCORE_MOVE);

    private final AlertRepository alerts;
    private final SymbolCatalog symbols;
    private final EntitlementLookup entitlements;
    private final UserPlanLookup plans;
    private final Clock clock;

    AlertService(AlertRepository alerts, SymbolCatalog symbols, EntitlementLookup entitlements, UserPlanLookup plans,
            Clock clock) {
        this.alerts = alerts;
        this.symbols = symbols;
        this.entitlements = entitlements;
        this.plans = plans;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AlertView> list(UUID userId) {
        return alerts.findByUserIdOrderByCreatedAtAsc(userId).stream().map(AlertView::of).toList();
    }

    @Transactional
    public AlertView create(UUID userId, String rawTicker, AlertKind kind, BigDecimal threshold) {
        String ticker = Tickers.normalize(rawTicker);
        if (kind == null) {
            throw new InvalidRequestException("kind is required");
        }
        BigDecimal checked = checkThreshold(kind, threshold);
        requirePlan(userId, kind);
        if (!symbols.exists(ticker)) {
            throw new NotFoundException("Unknown symbol: " + ticker);
        }
        requireRoomForActive(userId);
        Alert alert = alerts.save(new Alert(userId, ticker, kind, checked, clock.instant()));
        symbols.track(ticker);
        return AlertView.of(alert);
    }

    /**
     * Switches an alert on or off and/or changes its threshold. Switching on (or changing the threshold of an active
     * alert) re-arms it: only prices and scores from then on count.
     */
    @Transactional
    public AlertView update(UUID userId, UUID alertId, Boolean active, BigDecimal threshold) {
        Alert alert = alerts.findByIdAndUserId(alertId, userId)
                .orElseThrow(() -> new NotFoundException("No such alert"));
        Instant now = clock.instant();
        if (threshold != null) {
            if (!alert.getKind().needsThreshold()) {
                throw new InvalidRequestException(alert.getKind() + " alerts have no threshold");
            }
            alert.changeThreshold(checkThreshold(alert.getKind(), threshold));
            if (alert.isActive()) {
                alert.arm(now);
            }
        }
        if (Boolean.TRUE.equals(active) && !alert.isActive()) {
            requirePlan(userId, alert.getKind());
            requireRoomForActive(userId);
            alert.arm(now);
        } else if (Boolean.FALSE.equals(active)) {
            alert.disarm();
        }
        return AlertView.of(alert);
    }

    @Transactional
    public void delete(UUID userId, UUID alertId) {
        Alert alert = alerts.findByIdAndUserId(alertId, userId)
                .orElseThrow(() -> new NotFoundException("No such alert"));
        alerts.delete(alert);
    }

    /** Account deletion is a soft delete, so the foreign-key cascade doesn't apply. */
    @EventListener
    @Transactional
    public void onUserDeleted(UserDeletedEvent event) {
        alerts.deleteAllForUser(event.userId());
    }

    private void requirePlan(UUID userId, AlertKind kind) {
        if (!plans.currentPlan(userId).includes(kind.minimumPlan())) {
            throw new PlanUpgradeRequiredException(
                    "Score alerts are part of the Pro and Premium plans. Upgrade to use them.");
        }
    }

    private void requireRoomForActive(UUID userId) {
        Integer max = entitlements.maxActiveAlerts(userId);
        if (max != null && alerts.countByUserIdAndActiveTrue(userId) >= max) {
            throw new PlanLimitExceededException(
                    "Your plan allows %d active alerts. Switch one off or upgrade to add more.".formatted(max));
        }
    }

    private static BigDecimal checkThreshold(AlertKind kind, BigDecimal threshold) {
        if (!kind.needsThreshold()) {
            if (threshold != null) {
                throw new InvalidRequestException(kind + " alerts have no threshold");
            }
            return null;
        }
        if (threshold == null) {
            throw new InvalidRequestException(kind + " alerts need a threshold");
        }
        if (kind.isPrice() && (threshold.signum() <= 0 || threshold.compareTo(MAX_PRICE) > 0)) {
            throw new InvalidRequestException("A price threshold must be more than 0 and at most 1,000,000");
        }
        if (kind.isPercent() && (threshold.signum() <= 0 || threshold.compareTo(MAX_PERCENT) > 0)) {
            throw new InvalidRequestException("A percent move must be more than 0 and at most 100");
        }
        if (kind.isScoreMove() && (threshold.compareTo(MIN_SCORE_MOVE) < 0 || threshold.compareTo(MAX_SCORE) > 0)) {
            throw new InvalidRequestException("A score move must be from 5 to 100 points");
        }
        if (kind.isScore() && !kind.isScoreMove() && (threshold.signum() < 0 || threshold.compareTo(MAX_SCORE) > 0)) {
            throw new InvalidRequestException("A score threshold must be from 0 to 100");
        }
        if (threshold.stripTrailingZeros().scale() > 6) {
            throw new InvalidRequestException("A threshold can have at most 6 decimal places");
        }
        return threshold;
    }

    public record AlertView(
            UUID id,
            String ticker,
            AlertKind kind,
            BigDecimal threshold,
            boolean active,
            Instant createdAt,
            Instant lastTriggeredAt) {

        static AlertView of(Alert a) {
            return new AlertView(a.getId(), a.getTicker(), a.getKind(),
                    Decimals.trim(a.getThreshold()),
                    a.isActive(), a.getCreatedAt(), a.getLastTriggeredAt());
        }
    }
}
