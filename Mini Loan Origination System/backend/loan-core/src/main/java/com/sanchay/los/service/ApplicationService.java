package com.sanchay.los.service;

import com.sanchay.los.dao.BranchDao;
import com.sanchay.los.dao.CustomerDao;
import com.sanchay.los.dao.HistoryDao;
import com.sanchay.los.dao.Jdbc;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.dao.SequenceDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.ApplicationHistory;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.Branch;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.EligibilityResult;
import com.sanchay.los.model.HistoryAction;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.ProductRules;
import com.sanchay.los.model.RejectionStage;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.RuleCheck;
import com.sanchay.los.model.RuleViolation;
import com.sanchay.los.model.exception.ConcurrencyException;
import com.sanchay.los.model.exception.DuplicateResourceException;
import com.sanchay.los.model.exception.InvalidStateTransitionException;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.model.input.ApplicationInput;
import com.sanchay.los.model.input.CalculatorInput;
import com.sanchay.los.service.eligibility.EligibilityEngine;
import com.sanchay.los.utility.IndianCurrencyFormatter;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Application capture (DRAFT), editing (DRAFT only) and submission with eligibility assessment. */
public class ApplicationService {
    public static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999999.99");
    private static final Set<String> RELATIONS = Set.of("SPOUSE", "FATHER", "MOTHER", "SIBLING", "SON", "DAUGHTER",
            "GUARDIAN", "OTHER");

    private final TransactionManager tx;
    private final LoanApplicationDao applications;
    private final CustomerDao customers;
    private final BranchDao branches;
    private final HistoryDao history;
    private final SequenceDao sequences;
    private final ProductConfigService productConfig;
    private final EligibilityEngine engine;
    private final BusinessClock clock;
    private final FaultInjector faults;

    public record SubmissionOutcome(LoanApplication application, EligibilityResult result) {
    }

    public ApplicationService(TransactionManager tx, LoanApplicationDao applications, CustomerDao customers,
                              BranchDao branches, HistoryDao history, SequenceDao sequences,
                              ProductConfigService productConfig, EligibilityEngine engine, BusinessClock clock,
                              FaultInjector faults) {
        this.tx = tx;
        this.applications = applications;
        this.customers = customers;
        this.branches = branches;
        this.history = history;
        this.sequences = sequences;
        this.productConfig = productConfig;
        this.engine = engine;
        this.clock = clock;
        this.faults = faults;
    }

    // create / edit

    public LoanApplication createDraft(ApplicationInput in, RequestContext ctx) {
        Access.requireAny(ctx, Role.LOAN_OFFICER);
        validate(in);
        try {
            return tx.inTransaction(t -> {
                Connection c = t.connection();
                Customer cu = customers.findById(c, in.customerId())
                        .orElseThrow(() -> ValidationException.field("customerId", "Customer " + in.customerId() + " not found"));
                Branch br = activeBranch(c, in.branchCode());
                assertNoActive(c, cu, in.product(), null);
                LocalDateTime now = clock.now();
                LoanApplication a = new LoanApplication();
                a.setCustomerId(cu.getCustomerId());
                a.setCustomerCode(cu.getCustomerCode());
                a.setCustomerName(cu.getFullName());
                a.setProduct(in.product());
                a.setBranchCode(br.branchCode());
                a.setBranchName(br.branchName());
                copyFinancials(a, in);
                a.setStatus(ApplicationStatus.DRAFT);
                a.setCreatedAt(now);
                a.setCreatedBy(ctx.userCode());
                a.setApplicationNumber(nextApplicationNumber(c, in.product(), br.branchCode(), clock.today()));
                a.setApplicationId(applications.insert(c, a));
                history.insert(c, a.getApplicationId(), HistoryAction.CREATE, null, ApplicationStatus.DRAFT,
                        ctx.userCode(), now, "Draft created: " + summary(a));
                return a;
            });
        } catch (RuntimeException e) {
            throw mapActiveKey(e, in.customerId(), in.product());
        }
    }

