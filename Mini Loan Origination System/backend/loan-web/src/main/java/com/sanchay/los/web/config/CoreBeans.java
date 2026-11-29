package com.sanchay.los.web.config;

import com.sanchay.los.config.CoreContext;
import com.sanchay.los.config.LosProperties;
import com.sanchay.los.service.ApplicationService;
import com.sanchay.los.service.AuditService;
import com.sanchay.los.service.BusinessClock;
import com.sanchay.los.service.CreditApprovalService;
import com.sanchay.los.service.CustomerService;
import com.sanchay.los.service.DashboardService;
import com.sanchay.los.service.DisbursementService;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.service.ProductConfigService;
import com.sanchay.los.service.ReconciliationService;
import com.sanchay.los.service.ReportService;
import com.sanchay.los.service.ReviewService;
import com.sanchay.los.service.SystemSettingsService;
import com.sanchay.los.service.UserService;
import com.sanchay.los.utility.scheduler.UtilitySchedulerManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;

/**
 * Builds the framework-free core once and exposes its services as Spring beans.
 * The DataSource bean lets actuator report database health.
 */
@Configuration
public class CoreBeans {

    @Bean
    public LosProperties losProperties(Environment env) {
        return new LosProperties(env::getProperty);
    }

    @Bean(destroyMethod = "close")
    public CoreContext coreContext(LosProperties props, @Value("${los.utilities.start-scheduler:true}") boolean startScheduler) {
        return new CoreContext(props).startApplication(startScheduler);
    }

    @Bean
    public DataSource dataSource(CoreContext core) {
        return core.dataSource();
    }

    @Bean
    public BusinessClock businessClock(CoreContext core) {
        return core.clock();
    }

    @Bean
    public CustomerService customerService(CoreContext core) {
        return core.customerService();
    }

    @Bean
    public ApplicationService applicationService(CoreContext core) {
        return core.applicationService();
    }

    @Bean
    public ReviewService reviewService(CoreContext core) {
        return core.reviewService();
    }

    @Bean
    public CreditApprovalService creditApprovalService(CoreContext core) {
        return core.creditApprovalService();
    }

    @Bean
    public DisbursementService disbursementService(CoreContext core) {
        return core.disbursementService();
    }

    @Bean
    public ReportService reportService(CoreContext core) {
        return core.reportService();
    }

    @Bean
    public ReconciliationService reconciliationService(CoreContext core) {
        return core.reconciliationService();
    }

    @Bean
    public DashboardService dashboardService(CoreContext core) {
        return core.dashboardService();
    }

    @Bean
    public UserService userService(CoreContext core) {
        return core.userService();
    }

    @Bean
    public AuditService auditService(CoreContext core) {
        return core.auditService();
    }

    @Bean
    public ProductConfigService productConfigService(CoreContext core) {
        return core.productConfigService();
    }

    @Bean
    public SystemSettingsService systemSettingsService(CoreContext core) {
        return core.settingsService();
    }

    @Bean
    public UtilitySchedulerManager utilitySchedulerManager(CoreContext core) {
        return core.scheduler();
    }

    @Bean
    public FaultInjector faultInjector(CoreContext core) {
        return core.faultInjector();
    }
}
