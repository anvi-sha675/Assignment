package com.sanchay.los.console;

import com.sanchay.los.config.CoreContext;
import com.sanchay.los.dao.CustomerDao;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.model.ApplicationDocument;
import com.sanchay.los.model.ApplicationHistory;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.Branch;
import com.sanchay.los.model.CoreBankingRecord;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.ProductRules;
import com.sanchay.los.model.ReconciliationReport;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.RuleCheck;
import com.sanchay.los.model.RuleViolation;
import com.sanchay.los.model.SystemAlert;
import com.sanchay.los.model.UtilityName;
import com.sanchay.los.model.UtilityRun;
import com.sanchay.los.model.exception.LosException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.model.input.ApplicationInput;
import com.sanchay.los.model.input.CustomerInput;
import com.sanchay.los.service.ApplicationFormService;
import com.sanchay.los.service.Access;
import com.sanchay.los.service.ApplicationService;
import com.sanchay.los.service.AuditService;
import com.sanchay.los.service.CustomerService;
import com.sanchay.los.service.DashboardService;
import com.sanchay.los.service.DisbursementService;
import com.sanchay.los.service.EmiCalculator;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.service.FoirCalculator;
import com.sanchay.los.service.ProductConfigService;
import com.sanchay.los.service.ReportService;
import com.sanchay.los.utility.IndianCurrencyFormatter;
import com.sanchay.los.utility.PiiMasker;
import com.sanchay.los.utility.scheduler.CoreDataPushUtility;
import com.sanchay.los.utility.scheduler.OverdueReviewUtility;
import com.sanchay.los.verification.VerificationRunner;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

// main menu loop
public final class MenuController {
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm", Locale.ENGLISH);

    private final CoreContext core;
    private final ConsoleIO io;
    private ConsoleSession session;
    private RequestContext user;
    private final java.util.function.Supplier<ConsoleSession> relogin;

    public MenuController(CoreContext core, ConsoleIO io, ConsoleSession session,
                          java.util.function.Supplier<ConsoleSession> relogin) {
        this.core = core;
        this.io = io;
        this.relogin = relogin;
        signedIn(session);
    }

    private void signedIn(ConsoleSession s) {
        this.session = s;
        this.user = s.ctx();
    }

    private void signOutAndRelogin(String reason) {
        signOut(reason);
        signedIn(relogin.get());
    }

    private void signOut(String reason) {
        io.idleLimit(null);
        core.auditService().record(AuditService.LOGOUT, user, "user/" + user.userCode(), reason, true);
    }

    // checks the user is still valid (disabled, roles changed, password reset, max session time)
    private String revocationReason() {
        Duration max = Duration.ofHours(core.props().sessionMaxHours());
        if (Instant.now().isAfter(session.authenticatedAt().plus(max))) {
            return "Session older than " + max.toHours() + " hours";
        }
        return core.userService().sessionRevocationReason(user.userCode(), user.roles(), session.accountVersion())
                .orElse(null);
    }