    public LoanApplication updateDraft(long applicationId, ApplicationInput in, int expectedVersion, RequestContext ctx) {
        Access.requireAny(ctx, Role.LOAN_OFFICER);
        validate(in);
        try {
            return tx.inTransaction(t -> {
                Connection c = t.connection();
                LoanApplication a = lock(c, applicationId);
                if (a.getStatus() != ApplicationStatus.DRAFT) {
                    throw new InvalidStateTransitionException(a.getStatus(), "Application " + a.getApplicationNumber()
                            + " is " + a.getStatus() + "; only DRAFT applications can be edited");
                }
                if (!Objects.equals(in.customerId(), a.getCustomerId())) {
                    throw ValidationException.field("customerId", "The customer of an application cannot be changed");
                }
                if (a.getVersion() != expectedVersion) {
                    throw new ConcurrencyException("Application " + a.getApplicationNumber()
                            + " was changed by someone else. Reload and try again.");
                }
                Customer cu = customers.findById(c, a.getCustomerId()).orElseThrow();
                if (in.product() != a.getProduct()) {
                    assertNoActive(c, cu, in.product(), a.getApplicationId());
                }
                Branch br = activeBranch(c, in.branchCode());
                String before = summary(a);
                a.setProduct(in.product());
                a.setBranchCode(br.branchCode());
                a.setBranchName(br.branchName());
                copyFinancials(a, in);
                LocalDateTime now = clock.now();
                a.setUpdatedAt(now);
                a.setUpdatedBy(ctx.userCode());
                if (applications.updateDraft(c, a, expectedVersion) == 0) {
                    throw new ConcurrencyException("Application " + a.getApplicationNumber()
                            + " was changed by someone else. Reload and try again.");
                }
                a.setVersion(expectedVersion + 1);
                history.insert(c, a.getApplicationId(), HistoryAction.EDIT, ApplicationStatus.DRAFT, ApplicationStatus.DRAFT,
                        ctx.userCode(), now, "Edited. Before: " + before + ". After: " + summary(a));
                return a;
            });
        } catch (RuntimeException e) {
            throw mapActiveKey(e, in.customerId(), in.product());
        }
    }

    // submit

    /**
     * One transaction: re-validate, snapshot current rules, compute EMI and FOIR, evaluate every rule,
     * store the assessment, move DRAFT to UNDER_REVIEW (eligible) or REJECTED (ineligible), write history.
     */
    public SubmissionOutcome submit(long applicationId, RequestContext ctx) {
        Access.requireAny(ctx, Role.LOAN_OFFICER);
        return tx.inTransaction(t -> {
            Connection c = t.connection();
            LoanApplication a = lock(c, applicationId);
            if (a.getStatus() != ApplicationStatus.DRAFT) {
                a.getStatus().assertTransition(ApplicationStatus.UNDER_REVIEW, ctx.userCode());
                throw new InvalidStateTransitionException(a.getStatus(), "Only DRAFT applications can be submitted");
            }
            validate(toInput(a));
            Customer cu = customers.findById(c, a.getCustomerId()).orElseThrow();
            ProductRules rules = productConfig.current(a.getProduct());
            LocalDate businessDate = clock.today();
            EligibilityResult result = engine.evaluate(rules, a.getRequestedAmount(), a.getTenureMonths(),
                    a.getMonthlyIncome(), a.getExistingMonthlyObligations(), a.hasCoBorrower(), cu.getDateOfBirth(),
                    businessDate);
            ApplicationStatus target = result.eligible() ? ApplicationStatus.UNDER_REVIEW : ApplicationStatus.REJECTED;
            a.getStatus().assertTransition(target, ctx.userCode());
            LocalDateTime now = clock.now();
            String reasons = JsonSupport.write(result.violations());
            String snapshot = JsonSupport.write(snapshot(rules, a, cu, result, businessDate));
            int rows = applications.updateSubmission(c, a.getApplicationId(), target,
                    result.eligible() ? null : RejectionStage.SUBMISSION, rules.annualInterestRate(), result.emi(),
                    FoirCalculator.forStorage(result.foirPercent()), result.eligible(), reasons, snapshot, now,
                    ctx.userCode(), a.getVersion());
            if (rows == 0) {
                throw new ConcurrencyException("Application " + a.getApplicationNumber() + " was changed concurrently");
            }
            history.insert(c, a.getApplicationId(), HistoryAction.SUBMIT, ApplicationStatus.DRAFT, target, ctx.userCode(),
                    now, submissionRemarks(result, rules));
            faults.checkpoint(FaultInjector.Point.SUBMISSION);
            return new SubmissionOutcome(applications.findById(c, a.getApplicationId()).orElseThrow(), result);
        });
    }

