package com.sanchay.los;

import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.Product;
import com.sanchay.los.model.RejectionStage;
import com.sanchay.los.model.exception.AuthorizationException;
import com.sanchay.los.model.exception.BusinessRuleException;
import com.sanchay.los.model.exception.DuplicateResourceException;
import com.sanchay.los.model.exception.FaultInjectedException;
import com.sanchay.los.model.exception.InvalidStateTransitionException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.model.input.ApplicationInput;
import com.sanchay.los.service.ApplicationService;
import com.sanchay.los.service.DisbursementService;
import com.sanchay.los.service.FaultInjector;
import com.sanchay.los.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The mandatory demonstration scenarios, end to end through the services and a real MySQL database. */
class ScenarioIntegrationTest extends IntegrationTestBase {

    private ApplicationService.SubmissionOutcome submitPersonal(String amount, int tenure, String income) {
        return submit(draft(customer(), Product.PERSONAL, amount, tenure, income, "0"));
    }

    // 1
    @Test
    @DisplayName("S1 product boundaries: inclusive limits pass, outside fail with a specific rule message")
    void s01_productBoundaries() {
        assertThat(submitPersonal("49999.99", 12, "100000").result().violations()).extracting("ruleCode").containsExactly("AMOUNT_RANGE");
        assertThat(submitPersonal("50000", 12, "100000").application().getStatus()).isEqualTo(ApplicationStatus.UNDER_REVIEW);
        assertThat(submitPersonal("500000", 60, "100000").application().getStatus()).isEqualTo(ApplicationStatus.UNDER_REVIEW);
        assertThat(submitPersonal("500000.01", 60, "100000").result().violations()).extracting("ruleCode").containsExactly("AMOUNT_RANGE");
        assertThat(submitPersonal("100000", 11, "100000").result().violations()).extracting("ruleCode").containsExactly("TENURE_RANGE");
        assertThat(submitPersonal("100000", 61, "100000").result().violations()).extracting("ruleCode").containsExactly("TENURE_RANGE");
        assertThat(submitPersonal("100000", 12, "19999.99").result().violations()).extracting("ruleCode").contains("MIN_INCOME");
        assertThat(submitPersonal("60000", 60, "20000").application().getStatus()).isEqualTo(ApplicationStatus.UNDER_REVIEW);

        var edu = submit(draft(customer(), Product.EDUCATION, "99999.99", 84, "100000", "0"));
        assertThat(edu.result().violations()).extracting("ruleCode").containsExactly("AMOUNT_RANGE");
        assertThat(edu.result().violations().get(0).message()).contains("outside the EDUCATION range");
        assertThat(submit(draft(customer(), Product.EDUCATION, "1000000", 84, "100000", "0")).result().eligible()).isTrue();
        assertThat(submit(draft(customer(), Product.EDUCATION, "1000000.01", 84, "100000", "0")).result().eligible()).isFalse();
        assertThat(submit(draft(customer(), Product.EDUCATION, "100000", 85, "100000", "0")).result().violations())
                .extracting("ruleCode").containsExactly("TENURE_RANGE");
        assertThat(submit(draft(customer(), Product.EDUCATION, "100000", 84, "14999.99", "0")).result().violations())
                .extracting("ruleCode").containsExactly("MIN_INCOME");
        assertThat(submit(draft(customer(), Product.EDUCATION, "100000", 84, "15000", "0")).result().eligible()).isTrue();
    }

