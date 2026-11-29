package com.sanchay.los.web.controller;

import com.sanchay.los.config.LosProperties;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.model.EligibilityResult;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.input.CalculatorInput;
import com.sanchay.los.service.ApplicationService;
import com.sanchay.los.service.CustomerService;
import com.sanchay.los.service.DashboardService;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.service.ProductConfigService;
import com.sanchay.los.service.SystemSettingsService;
import com.sanchay.los.utility.scheduler.UtilitySchedulerManager;
import com.sanchay.los.web.dto.Requests;
import com.sanchay.los.web.dto.Views;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reference data, live calculator, dashboard and the command-palette search. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Meta, calculator, dashboard")
public class MetaController {
    private final ApplicationService applications;
    private final CustomerService customers;
    private final ProductConfigService productConfig;
    private final SystemSettingsService settings;
    private final DashboardService dashboard;
    private final UtilitySchedulerManager scheduler;
    private final FaultInjector faults;
    private final LosProperties props;

    public MetaController(ApplicationService applications, CustomerService customers, ProductConfigService productConfig,
                          SystemSettingsService settings, DashboardService dashboard, UtilitySchedulerManager scheduler,
                          FaultInjector faults, LosProperties props) {
        this.applications = applications;
        this.customers = customers;
        this.productConfig = productConfig;
        this.settings = settings;
        this.dashboard = dashboard;
        this.scheduler = scheduler;
        this.faults = faults;
        this.props = props;
    }

    /** Branches, current product rules, business date, environment and utility heartbeat for the shell. */
    @GetMapping("/meta")
    public Map<String, Object> meta() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("brand", props.brandName());
        m.put("profile", props.profile());
        m.put("businessDate", settings.businessDate());
        m.put("branches", applications.branches());
        m.put("products", productConfig.currentAll());
        m.put("corePushHealthy", scheduler.corePushHealthy());
        m.put("faultInjectionAvailable", faults.enabled());
        m.put("faultArmed", faults.armedPoint().map(Enum::name).orElse(null));
        m.put("overdueThresholdDays", settings.overdueThresholdDays());
        return m;
    }

    /** EMI, FOIR and every rule for the values typed so far. Nothing is saved. */
    @PostMapping("/calculator/preview")
    public EligibilityResult preview(@RequestBody Requests.CalculatorRequest r) {
        return applications.preview(new CalculatorInput(r.product(), r.requestedAmount(), r.tenureMonths(), r.monthlyIncome(),
                r.existingMonthlyObligations() == null ? java.math.BigDecimal.ZERO : r.existingMonthlyObligations(),
                r.hasCoBorrower(), r.customerId(), r.dateOfBirth()));
    }

    @GetMapping("/dashboard")
    public DashboardService.Dashboard dashboard() {
        return dashboard.load();
    }

    /** Command palette: customers by id / name / mobile and applications by number. */
    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam String q) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (q == null || q.trim().length() < 2) {
            m.put("customers", List.of());
            m.put("applications", List.of());
            return m;
        }
        var cust = customers.search(q, 0, 6);
        var apps = applications.search(new LoanApplicationDao.Filter(null, null, null, null, q, null, null, null,
                "createdAt", true), 0, 6);
        List<Views.CustomerListItem> c = new ArrayList<>();
        cust.items().forEach(s -> c.add(Views.CustomerListItem.of(s, settings.businessDate().businessDate())));
        m.put("customers", c);
        m.put("applications", apps.items().stream().map(Views.ApplicationListItem::of).toList());
        return m;
    }

    @GetMapping("/products/{product}/history")
    public Object productHistory(@org.springframework.web.bind.annotation.PathVariable Product product) {
        return productConfig.history(product);
    }
}
