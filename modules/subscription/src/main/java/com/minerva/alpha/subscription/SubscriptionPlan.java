package com.minerva.alpha.subscription;

import java.util.Set;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.minerva.alpha.common.plan.PlanTier;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

/**
 * Catalog entry for a plan. Rows are seeded by Liquibase (005-seed-plans.yaml) and are read-only at runtime.
 */
@Entity
@Table(name = "subscription_plans")
public class SubscriptionPlan {

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "code")
    private PlanTier code;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "monthly_price_cents", nullable = false)
    private int monthlyPriceCents;

    @Column(name = "currency", nullable = false, length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;

    /** Null means unlimited. */
    @Column(name = "max_watchlist_symbols")
    private Integer maxWatchlistSymbols;

    /** Null means unlimited. */
    @Column(name = "max_daily_ai_analyses")
    private Integer maxDailyAiAnalyses;

    /** Null means unlimited. */
    @Column(name = "max_active_alerts")
    private Integer maxActiveAlerts;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "subscription_plan_features", joinColumns = @JoinColumn(name = "plan_code"))
    @Column(name = "feature")
    private Set<String> features;

    protected SubscriptionPlan() {
    }

    public PlanTier getCode() {
        return code;
    }

    public String getDisplayName() {
        return displayName;
    }

    public int getMonthlyPriceCents() {
        return monthlyPriceCents;
    }

    public String getCurrency() {
        return currency;
    }

    public Integer getMaxWatchlistSymbols() {
        return maxWatchlistSymbols;
    }

    public Integer getMaxDailyAiAnalyses() {
        return maxDailyAiAnalyses;
    }

    public Integer getMaxActiveAlerts() {
        return maxActiveAlerts;
    }

    public Set<String> getFeatures() {
        return Set.copyOf(features);
    }
}