    // 2
    @Test
    @DisplayName("S2 ages 20 / 21 / 60 / 61 relative to the business date, future DOB rejected")
    void s02_ages() {
        record Case(LocalDate dob, boolean eligible) {
        }
        for (Case c : new Case[]{new Case(LocalDate.of(2005, 11, 27), false), new Case(LocalDate.of(2005, 11, 26), true),
                new Case(LocalDate.of(1966, 11, 27), true), new Case(LocalDate.of(1965, 11, 26), false)}) {
            var out = submit(eligibleDraft(customer("Age Case", c.dob())));
            assertThat(out.result().eligible()).as("dob " + c.dob()).isEqualTo(c.eligible());
            if (!c.eligible()) {
                assertThat(out.result().violations()).extracting("ruleCode").containsExactly("AGE_RANGE");
            }
        }
        assertThatThrownBy(() -> customer("Future Born", TODAY.plusDays(1))).isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).fieldErrors()).containsKey("dateOfBirth"));
        assertThatThrownBy(() -> customer("Born Today", TODAY)).isInstanceOf(ValidationException.class);
    }

    // 3
    @Nested
    class S03Duplicates {
        @Test
        @DisplayName("S3 duplicate mobile with an active application gives an explicit, linkable 409")
        void duplicateMobileWithActiveApplication() {
            Customer aarav = customer("Aarav Sharma", LocalDate.of(1990, 5, 14));
            LoanApplication a = eligibleDraft(aarav);
            submit(a);
            assertThatThrownBy(() -> core.customerService().create(customerInput("Someone Else", LocalDate.of(1991, 1, 1),
                    aarav.getMobile()), lo))
                    .isInstanceOf(DuplicateResourceException.class)
                    .hasMessageContaining("already belongs to customer " + aarav.getCustomerCode() + " (Aarav Sharma)")
                    .hasMessageContaining("active PERSONAL application " + a.getApplicationNumber())
                    .satisfies(e -> assertThat(((DuplicateResourceException) e).details())
                            .containsEntry("customerCode", aarav.getCustomerCode()).containsKey("activeApplications"));
        }

        @Test
        @DisplayName("S3 second active application for the same customer and product is blocked (service and DB)")
        void secondActiveApplicationBlocked() {
            Customer c = customer();
            LoanApplication first = eligibleDraft(c);
            assertThatThrownBy(() -> eligibleDraft(c)).isInstanceOf(DuplicateResourceException.class)
                    .hasMessageContaining("already has an active PERSONAL application " + first.getApplicationNumber());
            // the generated active_key column blocks it even if the service check is bypassed
            assertThatThrownBy(() -> exec("""
                    INSERT INTO loan_application (application_number, customer_id, product, branch_code, branch_name,
                      requested_amount, tenure_months, monthly_income, status, created_at, created_by)
                    VALUES ('PL/BR001/2026/999999', ?, 'PERSONAL', 'BR001', 'x', 100000, 12, 30000, 'DRAFT', NOW(), 'X')
                    """, c.getCustomerId())).hasMessageContaining("uk_application_active");
            // a different product is fine
            assertThat(draft(c, Product.EDUCATION, "200000", 24, "50000", "0").getStatus()).isEqualTo(ApplicationStatus.DRAFT);
        }

        @Test
        @DisplayName("S3 a new application is allowed after REJECTED and after DISBURSED")
        void newApplicationAfterRejectedOrDisbursed() {
            Customer c = customer();
            LoanApplication rejected = draft(c, Product.PERSONAL, "40000", 12, "30000", "0");
            assertThat(submit(rejected).application().getStatus()).isEqualTo(ApplicationStatus.REJECTED);
            LoanApplication second = eligibleDraft(c);
            submit(second);
            core.reviewService().approve(second.getApplicationId(), null, rv);
            core.creditApprovalService().submit(second.getApplicationId(), null, co);
            assertThatThrownBy(() -> eligibleDraft(c)).isInstanceOf(DuplicateResourceException.class);
            core.disbursementService().disburse(second.getApplicationId(), null, null, dO);
            assertThat(eligibleDraft(c).getStatus()).isEqualTo(ApplicationStatus.DRAFT);
        }
    }

    // 4, 5
    @Test
    @DisplayName("S4 / S5 worked EMI example and FOIR boundary at full precision")
    void s04_s05_emiAndFoir() {
        var pass = submit(draft(customer(), Product.PERSONAL, "100000", 12, "30000", "6115.12"));
        assertThat(pass.application().getProposedEmi()).isEqualByComparingTo("8884.88");
        assertThat(pass.application().getFoirPercentage()).isEqualByComparingTo("50.0000");
        assertThat(pass.application().getStatus()).isEqualTo(ApplicationStatus.UNDER_REVIEW);

        var justAbove = submit(draft(customer(), Product.PERSONAL, "100000", 12, "30000", "6115.13"));
        assertThat(justAbove.application().getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(justAbove.result().violations()).singleElement()
                .satisfies(v -> assertThat(v.actual()).isEqualTo("50.0000333%"));

        var fiftyPointZeroOne = submit(draft(customer(), Product.PERSONAL, "100000", 12, "30000", "6118.12"));
        assertThat(fiftyPointZeroOne.result().violations()).singleElement().satisfies(v -> assertThat(v.actual()).isEqualTo("50.01%"));

        var ok = submit(draft(customer(), Product.PERSONAL, "100000", 12, "30000", "5000"));
        assertThat(ok.application().getFoirPercentage()).isEqualByComparingTo("46.2829");
        var bad = submit(draft(customer(), Product.PERSONAL, "100000", 12, "30000", "7000"));
        assertThat(bad.application().getFoirPercentage()).isEqualByComparingTo("52.9496");
        assertThat(bad.application().getRejectionStage()).isEqualTo(RejectionStage.SUBMISSION);
    }

    // 6
    @Test
    @DisplayName("S6 invalid transitions are rejected with InvalidStateTransitionException")
    void s06_invalidTransitions() {
        Customer c = customer();
        LoanApplication a = eligibleDraft(c);
        // DRAFT -> APPROVED (reviewing a draft)
        assertThatThrownBy(() -> core.reviewService().approve(a.getApplicationId(), null, rv))
                .isInstanceOf(InvalidStateTransitionException.class);
        // DRAFT -> DISBURSED
        assertThatThrownBy(() -> disburse(a)).isInstanceOf(InvalidStateTransitionException.class);
        submit(a);
        // edit after submit
        assertThatThrownBy(() -> core.applicationService().updateDraft(a.getApplicationId(),
                input(c.getCustomerId(), Product.PERSONAL, "120000", 12, "30000", "0"), 1, lo))
                .isInstanceOf(InvalidStateTransitionException.class).hasMessageContaining("only DRAFT");
        // UNDER_REVIEW -> DISBURSED
        assertThatThrownBy(() -> disburse(a)).isInstanceOf(InvalidStateTransitionException.class);
        // UNDER_REVIEW -> submit again
        assertThatThrownBy(() -> submit(a)).isInstanceOf(InvalidStateTransitionException.class);
        // REJECTED -> anything
        LoanApplication r = draft(customer(), Product.PERSONAL, "10000", 12, "30000", "0");
        submit(r);
        assertThatThrownBy(() -> core.reviewService().approve(r.getApplicationId(), null, rv)).isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> core.reviewService().reject(r.getApplicationId(), "a valid long reason", rv)).isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> submit(r)).isInstanceOf(InvalidStateTransitionException.class);
        // human DISBURSED -> EXIT
        LoanApplication d = creditApproved(customer());
        disburse(d);
        assertThatThrownBy(() -> ApplicationStatus.DISBURSED.assertTransition(ApplicationStatus.EXIT, dO.userCode()))
                .isInstanceOf(InvalidStateTransitionException.class);
        assertThatThrownBy(() -> ApplicationStatus.DISBURSED.assertTransition(ApplicationStatus.CORE_BANKING_PUSH, admin.userCode()))
                .isInstanceOf(InvalidStateTransitionException.class);
        assertThat(reload(a).getStatus()).isEqualTo(ApplicationStatus.UNDER_REVIEW);
    }

    // 7
    @Test
    @DisplayName("S7 credit approval generates the Application Form PDF and links it")
    void s07_applicationForm() throws Exception {
        LoanApplication a = eligibleDraft(customer("Form Person", LocalDate.of(1988, 3, 3)));
        submit(a);
        core.reviewService().approve(a.getApplicationId(), "ok", rv);
        var out = core.creditApprovalService().submit(a.getApplicationId(), "Income verified", co);
        Path pdf = Path.of(out.document().storagePath());
        assertThat(Files.exists(pdf)).isTrue();
        byte[] bytes = Files.readAllBytes(pdf);
        assertThat(new String(bytes, 0, 5)).isEqualTo("%PDF-");
        assertThat(out.document().sizeBytes()).isEqualTo(bytes.length);
        assertThat(count("SELECT COUNT(*) FROM application_document WHERE application_id = ?", a.getApplicationId())).isEqualTo(1);
        assertThat(reload(a).getCreditApprovedBy()).isEqualTo("CO.TEST");
        assertThat(core.creditApprovalService().applicationForm(a.getApplicationId())).isEqualTo(bytes);
        try (var stream = Files.list(pdf.getParent())) {
            assertThat(stream.filter(p -> p.getFileName().toString().startsWith(".tmp-"))).isEmpty();
        }
        // a missing file is regenerated from the database
        Files.delete(pdf);
        assertThat(new String(core.creditApprovalService().applicationForm(a.getApplicationId()), 0, 5)).isEqualTo("%PDF-");
        // second credit approval is refused
        assertThatThrownBy(() -> core.creditApprovalService().submit(a.getApplicationId(), null, co))
                .isInstanceOf(BusinessRuleException.class);
    }

    // 8
    @Test
    @DisplayName("S8 duplicate reference, repeated disbursement, non-APPROVED: all rejected, exactly one row")
    void s08_disbursementGuards() {
        LoanApplication a = creditApproved(customer());
        var first = core.disbursementService().disburse(a.getApplicationId(),
                new DisbursementService.DisburseRequest(null, "DSB-DEMO-DUPLICATE-01"), null, dO);
        assertThat(first.application().getStatus()).isEqualTo(ApplicationStatus.DISBURSED);

        LoanApplication b = creditApproved(customer());
        assertThatThrownBy(() -> core.disbursementService().disburse(b.getApplicationId(),
                new DisbursementService.DisburseRequest(null, "DSB-DEMO-DUPLICATE-01"), null, dO))
                .isInstanceOf(DuplicateResourceException.class).hasMessageContaining("already used");
        assertThat(reload(b).getStatus()).isEqualTo(ApplicationStatus.APPROVED);

        assertThatThrownBy(() -> disburse(a)).isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("already disbursed");
        assertThat(count("SELECT COUNT(*) FROM disbursement WHERE application_id = ?", a.getApplicationId())).isEqualTo(1);

        LoanApplication notApproved = eligibleDraft(customer());
        submit(notApproved);
        assertThatThrownBy(() -> disburse(notApproved)).isInstanceOf(InvalidStateTransitionException.class)
                .hasMessageContaining("only allowed for credit-approved applications in status APPROVED");

        // APPROVED but credit approval not submitted
        LoanApplication pending = eligibleDraft(customer());
        submit(pending);
        core.reviewService().approve(pending.getApplicationId(), null, rv);
        assertThatThrownBy(() -> disburse(pending)).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Credit approval not completed");

        // amount must equal the approved amount
        assertThatThrownBy(() -> core.disbursementService().disburse(b.getApplicationId(),
                new DisbursementService.DisburseRequest(new BigDecimal("99999.99"), null), null, dO))
                .isInstanceOf(ValidationException.class);
    }

    // 9
    @Test
    @DisplayName("S9 controlled failure after the first insert rolls everything back; retry succeeds")
    void s09_rollback() {
        LoanApplication a = creditApproved(customer());
        long historyBefore = count("SELECT COUNT(*) FROM application_history WHERE application_id = ?", a.getApplicationId());
        core.faultInjector().arm(FaultInjector.Point.DISBURSEMENT);
        assertThatThrownBy(() -> disburse(a)).isInstanceOf(FaultInjectedException.class);
        assertThat(reload(a).getStatus()).isEqualTo(ApplicationStatus.APPROVED);
        assertThat(count("SELECT COUNT(*) FROM disbursement WHERE application_id = ?", a.getApplicationId())).isZero();
        assertThat(count("SELECT COUNT(*) FROM application_history WHERE application_id = ?", a.getApplicationId())).isEqualTo(historyBefore);
        assertThat(disburse(a).application().getStatus()).isEqualTo(ApplicationStatus.DISBURSED);

        LoanApplication s = eligibleDraft(customer());
        core.faultInjector().arm(FaultInjector.Point.SUBMISSION);
        assertThatThrownBy(() -> submit(s)).isInstanceOf(FaultInjectedException.class);
        LoanApplication after = reload(s);
        assertThat(after.getStatus()).isEqualTo(ApplicationStatus.DRAFT);
        assertThat(after.getProposedEmi()).isNull();
        assertThat(count("SELECT COUNT(*) FROM application_history WHERE application_id = ? AND action = 'SUBMIT'", s.getApplicationId())).isZero();
        assertThat(submit(s).application().getStatus()).isEqualTo(ApplicationStatus.UNDER_REVIEW);
    }

    // extras from the assignment
    @Test
    @DisplayName("Missing rejection reason gives a 400 validation error and leaves the status unchanged")
    void missingRejectionReason() {
        LoanApplication a = eligibleDraft(customer());
        submit(a);
        for (String reason : new String[]{null, "", "   ", "too short"}) {
            assertThatThrownBy(() -> core.reviewService().reject(a.getApplicationId(), reason, rv))
                    .isInstanceOf(ValidationException.class)
                    .satisfies(e -> assertThat(((ValidationException) e).fieldErrors()).containsKey("reason"));
        }
        assertThat(reload(a).getStatus()).isEqualTo(ApplicationStatus.UNDER_REVIEW);
        LoanApplication r = core.reviewService().reject(a.getApplicationId(), "  Income documents are inconsistent  ", rv);
        assertThat(r.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(r.getDecisionReason()).isEqualTo("Income documents are inconsistent");
        assertThat(r.getRejectionStage()).isEqualTo(RejectionStage.UNDER_REVIEW);
    }

    @Test
    @DisplayName("EDUCATION with a co-borrower is ineligible")
    void educationCoBorrower() {
        Customer c = customer();
        LoanApplication a = core.applicationService().createDraft(new ApplicationInput(c.getCustomerId(), Product.EDUCATION,
                "BR002", new BigDecimal("300000"), 60, new BigDecimal("50000"), BigDecimal.ZERO, "Subrata Banerjee", "FATHER"), lo);
        var out = submit(a);
        assertThat(out.application().getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(out.result().violations()).singleElement()
                .satisfies(v -> assertThat(v.message()).isEqualTo("Co-borrower not allowed for EDUCATION"));
    }

    @Test
    @DisplayName("Credit officer can reject at CREDIT APPROVAL with a reason")
    void creditRejection() {
        LoanApplication a = eligibleDraft(customer());
        submit(a);
        core.reviewService().approve(a.getApplicationId(), null, rv);
        assertThatThrownBy(() -> core.creditApprovalService().reject(a.getApplicationId(), "no", co)).isInstanceOf(ValidationException.class);
        LoanApplication r = core.creditApprovalService().reject(a.getApplicationId(), "Collateral valuation below policy", co);
        assertThat(r.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
        assertThat(r.getRejectionStage()).isEqualTo(RejectionStage.CREDIT_APPROVAL);
        assertThat(core.applicationService().history(a.getApplicationId())).extracting("action").last().hasToString("CREDIT_REJECT");
    }

    @Test
    @DisplayName("Maker-checker: maker cannot review, reviewer cannot credit-approve")
    void makerChecker() {
        LoanApplication a = eligibleDraft(customer());
        submit(a);
        var makerAsReviewer = ctx(lo.userCode(), com.sanchay.los.model.Role.REVIEWER);
        assertThatThrownBy(() -> core.reviewService().approve(a.getApplicationId(), null, makerAsReviewer))
                .isInstanceOf(AuthorizationException.class).hasMessageContaining("Maker-checker");
        core.reviewService().approve(a.getApplicationId(), null, rv);
        var reviewerAsCredit = ctx(rv.userCode(), com.sanchay.los.model.Role.CREDIT_OFFICER);
        assertThatThrownBy(() -> core.creditApprovalService().submit(a.getApplicationId(), null, reviewerAsCredit))
                .isInstanceOf(AuthorizationException.class);
        assertThatThrownBy(() -> core.reviewService().approve(a.getApplicationId(), null, lo))
                .isInstanceOf(AuthorizationException.class).hasMessageContaining("requires the role");
    }

    @Test
    @DisplayName("Approval keeps the requested amount; full history is written for every action")
    void historyTrail() {
        LoanApplication a = creditApproved(customer());
        disburse(a);
        LoanApplication after = reload(a);
        assertThat(after.getApprovedAmount()).isEqualByComparingTo(after.getRequestedAmount());
        assertThat(core.applicationService().history(a.getApplicationId())).extracting("action").map(Object::toString)
                .containsExactly("CREATE", "SUBMIT", "REVIEW_APPROVE", "CREDIT_APPROVE", "DISBURSE");
        assertThat(after.getRuleSnapshotJson()).contains("versionNo").contains("8884.88");
    }

    @Test
    @DisplayName("Rules are snapshotted: a config change after submission does not alter the assessment")
    void snapshotIsolation() {
        LoanApplication a = eligibleDraft(customer());
        submit(a);
        var rules = core.productConfigService().current(Product.PERSONAL);
        core.productConfigService().update(Product.PERSONAL, new com.sanchay.los.service.ProductConfigService.RulesInput(
                rules.minAmount(), rules.maxAmount(), rules.minTenureMonths(), rules.maxTenureMonths(),
                rules.minMonthlyIncome(), new BigDecimal("15.5"), rules.maxFoirPercent(), true, 21, 60,
                "Rate revision for the quarter"), admin);
        assertThat(core.productConfigService().current(Product.PERSONAL).annualInterestRate()).isEqualByComparingTo("15.5");
        LoanApplication after = reload(a);
        assertThat(after.getAnnualInterestRate()).isEqualByComparingTo("12");
        assertThat(after.getProposedEmi()).isEqualByComparingTo("8884.88");
        LoanApplication b = eligibleDraft(customer());
        assertThat(submit(b).application().getAnnualInterestRate()).isEqualByComparingTo("15.5");
        assertThat(count("SELECT COUNT(*) FROM audit_log WHERE event_type = 'CONFIG_CHANGE'")).isEqualTo(1);
    }

    @Test
    @DisplayName("Tenure and amount text parsing rejects 12.5, 12a and negatives")
    void strictParsing() {
        assertThatThrownBy(() -> ApplicationService.parseTenure("12.5")).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> ApplicationService.parseTenure("12a")).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> ApplicationService.parseTenure("-12")).isInstanceOf(ValidationException.class);
        assertThat(ApplicationService.parseTenure(" 36 ")).isEqualTo(36);
        assertThat(ApplicationService.parseMoney("amount", "1,50,000.50", false)).isEqualByComparingTo("150000.50");
        assertThatThrownBy(() -> ApplicationService.parseMoney("amount", "1.005", false)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> core.applicationService().createDraft(new ApplicationInput(customer().getCustomerId(),
                Product.PERSONAL, "BR001", new BigDecimal("100000"), 12, BigDecimal.ZERO, new BigDecimal("-1"), null, null), lo))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).fieldErrors()).containsKeys("monthlyIncome", "existingMonthlyObligations"));
    }
}