    private static String submissionRemarks(EligibilityResult r, ProductRules rules) {
        String metrics = "EMI " + IndianCurrencyFormatter.rupees(r.emi()) + ", FOIR "
                + FoirCalculator.display(r.foirPercent(), rules.maxFoirPercent()) + ", rate "
                + rules.annualInterestRate().stripTrailingZeros().toPlainString() + "% (rules v" + rules.versionNo() + ")";
        if (r.eligible()) {
            return "Eligible; moved to UNDER_REVIEW. " + metrics;
        }
        return "Ineligible; rejected at submission. Failed rules: " + r.violations().stream()
                .map(v -> v.ruleCode() + " (" + v.message() + ")").collect(Collectors.joining("; ")) + ". " + metrics;
    }

    private static Map<String, Object> snapshot(ProductRules rules, LoanApplication a, Customer cu, EligibilityResult r,
                                                LocalDate businessDate) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("rules", rules);
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("requestedAmount", a.getRequestedAmount());
        inputs.put("tenureMonths", a.getTenureMonths());
        inputs.put("monthlyIncome", a.getMonthlyIncome());
        inputs.put("existingMonthlyObligations", a.getExistingMonthlyObligations());
        inputs.put("hasCoBorrower", a.hasCoBorrower());
        inputs.put("dateOfBirth", cu.getDateOfBirth());
        inputs.put("ageYears", cu.ageOn(businessDate));
        s.put("inputs", inputs);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("emi", r.emi());
        out.put("foirPercentFullPrecision", r.foirPercent());
        out.put("eligible", r.eligible());
        out.put("checks", r.checks());
        s.put("result", out);
        s.put("businessDate", businessDate);
        return s;
    }

    // queries

    public LoanApplication get(long applicationId) {
        return tx.read(c -> applications.findById(c, applicationId))
                .orElseThrow(() -> new NotFoundException("Application " + applicationId + " not found"));
    }

    public LoanApplication getByNumber(String number) {
        return tx.read(c -> applications.findByNumber(c, number.trim().toUpperCase()))
                .orElseThrow(() -> new NotFoundException("Application " + number + " not found"));
    }

    public PageResult<LoanApplication> search(LoanApplicationDao.Filter filter, int page, int size) {
        return tx.read(c -> applications.search(c, filter, Math.max(0, page), CustomerService.clampSize(size)));
    }

    public List<ApplicationHistory> history(long applicationId) {
        get(applicationId);
        return tx.read(c -> history.findByApplication(c, applicationId));
    }

    public List<RuleViolation> violations(LoanApplication a) {
        return JsonSupport.readViolations(a.getEligibilityReasonsJson());
    }

    public List<Branch> branches() {
        return tx.read(branches::findAll);
    }

    public EmiCalculator.Schedule repaymentSchedule(LoanApplication a) {
        BigDecimal rate = a.getAnnualInterestRate() != null ? a.getAnnualInterestRate()
                : productConfig.current(a.getProduct()).annualInterestRate();
        BigDecimal principal = a.getApprovedAmount() != null ? a.getApprovedAmount() : a.getRequestedAmount();
        return EmiCalculator.schedule(principal, rate, a.getTenureMonths());
    }

    /** Live calculator: EMI, FOIR and every rule, with nothing persisted. */
    public EligibilityResult preview(CalculatorInput in) {
        Map<String, String> e = new LinkedHashMap<>();
        if (in.product() == null) {
            e.put("product", "Choose a product");
        }
        money(e, "requestedAmount", in.requestedAmount(), false);
        tenure(e, in.tenureMonths());
        money(e, "monthlyIncome", in.monthlyIncome(), false);
        money(e, "existingMonthlyObligations", in.existingMonthlyObligations(), true);
        if (!e.isEmpty()) {
            throw new ValidationException("Enter valid loan details to calculate", e);
        }
        LocalDate dob = in.dateOfBirth();
        if (dob == null && in.customerId() != null) {
            dob = tx.read(c -> customers.findById(c, in.customerId())).map(Customer::getDateOfBirth).orElse(null);
        }
        ProductRules rules = productConfig.current(in.product());
        return engine.evaluate(rules, in.requestedAmount(), in.tenureMonths(), in.monthlyIncome(),
                in.existingMonthlyObligations(), Boolean.TRUE.equals(in.hasCoBorrower()), dob, clock.today());
    }

    /** Checks for the rule checklist, recomputed from the stored snapshot (for applications already submitted). */
    @SuppressWarnings("unchecked")
    public List<RuleCheck> storedChecks(LoanApplication a) {
        if (a.getRuleSnapshotJson() == null) {
            return List.of();
        }
        Map<String, Object> snap = JsonSupport.read(a.getRuleSnapshotJson(), Map.class);
        Map<String, Object> result = (Map<String, Object>) snap.get("result");
        List<Map<String, Object>> checks = (List<Map<String, Object>>) result.get("checks");
        List<RuleCheck> out = new ArrayList<>();
        for (Map<String, Object> m : checks) {
            out.add(new RuleCheck((String) m.get("ruleCode"), (String) m.get("label"), Boolean.TRUE.equals(m.get("passed")),
                    (String) m.get("expected"), (String) m.get("actual"), (String) m.get("message")));
        }
        return out;
    }

    // helpers

    LoanApplication lock(Connection c, long id) throws SQLException {
        return applications.findByIdForUpdate(c, id)
                .orElseThrow(() -> new NotFoundException("Application " + id + " not found"));
    }

    private Branch activeBranch(Connection c, String code) throws SQLException {
        Branch br = branches.find(c, code)
                .orElseThrow(() -> ValidationException.field("branchCode", "Unknown branch " + code));
        if (!br.active()) {
            throw ValidationException.field("branchCode", "Branch " + code + " is not active");
        }
        return br;
    }

    private void assertNoActive(Connection c, Customer cu, Product product, Long ignoreId) throws SQLException {
        var existing = applications.findActive(c, cu.getCustomerId(), product);
        if (existing.isPresent() && !Objects.equals(existing.get().getApplicationId(), ignoreId)) {
            throw activeExists(cu.getCustomerCode(), cu.getFullName(), existing.get());
        }
    }

    private static DuplicateResourceException activeExists(String code, String name, LoanApplication a) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("customerId", a.getCustomerId());
        d.put("customerCode", code);
        d.put("customerName", name);
        d.put("applicationId", a.getApplicationId());
        d.put("applicationNumber", a.getApplicationNumber());
        d.put("product", a.getProduct().name());
        d.put("status", a.getStatus().name());
        return new DuplicateResourceException("ACTIVE_APPLICATION_EXISTS", "Customer " + code + " (" + name
                + ") already has an active " + a.getProduct() + " application " + a.getApplicationNumber() + " in "
                + a.getStatus() + ". A new " + a.getProduct()
                + " application is allowed only after it is REJECTED or DISBURSED.", d);
    }

    /** The UNIQUE(active_key) constraint caught a race that the explicit check missed. */
    private RuntimeException mapActiveKey(RuntimeException e, Long customerId, Product product) {
        if (!Jdbc.isDuplicateKey(e) || !"uk_application_active".equals(Jdbc.violatedKey(e))) {
            return e;
        }
        return tx.read(c -> {
            Customer cu = customers.findById(c, customerId).orElseThrow();
            return applications.findActive(c, customerId, product)
                    .<RuntimeException>map(a -> activeExists(cu.getCustomerCode(), cu.getFullName(), a))
                    .orElse(new DuplicateResourceException("ACTIVE_APPLICATION_EXISTS",
                            "The customer already has an active " + product + " application"));
        });
    }

    private String nextApplicationNumber(Connection c, Product product, String branch, LocalDate businessDate)
            throws SQLException {
        String prefix = product.code() + "/" + branch + "/" + businessDate.getYear();
        long n = sequences.next(c, prefix);
        return prefix + "/" + String.format("%06d", n);
    }

    private static void copyFinancials(LoanApplication a, ApplicationInput in) {
        a.setRequestedAmount(in.requestedAmount().setScale(2));
        a.setTenureMonths(in.tenureMonths());
        a.setMonthlyIncome(in.monthlyIncome().setScale(2));
        a.setExistingMonthlyObligations(in.existingMonthlyObligations() == null ? BigDecimal.ZERO.setScale(2)
                : in.existingMonthlyObligations().setScale(2));
        String cbName = in.coBorrowerName() == null || in.coBorrowerName().isBlank() ? null
                : in.coBorrowerName().trim().replaceAll("\\s+", " ");
        a.setCoBorrowerName(cbName);
        a.setCoBorrowerRelation(cbName == null ? null : in.coBorrowerRelation().trim().toUpperCase());
    }

    private static String summary(LoanApplication a) {
        return a.getProduct() + " " + IndianCurrencyFormatter.rupees(a.getRequestedAmount()) + " for "
                + a.getTenureMonths() + " months at " + a.getBranchCode() + ", income "
                + IndianCurrencyFormatter.rupees(a.getMonthlyIncome()) + ", obligations "
                + IndianCurrencyFormatter.rupees(a.getExistingMonthlyObligations())
                + (a.hasCoBorrower() ? ", co-borrower " + a.getCoBorrowerName() + " (" + a.getCoBorrowerRelation() + ")" : "");
    }

    private static ApplicationInput toInput(LoanApplication a) {
        return new ApplicationInput(a.getCustomerId(), a.getProduct(), a.getBranchCode(), a.getRequestedAmount(),
                a.getTenureMonths(), a.getMonthlyIncome(), a.getExistingMonthlyObligations(), a.getCoBorrowerName(),
                a.getCoBorrowerRelation());
    }

    static void validate(ApplicationInput in) {
        Map<String, String> e = new LinkedHashMap<>();
        if (in.customerId() == null) {
            e.put("customerId", "Choose a customer");
        }
        if (in.product() == null) {
            e.put("product", "Choose a product (PERSONAL or EDUCATION)");
        }
        if (in.branchCode() == null || in.branchCode().isBlank()) {
            e.put("branchCode", "Choose a branch");
        }
        money(e, "requestedAmount", in.requestedAmount(), false);
        tenure(e, in.tenureMonths());
        money(e, "monthlyIncome", in.monthlyIncome(), false);
        if (in.existingMonthlyObligations() != null) {
            money(e, "existingMonthlyObligations", in.existingMonthlyObligations(), true);
        }
        boolean hasName = in.coBorrowerName() != null && !in.coBorrowerName().isBlank();
        boolean hasRelation = in.coBorrowerRelation() != null && !in.coBorrowerRelation().isBlank();
        if (hasName && !hasRelation) {
            e.put("coBorrowerRelation", "Give the co-borrower's relation to the applicant");
        }
        if (hasName && (in.coBorrowerName().trim().length() < 2 || in.coBorrowerName().trim().length() > 120)) {
            e.put("coBorrowerName", "Co-borrower name must be 2 to 120 characters");
        }
        if (hasRelation && !hasName) {
            e.put("coBorrowerName", "Give the co-borrower's name or clear the relation");
        }
        if (hasRelation && !RELATIONS.contains(in.coBorrowerRelation().trim().toUpperCase())) {
            e.put("coBorrowerRelation", "Relation must be one of " + RELATIONS.stream().sorted().toList());
        }
        if (!e.isEmpty()) {
            throw new ValidationException("Please correct the highlighted loan details", e);
        }
    }

    private static void money(Map<String, String> e, String field, BigDecimal v, boolean zeroAllowed) {
        if (v == null) {
            e.put(field, "Required");
        } else if (zeroAllowed ? v.signum() < 0 : v.signum() <= 0) {
            e.put(field, zeroAllowed ? "Cannot be negative" : "Must be greater than zero");
        } else if (v.stripTrailingZeros().scale() > 2) {
            e.put(field, "At most 2 decimal places (paise)");
        } else if (v.compareTo(MAX_AMOUNT) > 0) {
            e.put(field, "Amount is too large");
        }
    }

    private static void tenure(Map<String, String> e, Integer months) {
        if (months == null) {
            e.put("tenureMonths", "Tenure is required (whole months)");
        } else if (months <= 0 || months > 600) {
            e.put("tenureMonths", "Tenure must be a whole number of months between 1 and 600");
        }
    }

    /**
     * Strict tenure parser for text input (console, CSV): rejects "12.5", "12a", "-3", "".
     */
    public static int parseTenure(String raw) {
        if (raw == null || !raw.trim().matches("^[0-9]{1,3}$")) {
            throw ValidationException.field("tenureMonths", "Tenure must be a whole number of months, e.g. 36 (got \"" + raw + "\")");
        }
        int v = Integer.parseInt(raw.trim());
        if (v <= 0 || v > 600) {
            throw ValidationException.field("tenureMonths", "Tenure must be between 1 and 600 months");
        }
        return v;
    }

    /** Strict money parser for text input: digits, optional Indian/Western grouping commas, up to 2 decimals. */
    public static BigDecimal parseMoney(String field, String raw, boolean zeroAllowed) {
        String s = raw == null ? "" : raw.trim().replace(",", "").replace("₹", "").trim();
        if (!s.matches("^[0-9]{1,13}(\\.[0-9]{1,2})?$")) {
            throw ValidationException.field(field, "Enter an amount like 150000 or 1,50,000.50 (got \"" + raw + "\")");
        }
        BigDecimal v = new BigDecimal(s);
        if (!zeroAllowed && v.signum() == 0) {
            throw ValidationException.field(field, "Must be greater than zero");
        }
        return v.setScale(2);
    }
}
