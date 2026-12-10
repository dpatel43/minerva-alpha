package com.minerva.alpha.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * The nightly AI batch on weekday evenings after the scores (the signals job runs at 19:00 New York time), and a
 * check every 10 minutes for finished batches. ShedLock keeps each on one app instance. Only while AI is on; turned
 * off with {@code minerva-alpha.ai.scheduling.enabled=false} (tests).
 */
@Component
@ConditionalOnBooleanProperty("minerva-alpha.ai.enabled")
@ConditionalOnBooleanProperty(name = "minerva-alpha.ai.scheduling.enabled", matchIfMissing = true)
class AiScheduler {

    private final AnalysisBatches batches;

    AiScheduler(AnalysisBatches batches) {
        this.batches = batches;
    }

    @Scheduled(cron = "${minerva-alpha.ai.scheduling.batch-cron:0 0 20 * * MON-FRI}",
            zone = "${minerva-alpha.ai.market-zone:America/New_York}")
    @SchedulerLock(name = "ai-analysis-batch", lockAtMostFor = "PT30M")
    void submitNightly() {
        batches.submitNightly();
    }

    @Scheduled(cron = "${minerva-alpha.ai.scheduling.collect-cron:0 */10 * * * *}")
    @SchedulerLock(name = "ai-analysis-collect", lockAtMostFor = "PT30M")
    void collectFinished() {
        batches.collectFinished();
    }
}
