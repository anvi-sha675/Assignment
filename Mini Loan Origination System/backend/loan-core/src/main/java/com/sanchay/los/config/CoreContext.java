package com.sanchay.los.config;

import com.sanchay.los.dao.AlertDao;
import com.sanchay.los.dao.AuditDao;
import com.sanchay.los.dao.BranchDao;
import com.sanchay.los.dao.CoreBankingDao;
import com.sanchay.los.dao.CustomerDao;
import com.sanchay.los.dao.DashboardDao;
import com.sanchay.los.dao.DisbursementDao;
import com.sanchay.los.dao.DocumentDao;
import com.sanchay.los.dao.HistoryDao;
import com.sanchay.los.dao.IdempotencyDao;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.dao.ProductConfigDao;
import com.sanchay.los.dao.ReportDao;
import com.sanchay.los.dao.SequenceDao;
import com.sanchay.los.dao.SystemParameterDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.dao.UserDao;
import com.sanchay.los.dao.UtilityRunDao;
import com.sanchay.los.service.ApplicationFormService;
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
import com.sanchay.los.service.eligibility.EligibilityEngine;
import com.sanchay.los.utility.KycCrypto;
import com.sanchay.los.utility.scheduler.CoreDataPushUtility;
import com.sanchay.los.utility.scheduler.OverdueReviewUtility;
import com.sanchay.los.utility.scheduler.UtilitySchedulerManager;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;

/**
 * Composition root of the framework-free core. Builds the HikariCP pool, runs Flyway, and wires every
 * DAO, service and utility by hand. The console uses it directly; the web app exposes its services as
 * Spring beans. One wiring, two front ends.
 */