    public void run() {
        while (true) {
            io.blank();
            io.println(io.bold(core.props().brandName()) + io.dim("  |  ") + "user " + io.bold(user.userCode()) + " "
                    + io.dim(user.roles().toString()) + io.dim("  |  ") + businessDateBadge());
            io.println(" 1 Customers        2 Applications      3 Review");
            io.println(" 4 Credit Approval  5 Disbursement      6 Reports");
            io.println(" 7 Utilities        8 Settings          9 Demo");
            io.println(" D Dashboard        A Administration    P Change my password");
            io.println(" S Switch user      0 Exit");
            String choice;
            try {
                choice = io.readChoice("Choose: ", List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "D", "A", "P", "S", "0"));
            } catch (ConsoleIO.SessionExpired e) {
                expired();
                continue;
            } catch (ConsoleIO.Cancelled c) {
                signOut("Signed out (console closed)");
                throw c;
            }
            if (choice.equals("0")) {
                signOut("Signed out");
                return;
            }
            String revoked = revocationReason();
            if (revoked != null) {
                io.warn("Your session has ended (" + revoked.toLowerCase(Locale.ROOT) + "). Please sign in again.");
                signOutAndRelogin("Session revoked: " + revoked);
                continue;
            }
            try {
                switch (choice) {
                    case "1" -> customers();
                    case "2" -> applications();
                    case "3" -> review();
                    case "4" -> creditApproval();
                    case "5" -> disbursement();
                    case "6" -> reports();
                    case "7" -> utilities();
                    case "8" -> settings();
                    case "9" -> demo();
                    case "D" -> attempt(this::dashboard);
                    case "A" -> administration();
                    case "P" -> attempt(this::changeOwnPassword);
                    case "S" -> signOutAndRelogin("Signed out (switch user)");
                    default -> io.error("Unknown option");
                }
            } catch (ConsoleIO.SessionExpired e) {
                expired();
            } catch (ConsoleIO.Cancelled c) {
                io.warn("Cancelled.");
            }
        }
    }

    private void expired() {
        io.blank();
        io.warn("Session timed out after " + core.props().sessionIdleMinutes()
                + " minutes without activity; the last input was discarded. Please sign in again.");
        signOutAndRelogin("Session timed out (idle)");
    }

    private void requireRole(Role... roles) {
        Access.requireAny(user, roles);
    }

    private String businessDateBadge() {
        var info = core.settingsService().businessDate();
        String text = "Business date: " + ApplicationFormService.DATE.format(info.businessDate()) + (info.overridden() ? " (override)" : "");
        return info.overridden() ? io.amber(text) : io.dim(text);
    }

    // show errors instead of crashing the menu
    private void attempt(Runnable action) {
        try {
            action.run();
        } catch (ConsoleIO.Cancelled | ConsoleIO.SessionExpired c) {
            throw c;
        } catch (ValidationException e) {
            io.error(e.getMessage());
            e.fieldErrors().forEach((f, m) -> io.println("      " + io.amber(f) + ": " + m));
        } catch (LosException e) {
            io.error("[" + e.code() + "] " + e.getMessage());
        } catch (RuntimeException e) {
            io.error("Unexpected error: " + e.getMessage());
        }
    }

    // --- customers ---
    private void customers() {
        io.heading("Customers");
        io.println(" 1 Create   2 Search (ID / name / mobile)   3 View   4 Edit   5 Reveal full KYC (audited)   0 Back");
        switch (io.readChoice("Choose: ", List.of("1", "2", "3", "4", "5", "0"))) {
            case "1" -> attempt(this::createCustomer);
            case "2" -> attempt(this::searchCustomers);
            case "3" -> attempt(this::viewCustomer);
            case "4" -> attempt(this::editCustomer);
            case "5" -> attempt(this::revealKyc);
            default -> {
            }
        }
    }

    private void createCustomer() {
        io.println(io.dim("Type 'cancel' at any prompt to go back."));
        String name = io.read("Full name: ", s -> checkField("fullName", s));
        LocalDate dob = io.read("Date of birth (yyyy-MM-dd): ", s -> checkDob(ConsoleIO.parseDate(s)));
        String mobile = io.read("Mobile (10 digits, starts 6-9): ", s -> checkField("mobile", s));
        String email = io.read("Email (optional): ", s -> s.isBlank() ? null : checkField("email", s));
        String l1 = io.read("Address line 1: ", s -> checkField("addressLine1", s));
        String l2 = io.read("Address line 2 (optional): ", s -> s.isBlank() ? null : checkField("addressLine2", s));
        String city = io.read("City: ", s -> checkField("city", s));
        String state = io.read("State: ", s -> checkField("state", s));
        String pin = io.read("PIN code (6 digits): ", s -> checkField("pinCode", s));
        String pan = io.read("PAN (ABCDE1234F): ", s -> checkField("pan", s));
        String aadhaar;
        while (true) {
            aadhaar = io.readPassword("Aadhaar (12 digits, hidden): ");
            try {
                checkField("aadhaar", aadhaar);
                break;
            } catch (IllegalArgumentException e) {
                io.error("Invalid value: " + e.getMessage());
            }
        }
        Customer c = core.customerService().create(new CustomerInput(name, dob, mobile, email, l1, l2, city, state, pin, pan, aadhaar), user);
        io.ok("Created customer " + io.bold(c.getCustomerCode()) + " (" + c.getFullName() + ")");
    }

    // checks one customer field right away so the same question is asked again on a mistake
    private String checkField(String field, String raw) {
        String v = raw.trim();
        CustomerInput in = new CustomerInput(
                field.equals("fullName") ? v : null, null,
                field.equals("mobile") ? v : null, field.equals("email") ? v : null,
                field.equals("addressLine1") ? v : null, field.equals("addressLine2") ? v : null,
                field.equals("city") ? v : null, field.equals("state") ? v : null,
                field.equals("pinCode") ? v : null, field.equals("pan") ? v : null,
                field.equals("aadhaar") ? v : null);
        String err = CustomerService.fieldErrors(in, core.clock().today()).get(field);
        if (err != null) {
            throw new IllegalArgumentException(err);
        }
        return v;
    }

    private LocalDate checkDob(LocalDate dob) {
        CustomerInput in = new CustomerInput(null, dob, null, null, null, null, null, null, null, null, null);
        String err = CustomerService.fieldErrors(in, core.clock().today()).get("dateOfBirth");
        if (err != null) {
            throw new IllegalArgumentException(err);
        }
        return dob;
    }

    private void searchCustomers() {
        String q = io.readLine("Search (customer ID, part of name, or mobile; blank = all): ");
        PageResult<CustomerDao.CustomerSummary> page = core.customerService().search(q, 0, 25);
        TablePrinter t = new TablePrinter(List.of("ID", "Code", "Name", "Mobile", "Age", "Active apps", "Disbursed"),
                true, false, false, false, true, true, true);
        LocalDate bd = core.clock().today();
        for (var s : page.items()) {
            Customer c = s.customer();
            t.row(String.valueOf(c.getCustomerId()), c.getCustomerCode(), c.getFullName(), PiiMasker.mobile(c.getMobile()),
                    String.valueOf(c.ageOn(bd)), String.valueOf(s.activeApplications()), IndianCurrencyFormatter.rupees(s.disbursedTotal()));
        }
        io.println(t.isEmpty() ? io.dim("No customers match.") : t.render());
        io.println(io.dim(page.total() + " customer(s)"));
    }

    private Customer pickCustomer() {
        String key = io.readRequired("Customer code (C-000001) or numeric ID: ");
        return key.toUpperCase(Locale.ROOT).startsWith("C-") ? core.customerService().getByCode(key)
                : core.customerService().get(numericId(key, "customer"));
    }

    private void viewCustomer() {
        Customer c = pickCustomer();
        io.heading(c.getCustomerCode() + "  " + c.getFullName());
        io.println("DOB " + ApplicationFormService.DATE.format(c.getDateOfBirth()) + " (age " + c.ageOn(core.clock().today())
                + ")   Mobile " + PiiMasker.mobile(c.getMobile()) + "   Email " + PiiMasker.email(c.getEmail()));
        io.println("Address " + c.formattedAddress());
        io.println("KYC " + c.getKycStatus() + "   PAN " + PiiMasker.pan(c.getPan()) + "   Aadhaar " + PiiMasker.aadhaarFromLast4(c.getAadhaarLast4()));
        printApplications(core.customerService().applicationsOf(c.getCustomerId()));
    }

    private void editCustomer() {
        requireRole(Role.LOAN_OFFICER);
        Customer c = pickCustomer();
        io.println(io.dim("Press Enter to keep the current value; '-' clears an optional field. "
                + "PAN and Aadhaar: Enter keeps what is on file."));
        String name = keep("Full name", c.getFullName());
        LocalDate dob = io.read("Date of birth yyyy-MM-dd [" + c.getDateOfBirth() + "]: ",
                s -> s.isBlank() ? c.getDateOfBirth() : checkDob(ConsoleIO.parseDate(s)));
        String mobile = keep("Mobile", c.getMobile());
        String email = keepOptional("Email", c.getEmail());
        String l1 = keep("Address line 1", c.getAddressLine1());
        String l2 = keepOptional("Address line 2", c.getAddressLine2());
        String city = keep("City", c.getCity());
        String state = keep("State", c.getState());
        String pin = keep("PIN code", c.getPinCode());
        String pan = io.readOptional("PAN [" + PiiMasker.pan(c.getPan()) + "]: ");
        String aadhaar = io.readPassword("Aadhaar, hidden [" + PiiMasker.aadhaarFromLast4(c.getAadhaarLast4()) + "]: ");
        Customer u = core.customerService().update(c.getCustomerId(), new CustomerInput(name, dob, mobile, email, l1, l2, city,
                state, pin, pan, aadhaar.isBlank() ? null : aadhaar.trim()), c.getVersion(), user);
        io.ok("Customer " + u.getCustomerCode() + " updated");
    }

    private String keep(String label, String current) {
        String v = io.readOptional(label + " [" + current + "]: ");
        return v == null ? current : v;
    }

    private String keepOptional(String label, String current) {
        String v = io.readOptional(label + " [" + (current == null ? "none" : current) + "]: ");
        return v == null ? current : v.equals("-") ? null : v;
    }

    private void revealKyc() {
        requireRole(Role.CREDIT_OFFICER, Role.AUDITOR);
        Customer c = pickCustomer();
        if (!io.confirm("Reveal the full PAN and Aadhaar of " + c.getCustomerCode() + "? This is recorded in the audit log.")) {
            return;
        }
        CustomerService.KycReveal k = core.customerService().revealKyc(c.getCustomerId(), user);
        String pan = k.pan() == null ? "not on file" : io.bold(k.pan());
        String aadhaar = k.aadhaar() == null
                ? "not on file (only the last 4 digits are stored: " + PiiMasker.aadhaarFromLast4(c.getAadhaarLast4()) + ")"
                : io.bold(k.aadhaar());
        io.println("PAN " + pan + "   Aadhaar " + aadhaar);
    }

    // --- applications ---
    private void repaymentSchedule() {
        LoanApplication a = pickApplication();
        EmiCalculator.Schedule s = core.applicationService().repaymentSchedule(a);
        io.heading("Repayment schedule  " + a.getApplicationNumber() + "  EMI " + IndianCurrencyFormatter.rupees(s.emi()));
        TablePrinter t = new TablePrinter(List.of("Month", "Opening", "EMI", "Interest", "Principal", "Closing"),
                true, true, true, true, true, true);
        for (EmiCalculator.Installment i : s.rows()) {
            t.row(String.valueOf(i.month()), IndianCurrencyFormatter.rupees(i.opening()), IndianCurrencyFormatter.rupees(i.emi()),
                    IndianCurrencyFormatter.rupees(i.interest()), IndianCurrencyFormatter.rupees(i.principal()),
                    IndianCurrencyFormatter.rupees(i.closing()));
        }
        t.footer("TOTAL", "", IndianCurrencyFormatter.rupees(s.totalPayable()), IndianCurrencyFormatter.rupees(s.totalInterest()), "", "");
        io.println(t.render());
    }

    private void documents() {
        LoanApplication a = pickApplication();
        List<ApplicationDocument> docs = core.creditApprovalService().documents(a.getApplicationId());
        TablePrinter t = new TablePrinter(List.of("Document", "File", "Size", "Created", "By", "SHA-256"));
        for (ApplicationDocument d : docs) {
            t.row(d.docType(), d.fileName(), d.sizeBytes() + " B", DT.format(d.createdAt()), d.createdBy(),
                    d.sha256() == null ? "" : d.sha256().substring(0, Math.min(16, d.sha256().length())) + "…");
        }
        io.println(t.isEmpty() ? io.dim("No documents yet (the Application Form is generated at credit approval).") : t.render());
        if (!docs.isEmpty() && io.confirm("Save a copy of the Application Form PDF to the exports folder?")) {
            Path file = core.props().exportsDir().resolve("application-form-" + a.getApplicationNumber().replace('/', '-') + ".pdf");
            try {
                Files.createDirectories(file.getParent());
                Files.write(file, core.creditApprovalService().applicationForm(a.getApplicationId()));
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            io.ok("Saved " + file.toAbsolutePath());
        }
    }

    private void applications() {
        io.heading("Applications");
        io.println(" 1 Create draft   2 Edit draft   3 Submit   4 View details + history   5 List (filter)");
        io.println(" 6 Repayment schedule   7 Documents + save Application Form PDF   0 Back");
        switch (io.readChoice("Choose: ", List.of("1", "2", "3", "4", "5", "6", "7", "0"))) {
            case "1" -> attempt(this::createDraft);
            case "2" -> attempt(this::editDraft);
            case "3" -> attempt(this::submit);
            case "4" -> attempt(this::viewApplication);
            case "5" -> attempt(this::listApplications);
            case "6" -> attempt(this::repaymentSchedule);
            case "7" -> attempt(this::documents);
            default -> {
            }
        }
    }

    private ApplicationInput readApplication(long customerId, LoanApplication current) {
        Map<Product, ProductRules> rules = core.productConfigService().currentAll();
        rules.forEach((p, r) -> io.println(io.dim(p + ": " + IndianCurrencyFormatter.rupees(r.minAmount()) + " to "
                + IndianCurrencyFormatter.rupees(r.maxAmount()) + ", " + r.minTenureMonths() + "-" + r.maxTenureMonths()
                + " months, min income " + IndianCurrencyFormatter.rupees(r.minMonthlyIncome()) + ", "
                + r.annualInterestRate().stripTrailingZeros().toPlainString() + "% p.a., co-borrower "
                + (r.coBorrowerAllowed() ? "allowed" : "NOT allowed"))));
        String hint = current == null ? "" : " [" + current.getProduct() + "]";
        Product product = io.readEnum("Product (PERSONAL / EDUCATION)" + hint + ": ", Product.class);
        List<Branch> branches = core.applicationService().branches();
        branches.forEach(b -> io.println(io.dim("  " + b.branchCode() + "  " + b.branchName())));
        String branch = io.read("Branch code: ", s -> {
            String v = s.trim().toUpperCase(Locale.ROOT);
            if (branches.stream().noneMatch(b -> b.branchCode().equals(v))) {
                throw new IllegalArgumentException("unknown branch " + v);
            }
            return v;
        });
        BigDecimal amount = io.readMoney("Requested amount (e.g. 1,00,000): ", false);
        int tenure = io.readTenure("Tenure in months (whole number): ");
        BigDecimal income = io.readMoney("Monthly net income: ", false);
        BigDecimal obligations = io.readMoney("Existing monthly obligations (0 if none): ", true);
        String cob = io.readOptional("Co-borrower name (blank if none): ");
        String rel = cob == null ? null : io.readChoice("Relation (SPOUSE/FATHER/MOTHER/SIBLING/SON/DAUGHTER/GUARDIAN/OTHER): ",
                List.of("SPOUSE", "FATHER", "MOTHER", "SIBLING", "SON", "DAUGHTER", "GUARDIAN", "OTHER"));
        ApplicationInput in = new ApplicationInput(customerId, product, branch, amount, tenure, income, obligations, cob, rel);
        var preview = core.applicationService().preview(new com.sanchay.los.model.input.CalculatorInput(product, amount, tenure,
                income, obligations, cob != null, customerId, null));
        io.println("Preview: EMI " + io.bold(IndianCurrencyFormatter.rupees(preview.emi())) + ", FOIR "
                + FoirCalculator.display(preview.foirPercent(), rules.get(product).maxFoirPercent()) + " -> "
                + (preview.eligible() ? io.green("all rules pass") : io.red(preview.violations().size() + " rule(s) would fail")));
        return in;
    }

    private void createDraft() {
        Customer c = pickCustomer();
        io.println("Customer " + c.getCustomerCode() + " " + c.getFullName());
        LoanApplication a = core.applicationService().createDraft(readApplication(c.getCustomerId(), null), user);
        io.ok("Draft " + io.bold(a.getApplicationNumber()) + " created (id " + a.getApplicationId() + ")");
    }

    private LoanApplication pickApplication() {
        String key = io.readRequired("Application number (PL/BR001/2026/000001) or numeric ID: ");
        return key.contains("/") ? core.applicationService().getByNumber(key)
                : core.applicationService().get(numericId(key, "application"));
    }

    private static long numericId(String key, String what) {
        String digits = key.trim();
        if (!digits.matches("^[0-9]{1,18}$")) {
            throw ValidationException.field("id", "Enter a " + what + " number or a numeric ID");
        }
        return Long.parseLong(digits);
    }

    private void editDraft() {
        LoanApplication a = pickApplication();
        if (a.getStatus() != ApplicationStatus.DRAFT) {
            // let the service throw the real error
            core.applicationService().updateDraft(a.getApplicationId(), new ApplicationInput(a.getCustomerId(), a.getProduct(),
                    a.getBranchCode(), a.getRequestedAmount(), a.getTenureMonths(), a.getMonthlyIncome(),
                    a.getExistingMonthlyObligations(), a.getCoBorrowerName(), a.getCoBorrowerRelation()), a.getVersion(), user);
        }
        LoanApplication updated = core.applicationService().updateDraft(a.getApplicationId(),
                readApplication(a.getCustomerId(), a), a.getVersion(), user);
        io.ok("Draft " + updated.getApplicationNumber() + " updated");
    }

    private void submit() {
        LoanApplication a = pickApplication();
        if (!io.confirm("Submit " + a.getApplicationNumber() + " for eligibility assessment?")) {
            return;
        }
        var out = core.applicationService().submit(a.getApplicationId(), user);
        printChecks(out.result().checks());
        LoanApplication s = out.application();
        io.println("EMI " + io.bold(IndianCurrencyFormatter.rupees(s.getProposedEmi())) + "   FOIR "
                + IndianCurrencyFormatter.percent(s.getFoirPercentage()) + "   Rate " + s.getAnnualInterestRate().stripTrailingZeros().toPlainString() + "%");
        if (out.result().eligible()) {
            io.ok(s.getApplicationNumber() + " is eligible and moved to " + io.status(s.getStatus()));
        } else {
            io.error(s.getApplicationNumber() + " is NOT eligible and was " + io.status(s.getStatus()) + ". Failed rules:");
            for (RuleViolation v : out.result().violations()) {
                io.println("   - " + io.red(v.ruleCode()) + ": " + v.message() + io.dim("  (expected " + v.expected() + ", actual " + v.actual() + ")"));
            }
        }
    }

    private void printChecks(List<RuleCheck> checks) {
        TablePrinter t = new TablePrinter(List.of("Rule", "Required", "Actual", "Result"));
        for (RuleCheck c : checks) {
            t.row(c.label(), c.expected(), c.actual(), c.passed() ? io.green("PASS") : io.red("FAIL"));
        }
        io.println(t.render());
    }

    private void viewApplication() {
        LoanApplication a = pickApplication();
        io.heading(a.getApplicationNumber() + "  " + io.status(a.getStatus()));
        io.println("Customer " + a.getCustomerCode() + " " + a.getCustomerName() + "   Product " + a.getProduct()
                + "   Branch " + a.getBranchCode() + " " + a.getBranchName());
        io.println("Amount " + IndianCurrencyFormatter.rupees(a.getRequestedAmount()) + "   Tenure " + a.getTenureMonths()
                + " months   Income " + IndianCurrencyFormatter.rupees(a.getMonthlyIncome()) + "   Obligations "
                + IndianCurrencyFormatter.rupees(a.getExistingMonthlyObligations()));
        if (a.hasCoBorrower()) {
            io.println("Co-borrower " + a.getCoBorrowerName() + " (" + a.getCoBorrowerRelation() + ")");
        }
        if (a.getProposedEmi() != null) {
            io.println("Rate " + a.getAnnualInterestRate().stripTrailingZeros().toPlainString() + "%   EMI "
                    + IndianCurrencyFormatter.rupees(a.getProposedEmi()) + "   FOIR " + IndianCurrencyFormatter.percent(a.getFoirPercentage())
                    + "   Eligible " + a.getEligible());
            printChecks(core.applicationService().storedChecks(a));
        }
        if (a.getStatus() == ApplicationStatus.REJECTED) {
            io.println(io.red("Rejected at " + a.getRejectionStage()));
            core.applicationService().violations(a).forEach(v -> io.println("   - " + v.ruleCode() + ": " + v.message()));
            if (a.getDecisionReason() != null) {
                io.println("   Reviewer: " + a.getDecisionReason());
            }
            if (a.getCreditDecisionReason() != null) {
                io.println("   Credit officer: " + a.getCreditDecisionReason());
            }
        }
        io.heading("History");
        TablePrinter t = new TablePrinter(List.of("When", "Action", "Status", "By", "Remarks"));
        for (ApplicationHistory h : core.applicationService().history(a.getApplicationId())) {
            t.row(DT.format(h.performedAt()), h.action().name(), (h.oldStatus() == null ? "-" : h.oldStatus().name()) + " → "
                    + h.newStatus().name(), h.performedBy(), h.remarks());
        }
        io.println(t.render());
    }

    private void listApplications() {
        Product p = io.readOptionalEnum("Product filter (blank = all): ", Product.class);
        ApplicationStatus s = io.readOptionalEnum("Status filter (blank = all): ", ApplicationStatus.class);
        String q = io.readOptional("Search text (number / customer, blank = none): ");
        PageResult<LoanApplication> page = core.applicationService().search(new LoanApplicationDao.Filter(p,
                s == null ? null : List.of(s), null, null, q, null, null, null, "createdAt", true), 0, 50);
        printApplications(page.items());
        io.println(io.dim(page.total() + " application(s)"));
    }

    private void printApplications(List<LoanApplication> apps) {
        TablePrinter t = new TablePrinter(List.of("ID", "Number", "Customer", "Product", "Amount", "EMI", "Status", "Submitted"),
                true, false, false, false, true, true, false, false);
        BigDecimal total = BigDecimal.ZERO;
        for (LoanApplication a : apps) {
            t.row(String.valueOf(a.getApplicationId()), a.getApplicationNumber(), a.getCustomerName(), a.getProduct().name(),
                    IndianCurrencyFormatter.rupees(a.getRequestedAmount()), IndianCurrencyFormatter.rupees(a.getProposedEmi()),
                    io.status(a.getStatus()), a.getSubmittedAt() == null ? "" : DT.format(a.getSubmittedAt()));
            total = total.add(a.getRequestedAmount());
        }
        t.footer("", "TOTAL", apps.size() + " application(s)", "", IndianCurrencyFormatter.rupees(total), "", "", "");
        io.println(apps.isEmpty() ? io.dim("No applications.") : t.render());
    }

    // --- review ---
    private void review() {
        io.heading("Review queue (UNDER_REVIEW)");
        List<LoanApplication> queue = queue(ApplicationStatus.UNDER_REVIEW);
        LocalDate bd = core.clock().today();
        int threshold = core.settingsService().overdueThresholdDays();
        TablePrinter t = new TablePrinter(List.of("ID", "Number", "Customer", "Amount", "FOIR", "Days waiting"), true, false, false, true, true, true);
        for (LoanApplication a : queue) {
            long days = OverdueReviewUtility.daysWaiting(a.getSubmittedAt(), bd);
            t.row(String.valueOf(a.getApplicationId()), a.getApplicationNumber(), a.getCustomerName(),
                    IndianCurrencyFormatter.rupees(a.getRequestedAmount()), IndianCurrencyFormatter.percent(a.getFoirPercentage()),
                    OverdueReviewUtility.isOverdue(days, threshold) ? io.red(days + " OVERDUE") : days == threshold ? io.amber(days + " due today") : String.valueOf(days));
        }
        io.println(t.isEmpty() ? io.dim("Queue is empty.") : t.render());
        io.println(" 1 Approve   2 Reject (reason)   0 Back");
        switch (io.readChoice("Choose: ", List.of("1", "2", "0"))) {
            case "1" -> attempt(() -> {
                LoanApplication a = pickApplication();
                String remarks = io.readOptional("Remarks (optional): ");
                if (io.confirm("Approve " + a.getApplicationNumber() + " for " + IndianCurrencyFormatter.rupees(a.getRequestedAmount()) + "?")) {
                    LoanApplication r = core.reviewService().approve(a.getApplicationId(), remarks, user);
                    io.ok(r.getApplicationNumber() + " approved; now in " + io.status(r.getStatus()));
                }
            });
            case "2" -> attempt(() -> {
                LoanApplication a = pickApplication();
                String reason = io.readLine("Rejection reason (min 10 characters): ");
                LoanApplication r = core.reviewService().reject(a.getApplicationId(), reason, user);
                io.ok(r.getApplicationNumber() + " rejected");
            });
            default -> {
            }
        }
    }

    private List<LoanApplication> queue(ApplicationStatus status) {
        return core.applicationService().search(new LoanApplicationDao.Filter(null, List.of(status), null, null, null, null, null,
                null, "submittedAt", false), 0, 100).items();
    }

    // --- credit approval ---
    private void creditApproval() {
        io.heading("Credit approval queue (APPROVED)");
        TablePrinter t = new TablePrinter(List.of("ID", "Number", "Customer", "Approved amount", "Reviewer", "Credit approved"),
                true, false, false, true, false, false);
        for (LoanApplication a : queue(ApplicationStatus.APPROVED)) {
            t.row(String.valueOf(a.getApplicationId()), a.getApplicationNumber(), a.getCustomerName(),
                    IndianCurrencyFormatter.rupees(a.getApprovedAmount()), a.getReviewerCode(),
                    a.isCreditApproved() ? io.green("yes, by " + a.getCreditApprovedBy()) : io.amber("pending"));
        }
        io.println(t.isEmpty() ? io.dim("Queue is empty.") : t.render());
        io.println(" 1 Submit credit approval (generates the Application Form)   2 Reject (reason)   0 Back");
        switch (io.readChoice("Choose: ", List.of("1", "2", "0"))) {
            case "1" -> attempt(() -> {
                LoanApplication a = pickApplication();
                String remarks = io.readOptional("Remarks (optional): ");
                if (io.confirm("Submit credit approval for " + a.getApplicationNumber() + "?")) {
                    var out = core.creditApprovalService().submit(a.getApplicationId(), remarks, user);
                    io.ok("Credit approved. Application Form: " + out.document().storagePath());
                }
            });
            case "2" -> attempt(() -> {
                LoanApplication a = pickApplication();
                String reason = io.readLine("Rejection reason (min 10 characters): ");
                io.ok(core.creditApprovalService().reject(a.getApplicationId(), reason, user).getApplicationNumber() + " rejected at credit approval");
            });
            default -> {
            }
        }
    }

    // --- disbursement ---
    private void disbursement() {
        io.heading("Disbursement");
        TablePrinter t = new TablePrinter(List.of("ID", "Number", "Customer", "Amount", "Credit approved by"), true, false, false, true, false);
        queue(ApplicationStatus.APPROVED).stream().filter(LoanApplication::isCreditApproved).forEach(a -> t.row(
                String.valueOf(a.getApplicationId()), a.getApplicationNumber(), a.getCustomerName(),
                IndianCurrencyFormatter.rupees(a.getApprovedAmount()), a.getCreditApprovedBy()));
        io.println(t.isEmpty() ? io.dim("Nothing is ready to disburse.") : t.render());
        io.println(" 1 Disburse   2 View receipt   3 Save receipt PDF   0 Back");
        switch (io.readChoice("Choose: ", List.of("1", "2", "3", "0"))) {
            case "1" -> attempt(() -> {
                LoanApplication a = pickApplication();
                io.println("Amount (locked to the approved amount): " + io.bold(IndianCurrencyFormatter.rupees(a.getApprovedAmount())));
                String last4 = a.getApplicationNumber().substring(a.getApplicationNumber().length() - 4);
                String typed = io.readLine("Type the last 4 digits of the application number to confirm: ");
                if (!typed.trim().equals(last4)) {
                    io.warn("Confirmation did not match; nothing was disbursed.");
                    return;
                }
                String ref = core.faultInjector().enabled() ? io.readOptional("Reference (blank = generate; demo only): ") : null;
                var out = core.disbursementService().disburse(a.getApplicationId(), new DisbursementService.DisburseRequest(null, ref),
                        "console-" + UUID.randomUUID(), user);
                printReceipt(core.disbursementService().receipt(out.application().getApplicationId()));
            });
            case "2" -> attempt(() -> printReceipt(core.disbursementService().receipt(pickApplication().getApplicationId())));
            case "3" -> attempt(() -> {
                LoanApplication a = pickApplication();
                Path file = core.props().exportsDir().resolve("receipt-" + a.getApplicationNumber().replace('/', '-') + ".pdf");
                try {
                    Files.createDirectories(file.getParent());
                    Files.write(file, core.disbursementService().receiptPdf(a.getApplicationId()));
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                io.ok("Saved " + file.toAbsolutePath());
            });
            default -> {
            }
        }
    }

    private void printReceipt(DisbursementService.Receipt r) {
        io.heading("Disbursement receipt");
        TablePrinter t = new TablePrinter(List.of("Field", "Value"));
        t.row("Application", r.applicationNumber()).row("Customer", r.customerName() + " (" + r.customerCode() + ")")
                .row("Amount", io.bold(IndianCurrencyFormatter.rupees(r.amount()))).row("Reference", r.reference())
                .row("Date / time", DT.format(r.disbursedAt()) + " IST").row("Branch", r.branchCode() + " " + r.branchName())
                .row("Disbursed by", r.disbursedBy());
        io.println(t.render());
    }

    // --- reports ---
    private void reports() {
        io.heading("Reports");
        List<ReportService.ReportInfo> list = core.reportService().list();
        for (int i = 0; i < list.size(); i++) {
            io.println(String.format(" %d %-36s %s", i + 1, list.get(i).code(), io.dim(list.get(i).title())));
        }
        int n = io.readInt("Report number (0 = back): ", 0, list.size());
        if (n == 0) {
            return;
        }
        ReportService.ReportInfo info = list.get(n - 1);
        Map<String, String> params = new LinkedHashMap<>();
        for (String p : info.parameters()) {
            if (p.equals("thresholdDays")) {
                continue;
            }
            String v = io.readOptional("  " + p + hint(p) + ": ");
            if (v != null) {
                params.put(p, v);
            }
        }
        attempt(() -> {
            ReportService.ReportOutput out = core.reportService().run(info.code(), params, null, null, 0, 200);
            List<String> headers = new ArrayList<>();
            boolean[] numeric = new boolean[out.columns().size()];
            for (int i = 0; i < out.columns().size(); i++) {
                headers.add(out.columns().get(i).name());
                numeric[i] = !out.columns().get(i).type().equals("text");
            }
            TablePrinter t = new TablePrinter(headers, numeric);
            for (Map<String, Object> row : out.rows()) {
                t.row(out.columns().stream().map(c -> cell(row.get(c.name()))).toArray(String[]::new));
            }
            if (!out.totals().isEmpty()) {
                String[] f = new String[headers.size()];
                for (int i = 0; i < f.length; i++) {
                    BigDecimal tot = out.totals().get(headers.get(i));
                    f[i] = i == 0 ? "TOTAL" : tot == null ? "" : headers.get(i).endsWith("_count") ? tot.toPlainString()
                            : IndianCurrencyFormatter.rupees(tot);
                }
                t.footer(f);
            }
            io.println(t.isEmpty() ? io.dim("No rows.") : t.render());
            io.println(io.dim(out.totalRows() + " row(s). SQL from sql/reports.sql, parameters: " + out.parameters()));
            if (io.confirm("Export CSV?")) {
                var exp = core.reportService().export(info.code(), params, null, null, "csv", user);
                Path file = core.props().exportsDir().resolve(exp.fileName());
                try {
                    Files.createDirectories(file.getParent());
                    Files.write(file, exp.bytes());
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                io.ok("Saved " + file.toAbsolutePath());
            }
        });
    }

    private static String hint(String p) {
        return switch (p) {
            case "product" -> " (PERSONAL/EDUCATION, blank = all)";
            case "status" -> " (e.g. UNDER_REVIEW, blank = all)";
            case "branch" -> " (e.g. BR001, blank = all)";
            case "from", "to", "asOf" -> " (yyyy-MM-dd, blank = default)";
            case "granularity" -> " (DAILY/MONTHLY/QUARTERLY)";
            default -> "";
        };
    }

    private static String cell(Object v) {
        if (v instanceof BigDecimal b) {
            return IndianCurrencyFormatter.format(b);
        }
        if (v instanceof java.time.LocalDateTime t) {
            return DT.format(t);
        }
        return v == null ? "" : v.toString();
    }

    // --- utilities ---
    private void utilities() {
        io.heading("Utilities");
        var ov = core.scheduler().status(UtilityName.OVERDUE_REVIEW);
        var cp = core.scheduler().status(UtilityName.CORE_DATA_PUSH);
        io.println("Overdue Review: " + ov.schedule() + ", next " + (ov.nextRun() == null ? "not scheduled" : DT.format(ov.nextRun())));
        io.println("CoreDataPush:   " + cp.schedule() + ", last cycle " + (cp.lastHeartbeat() == null ? "-" : DT.format(cp.lastHeartbeat())));
        io.println(" 1 Run Overdue Utility now   2 Run CoreDataPush now   3 View runs   4 View alerts   5 Reconciliation");
        io.println(" 6 Acknowledge alert   7 Core banking records (NG_CORE_BANKING)   8 Change utility schedule   0 Back");
        switch (io.readChoice("Choose: ", List.of("1", "2", "3", "4", "5", "6", "7", "8", "0"))) {
            case "1" -> attempt(() -> {
                requireRole(Role.ADMIN);
                UtilityRun r = core.scheduler().runOverdueNow(user.userCode());
                io.ok("Overdue Review " + r.result() + ": " + r.applicationsProcessed() + " pending, " + r.alertsCreated()
                        + " new alert(s), CSV " + r.filePath());
            });
            case "2" -> attempt(() -> {
                requireRole(Role.ADMIN);
                CoreDataPushUtility.CycleResult r = core.scheduler().runCorePushNow(user.userCode());
                io.ok("CoreDataPush: claimed " + r.claimed() + ", pushed " + r.pushed() + ", recovered " + r.recovered() + ", failed " + r.failed());
            });
            case "3" -> {
                TablePrinter t = new TablePrinter(List.of("Run", "Utility", "Trigger", "Started", "Result", "Processed", "Alerts", "By"),
                        true, false, false, false, false, true, true, false);
                List<UtilityRun> runs = new ArrayList<>(ov.recentRuns());
                runs.addAll(cp.recentRuns());
                runs.sort((x, y) -> y.startedAt().compareTo(x.startedAt()));
                runs.stream().limit(30).forEach(r -> t.row(String.valueOf(r.runId()), r.utilityName().name(), r.triggerType().name(),
                        DT.format(r.startedAt()), r.result().name(), String.valueOf(r.applicationsProcessed()), String.valueOf(r.alertsCreated()), r.triggeredBy()));
                io.println(t.isEmpty() ? io.dim("No runs yet.") : t.render());
            }
            case "4" -> {
                TablePrinter t = new TablePrinter(List.of("Alert", "Application", "Customer", "Type", "Date", "Details", "Acknowledged"));
                for (SystemAlert a : core.reconciliationService().alerts(100)) {
                    t.row(String.valueOf(a.alertId()), a.applicationNumber(), a.customerName(), a.alertType().name(),
                            ApplicationFormService.DATE.format(a.alertDate()), a.details(),
                            a.acknowledgedBy() == null ? io.amber("open") : a.acknowledgedBy());
                }
                io.println(t.isEmpty() ? io.dim("No alerts.") : t.render());
            }
            case "5" -> {
                ReconciliationReport r = core.reconciliationService().reconcile();
                TablePrinter t = new TablePrinter(List.of("Measure", "Value"), false, true);
                t.row("Disbursed or later", String.valueOf(r.disbursedOrLater())).row("Rows in NG_CORE_BANKING", String.valueOf(r.coreRows()))
                        .row("Pending push (in flight)", String.valueOf(r.pendingPush())).row("Missing (must be 0)", String.valueOf(r.missing()))
                        .row("Duplicates (must be 0)", String.valueOf(r.duplicates())).row("Amount mismatches", String.valueOf(r.amountMismatches()))
                        .row("Disbursed total", IndianCurrencyFormatter.rupees(r.disbursedTotal())).row("Core total", IndianCurrencyFormatter.rupees(r.coreTotal()))
                        .row("Stuck items", String.valueOf(r.stuck().size()));
                io.println(t.render());
                r.stuck().forEach(s -> io.warn(s.applicationNumber() + " attempts " + s.attempts() + ": " + s.lastError()));
                io.println(r.healthy() ? io.green("Reconciled: no missing records, no duplicates.") : io.red("Reconciliation needs attention."));
            }
            case "6" -> attempt(() -> {
                requireRole(Role.REVIEWER, Role.ADMIN);
                long id = io.readLong("Alert number: ");
                core.reconciliationService().acknowledgeAlert(id, user);
                io.ok("Alert " + id + " acknowledged by " + user.userCode());
            });
            case "7" -> attempt(this::coreBankingRecords);
            case "8" -> attempt(this::changeSchedule);
            default -> {
            }
        }
    }

    private void coreBankingRecords() {
        PageResult<CoreBankingRecord> page = core.reconciliationService().coreRecords(0, 50);
        TablePrinter t = new TablePrinter(List.of("Application", "Customer", "Approved", "Disbursed", "Date", "Reference", "Pushed at"),
                false, false, true, true, false, false, false);
        for (CoreBankingRecord r : page.items()) {
            t.row(r.applicationNumber(), r.customerName() + " (" + r.customerCode() + ")", IndianCurrencyFormatter.rupees(r.approvedAmount()),
                    IndianCurrencyFormatter.rupees(r.disbursedAmount()), ApplicationFormService.DATE.format(r.disbursedDate()),
                    r.disbursementReference(), DT.format(r.pushedAt()));
        }
        io.println(t.isEmpty() ? io.dim("No records pushed yet.") : t.render());
        io.println(io.dim("Showing " + page.items().size() + " of " + page.total() + " record(s)."));
    }

    private void changeSchedule() {
        var s = core.settingsService().schedule();
        io.println("Overdue Review runs daily at " + s.overdueRunTime() + " (threshold " + s.overdueThresholdDays()
                + " days); CoreDataPush every " + s.corePushIntervalSeconds() + " s.");
        if (!user.hasAnyRole(Role.ADMIN)) {
            io.println(io.dim("Only an administrator can change the schedule."));
            return;
        }
        String time = io.readOptional("Overdue Review time HH:mm [" + s.overdueRunTime() + "]: ");
        String interval = io.readOptional("CoreDataPush interval seconds, 5-3600 [" + s.corePushIntervalSeconds() + "]: ");
        int seconds;
        try {
            seconds = interval == null ? s.corePushIntervalSeconds() : Integer.parseInt(interval.trim());
        } catch (NumberFormatException e) {
            throw ValidationException.field("corePushIntervalSeconds", "Enter a whole number of seconds");
        }
        var updated = core.settingsService().updateSchedule(time == null ? s.overdueRunTime().toString() : time, seconds, user);
        io.ok("Schedule saved: Overdue Review " + updated.overdueRunTime() + ", CoreDataPush every "
                + updated.corePushIntervalSeconds() + " s (takes effect immediately).");
    }

    // --- settings ---
    private void settings() {
        io.heading("Settings");
        io.println(" 1 Set business date   2 Reset business date to today   3 View product config   4 Reload config");
        io.println(" 5 Edit product rules (new version)   6 Product rules history   0 Back");
        switch (io.readChoice("Choose: ", List.of("1", "2", "3", "4", "5", "6", "0"))) {
            case "1" -> attempt(() -> {
                LocalDate d = io.readDate("New business date (yyyy-MM-dd): ");
                var info = core.settingsService().setBusinessDate(d, user);
                io.ok("Business date is now " + info.businessDate() + " (override)");
            });
            case "2" -> attempt(() -> io.ok("Business date reset to " + core.settingsService().resetBusinessDate(user).businessDate()));
            case "3" -> {
                TablePrinter t = new TablePrinter(List.of("Product", "Ver", "Amount range", "Tenure", "Min income", "Rate", "Max FOIR", "Co-borrower", "Age"));
                core.productConfigService().currentAll().forEach((p, r) -> t.row(p.name(), "v" + r.versionNo(),
                        IndianCurrencyFormatter.rupees(r.minAmount()) + " - " + IndianCurrencyFormatter.rupees(r.maxAmount()),
                        r.minTenureMonths() + "-" + r.maxTenureMonths(), IndianCurrencyFormatter.rupees(r.minMonthlyIncome()),
                        r.annualInterestRate().stripTrailingZeros().toPlainString() + "%", r.maxFoirPercent().stripTrailingZeros().toPlainString() + "%",
                        r.coBorrowerAllowed() ? "allowed" : "not allowed", r.minAgeYears() + "-" + r.maxAgeYears()));
                io.println(t.render());
                io.println(io.dim("Change with option 5 (administrator; each change is a new audited version)."));
            }
            case "4" -> attempt(() -> {
                requireRole(Role.ADMIN);
                core.productConfigService().invalidate();
                core.clock().invalidate();
                io.ok("Configuration cache cleared; next read comes fresh from the database.");
            });
            case "5" -> attempt(this::editProductRules);
            case "6" -> attempt(this::productRulesHistory);
            default -> {
            }
        }
    }

    private void editProductRules() {
        requireRole(Role.ADMIN);
        Product p = io.readEnum("Product (PERSONAL / EDUCATION): ", Product.class);
        ProductRules r = core.productConfigService().current(p);
        io.println(io.dim("Current version v" + r.versionNo() + ". Press Enter to keep a value."));
        BigDecimal minAmount = moneyOr("Minimum amount", r.minAmount());
        BigDecimal maxAmount = moneyOr("Maximum amount", r.maxAmount());
        int minTenure = intOr("Minimum tenure months", r.minTenureMonths());
        int maxTenure = intOr("Maximum tenure months", r.maxTenureMonths());
        BigDecimal minIncome = moneyOr("Minimum monthly income", r.minMonthlyIncome());
        BigDecimal rate = decimalOr("Annual interest rate %", r.annualInterestRate());
        BigDecimal foir = decimalOr("Maximum FOIR %", r.maxFoirPercent());
        String cob = io.readOptional("Co-borrower allowed (Y/N) [" + (r.coBorrowerAllowed() ? "Y" : "N") + "]: ");
        boolean coBorrower = cob == null ? r.coBorrowerAllowed() : cob.trim().toUpperCase(Locale.ROOT).startsWith("Y");
        int minAge = intOr("Minimum age", r.minAgeYears());
        int maxAge = intOr("Maximum age", r.maxAgeYears());
        String reason = io.readRequired("Reason for the change (10+ characters, kept in the audit log): ");
        ProductRules saved = core.productConfigService().update(p, new ProductConfigService.RulesInput(minAmount, maxAmount,
                minTenure, maxTenure, minIncome, rate, foir, coBorrower, minAge, maxAge, reason), user);
        io.ok(p + " rules are now v" + saved.versionNo() + " (effective immediately for new submissions; "
                + "submitted applications keep the rules they were assessed with).");
    }

    private void productRulesHistory() {
        Product p = io.readEnum("Product (PERSONAL / EDUCATION): ", Product.class);
        TablePrinter t = new TablePrinter(List.of("Ver", "Effective from", "By", "Amount range", "Tenure", "Rate", "Max FOIR", "Reason"));
        for (ProductRules r : core.productConfigService().history(p)) {
            t.row("v" + r.versionNo(), DT.format(r.effectiveFrom()), r.changedBy(),
                    IndianCurrencyFormatter.rupees(r.minAmount()) + " - " + IndianCurrencyFormatter.rupees(r.maxAmount()),
                    r.minTenureMonths() + "-" + r.maxTenureMonths(), r.annualInterestRate().stripTrailingZeros().toPlainString() + "%",
                    r.maxFoirPercent().stripTrailingZeros().toPlainString() + "%", r.changeReason() == null ? "" : r.changeReason());
        }
        io.println(t.render());
    }

    private BigDecimal moneyOr(String label, BigDecimal current) {
        return io.read(label + " [" + IndianCurrencyFormatter.rupees(current) + "]: ",
                s -> s.isBlank() ? current : ApplicationService.parseMoney("amount", s, false));
    }

    private BigDecimal decimalOr(String label, BigDecimal current) {
        return io.read(label + " [" + current.stripTrailingZeros().toPlainString() + "]: ",
                s -> s.isBlank() ? current : new BigDecimal(s.trim()));
    }

    private int intOr(String label, int current) {
        return io.read(label + " [" + current + "]: ", s -> s.isBlank() ? current : Integer.parseInt(s.trim()));
    }

    // --- dashboard ---
    private void dashboard() {
        DashboardService.Dashboard d = core.dashboardService().load();
        io.heading("Dashboard  |  business date " + ApplicationFormService.DATE.format(d.businessDate()));
        TablePrinter t = new TablePrinter(List.of("Stage", "Applications", "Amount"), false, true, true);
        for (var s : d.pipeline()) {
            t.row(s.status(), String.valueOf(s.count()), IndianCurrencyFormatter.rupees(s.amount()));
        }
        io.println(t.render());
        d.attention().forEach((name, items) -> {
            if (!items.isEmpty()) {
                io.println(io.amber("Needs attention - " + name + ": " + items.size()));
                items.stream().limit(5).forEach(i -> io.println("   " + i.applicationNumber() + "  " + i.customerName() + "  "
                        + IndianCurrencyFormatter.rupees(i.amount()) + "  " + i.status() + "  " + i.daysWaiting() + " day(s)"
                        + (i.note() == null ? "" : "  " + i.note())));
            }
        });
        if (!d.activity().isEmpty()) {
            io.heading("Recent activity");
            TablePrinter a = new TablePrinter(List.of("When", "Application", "Customer", "Action", "By"));
            d.activity().stream().limit(10).forEach(r -> a.row(DT.format(r.history().performedAt()), r.applicationNumber(),
                    r.customerName(), r.history().action().name(), r.history().performedBy()));
            io.println(a.render());
        }
    }

    // --- admin ---
    private void administration() {
        io.heading("Administration");
        io.println(" 1 List users   2 Create user   3 Edit user (roles / branch / active)   4 Reset password   5 Audit log   0 Back");
        AdminConsole admin = new AdminConsole(core, io);
        switch (io.readChoice("Choose: ", List.of("1", "2", "3", "4", "5", "0"))) {
            case "1" -> attempt(() -> admin.listUsers(user));
            case "2" -> attempt(() -> admin.createUser(user));
            case "3" -> attempt(() -> admin.editUser(user));
            case "4" -> attempt(() -> admin.resetPassword(user));
            case "5" -> attempt(() -> admin.auditLog(user));
            default -> {
            }
        }
    }

    // --- change password ---
    private void changeOwnPassword() {
        String current = io.readPassword("Current password: ");
        String next = io.readPassword("New password (10+ chars, upper, lower, digit, symbol): ");
        String again = io.readPassword("Repeat new password: ");
        if (!next.equals(again)) {
            io.error("Passwords do not match; nothing changed.");
            return;
        }
        core.userService().changePassword(user.userCode(), current, next, user);
        // version changed after password change, keep session valid
        session = new ConsoleSession(user, core.userService().find(user.userCode()).version(), session.authenticatedAt());
        io.ok("Password changed.");
    }

    // --- demo ---
    private void demo() {
        io.heading("Demo");
        io.println(" 1 Controlled rollback test (fault injection)   2 Verification scenarios runner   0 Back");
        switch (io.readChoice("Choose: ", List.of("1", "2", "0"))) {
            case "1" -> attempt(this::rollbackDemo);
            case "2" -> attempt(this::verification);
            default -> {
            }
        }
    }

    private void rollbackDemo() {
        if (!core.faultInjector().enabled()) {
            io.error("Fault injection is only available in the demo profile (LOS_PROFILE=demo).");
            return;
        }
        requireRole(Role.DISBURSEMENT_OFFICER);
        LoanApplication a = pickApplication();
        long before = core.applicationService().history(a.getApplicationId()).size();
        core.faultInjector().arm(FaultInjector.Point.DISBURSEMENT);
        core.auditService().record(AuditService.FAULT_INJECTION, user, "fault/DISBURSEMENT",
                "Armed from the console rollback demo for " + a.getApplicationNumber(), true);
        io.println("Fault armed: the next disbursement throws after inserting the disbursement row, before commit.");
        try {
            core.disbursementService().disburse(a.getApplicationId(), null, null, user);
            io.warn("Disbursement unexpectedly succeeded.");
        } catch (LosException e) {
            io.println(io.red("Failure: ") + e.getMessage());
        } finally {
            core.faultInjector().disarm();
        }
        LoanApplication after = core.applicationService().get(a.getApplicationId());
        io.println("Status now: " + io.status(after.getStatus()) + "   disbursement row present: "
                + core.disbursementService().findByApplication(a.getApplicationId()).isPresent()
                + "   history rows: " + core.applicationService().history(a.getApplicationId()).size() + " (was " + before + ")");
        io.ok("Nothing was persisted. Run Disbursement again to see the retry succeed.");
    }

    private void verification() {
        requireRole(Role.ADMIN);
        io.println("Running all scenarios against the isolated schema (los_verify). Live data is not touched...");
        VerificationRunner runner = new VerificationRunner(core.props(), core.props().exportsDir().resolve("verification"));
        var results = runner.run(null);
        TablePrinter t = new TablePrinter(List.of("ID", "Scenario", "Result", "ms"), false, false, false, true);
        results.forEach(r -> t.row(r.id(), r.title(), r.passed() ? io.green("PASS") : io.red("FAIL"), String.valueOf(r.durationMs())));
        io.println(t.render());
        Path evidence = VerificationRunner.writeEvidence(results, Path.of("docs", "evidence"), core.clock().systemNow(), core.props().brandName());
        io.ok(results.stream().filter(VerificationRunner.ScenarioResult::passed).count() + " / " + results.size()
                + " passed. Evidence: " + evidence.toAbsolutePath());
    }
}
