package com.sanchay.los.web.config;

import com.sanchay.los.model.UtilityName;
import com.sanchay.los.service.ReconciliationService;
import com.sanchay.los.utility.scheduler.UtilitySchedulerManager;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Actuator: utilities liveness in /actuator/health, and gauges for utility runs and core-push lag. */
@Configuration
public class ObservabilityConfig {

    @Bean
    public HealthIndicator utilities(UtilitySchedulerManager scheduler) {
        return () -> {
            var core = scheduler.status(UtilityName.CORE_DATA_PUSH);
            var overdue = scheduler.status(UtilityName.OVERDUE_REVIEW);
            Health.Builder b = scheduler.corePushHealthy() ? Health.up() : Health.down();
            return b.withDetail("schedulerStarted", scheduler.isStarted())
                    .withDetail("corePushLastCycle", String.valueOf(core.lastHeartbeat()))
                    .withDetail("overdueNextRun", String.valueOf(overdue.nextRun()))
                    .build();
        };
    }

    @Bean
    public MeterBinder losMetrics(ReconciliationService reconciliation, UtilitySchedulerManager scheduler) {
        return registry -> {
            Gauge.builder("los.corepush.pending", () -> reconciliation.reconcile().pendingPush())
                    .description("Disbursed applications not yet in NG_CORE_BANKING (push lag)").register(registry);
            Gauge.builder("los.corepush.missing", () -> reconciliation.reconcile().missing())
                    .description("EXIT applications without a core row (must be 0)").register(registry);
            Gauge.builder("los.utility.runs", () -> scheduler.status(UtilityName.OVERDUE_REVIEW).recentRuns().size()
                            + scheduler.status(UtilityName.CORE_DATA_PUSH).recentRuns().size())
                    .description("Recent utility_run rows (last 25 per utility)").register(registry);
        };
    }
}