public final class CoreContext implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(CoreContext.class);

    private final LosProperties props;
    private final HikariDataSource dataSource;
    private final TransactionManager tx;

    // DAOs
    private final CustomerDao customerDao = new CustomerDao();
    private final LoanApplicationDao applicationDao = new LoanApplicationDao();
    private final HistoryDao historyDao = new HistoryDao();
    private final DisbursementDao disbursementDao = new DisbursementDao();
    private final AlertDao alertDao = new AlertDao();
    private final UtilityRunDao utilityRunDao = new UtilityRunDao();
    private final CoreBankingDao coreBankingDao = new CoreBankingDao();
    private final ProductConfigDao productConfigDao = new ProductConfigDao();
    private final SystemParameterDao systemParameterDao = new SystemParameterDao();
    private final SequenceDao sequenceDao = new SequenceDao();
    private final UserDao userDao = new UserDao();
    private final AuditDao auditDao = new AuditDao();
    private final DocumentDao documentDao = new DocumentDao();
    private final IdempotencyDao idempotencyDao = new IdempotencyDao();
    private final BranchDao branchDao = new BranchDao();
    private final DashboardDao dashboardDao = new DashboardDao();
    private final ReportDao reportDao = new ReportDao();

    // services
    private final BusinessClock clock;
    private final AuditService auditService;
    private final FaultInjector faultInjector;
    private final ProductConfigService productConfigService;
    private final SystemSettingsService settingsService;
    private final CustomerService customerService;
    private final ApplicationService applicationService;
    private final ReviewService reviewService;
    private final ApplicationFormService formService;
    private final CreditApprovalService creditApprovalService;
    private final DisbursementService disbursementService;
    private final ReportService reportService;
    private final ReconciliationService reconciliationService;
    private final DashboardService dashboardService;
    private final UserService userService;

    // utilities
    private final OverdueReviewUtility overdueUtility;
    private final CoreDataPushUtility corePushUtility;
    private final UtilitySchedulerManager scheduler;

    public CoreContext(LosProperties props) {
        this(props, BusinessClock.systemClock(props.zone()), props.dbUrl(), false);
    }

    /**
     * @param clock       wall clock (tests and the Verification Center pass a fixed clock)
     * @param jdbcUrl     database URL (the Verification Center passes the isolated schema)
     * @param cleanFirst  drop and recreate the schema first (Verification Center / tests only)
     */
    public CoreContext(LosProperties props, Clock clock, String jdbcUrl, boolean cleanFirst) {
        this.props = props;
        this.dataSource = createDataSource(props, jdbcUrl);
        migrate(cleanFirst);
        this.tx = new TransactionManager(dataSource);
        this.clock = new BusinessClock(clock, tx, systemParameterDao);
        this.auditService = new AuditService(tx, auditDao, this.clock);
        this.faultInjector = new FaultInjector(props.isDemo() || cleanFirst);
        this.productConfigService = new ProductConfigService(tx, productConfigDao, this.clock, auditService);
        this.settingsService = new SystemSettingsService(tx, systemParameterDao, this.clock, auditService);
        this.customerService = new CustomerService(tx, customerDao, applicationDao, sequenceDao, kycCrypto(props),
                this.clock, auditService);
        this.applicationService = new ApplicationService(tx, applicationDao, customerDao, branchDao, historyDao, sequenceDao,
                productConfigService, new EligibilityEngine(), this.clock, faultInjector);
        this.reviewService = new ReviewService(tx, applicationDao, historyDao, this.clock);
        this.formService = new ApplicationFormService(props.brandName());
        this.creditApprovalService = new CreditApprovalService(tx, applicationDao, customerDao, historyDao, documentDao,
                formService, applicationService, this.clock, props.documentsDir());
        this.disbursementService = new DisbursementService(tx, applicationDao, disbursementDao, documentDao, historyDao,
                idempotencyDao, customerDao, formService, this.clock, faultInjector, props.isDemo() || cleanFirst);
        this.reportService = new ReportService(tx, reportDao, this.clock, settingsService, auditService);
        this.reconciliationService = new ReconciliationService(tx, coreBankingDao, alertDao, this.clock);
        this.dashboardService = new DashboardService(tx, dashboardDao, historyDao, this.clock, settingsService);
        this.userService = new UserService(tx, userDao, this.clock, auditService, props.maxFailedLogins(),
                props.lockoutMinutes());
        this.overdueUtility = new OverdueReviewUtility(tx, applicationDao, alertDao, utilityRunDao, this.clock,
                settingsService, props.exportsDir());
        this.corePushUtility = new CoreDataPushUtility(tx, applicationDao, customerDao, disbursementDao, coreBankingDao,
                historyDao, utilityRunDao, this.clock, faultInjector, props.corePushBatchSize(),
                props.corePushMaxBackoffSeconds());
        this.scheduler = new UtilitySchedulerManager(overdueUtility, corePushUtility, settingsService, this.clock, tx,
                utilityRunDao, props.exportsDir());
        productConfigService.seedDefaultsIfMissing(props);
    }

    /** Creates users (bootstrap admin, demo users) and starts the scheduler if enabled. */
    public CoreContext startApplication(boolean startScheduler) {
        if (props.isDemo()) {
            userService.seedDemoUsers(props.demoUserPassword());
        }
        userService.bootstrapAdmin(props.adminBootstrapPassword());
        if (startScheduler && props.utilitiesEnabled()) {
            scheduler.start();
        }
        return this;
    }

    private static HikariDataSource createDataSource(LosProperties props, String url) {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(url);
        cfg.setUsername(props.dbUser());
        cfg.setPassword(props.dbPassword());
        cfg.setMaximumPoolSize(props.dbPoolSize());
        cfg.setMinimumIdle(Math.min(2, props.dbPoolSize()));
        cfg.setPoolName("los-pool");
        cfg.setConnectionTimeout(10_000);
        cfg.setValidationTimeout(3_000);
        cfg.setMaxLifetime(1_500_000);
        cfg.setTransactionIsolation("TRANSACTION_READ_COMMITTED");
        // 0 affected rows for "INSERT ... ON DUPLICATE KEY UPDATE id = id" when the row already exists
        cfg.addDataSourceProperty("useAffectedRows", "true");
        cfg.addDataSourceProperty("cachePrepStmts", "true");
        cfg.addDataSourceProperty("prepStmtCacheSize", "250");
        cfg.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        cfg.addDataSourceProperty("useServerPrepStmts", "true");
        cfg.addDataSourceProperty("characterEncoding", "UTF-8");
        return new HikariDataSource(cfg);
    }

    private void migrate(boolean cleanFirst) {
        var cfg = Flyway.configure().dataSource(dataSource).cleanDisabled(!cleanFirst);
        if (props.isDemo() && !cleanFirst) {
            cfg.locations("classpath:db/migration", "classpath:db/demo");
        } else {
            cfg.locations("classpath:db/migration");
        }
        Flyway flyway = cfg.load();
        if (cleanFirst) {
            flyway.clean();
        }
        var result = flyway.migrate();
        log.info("Flyway: {} migration(s) applied, schema version {}", result.migrationsExecuted, result.targetSchemaVersion);
    }

    private static KycCrypto kycCrypto(LosProperties props) {
        String key = props.kycEncKey();
        if (key != null && !key.isBlank()) {
            return KycCrypto.fromBase64(key);
        }
        if (props.isProd()) {
            throw new IllegalStateException("KYC_ENC_KEY must be set in the prod profile (base64 of 32 random bytes)");
        }
        log.warn("KYC_ENC_KEY not set; using the built-in DEVELOPMENT key. Never do this in production.");
        return KycCrypto.developmentKey();
    }

    @Override
    public void close() {
        scheduler.shutdown();
        dataSource.close();
    }

    public LosProperties props() { return props; }
    public HikariDataSource dataSource() { return dataSource; }
    public TransactionManager tx() { return tx; }
    public BusinessClock clock() { return clock; }
    public AuditService auditService() { return auditService; }
    public FaultInjector faultInjector() { return faultInjector; }
    public ProductConfigService productConfigService() { return productConfigService; }
    public SystemSettingsService settingsService() { return settingsService; }
    public CustomerService customerService() { return customerService; }
    public ApplicationService applicationService() { return applicationService; }
    public ReviewService reviewService() { return reviewService; }
    public ApplicationFormService formService() { return formService; }
    public CreditApprovalService creditApprovalService() { return creditApprovalService; }
    public DisbursementService disbursementService() { return disbursementService; }
    public ReportService reportService() { return reportService; }
    public ReconciliationService reconciliationService() { return reconciliationService; }
    public DashboardService dashboardService() { return dashboardService; }
    public UserService userService() { return userService; }
    public OverdueReviewUtility overdueUtility() { return overdueUtility; }
    public CoreDataPushUtility corePushUtility() { return corePushUtility; }
    public UtilitySchedulerManager scheduler() { return scheduler; }
    public LoanApplicationDao applicationDao() { return applicationDao; }
    public HistoryDao historyDao() { return historyDao; }
    public DisbursementDao disbursementDao() { return disbursementDao; }
    public CoreBankingDao coreBankingDao() { return coreBankingDao; }
    public AlertDao alertDao() { return alertDao; }
    public CustomerDao customerDao() { return customerDao; }
}
