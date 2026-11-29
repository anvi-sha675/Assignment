package com.sanchay.los.service;

import com.sanchay.los.model.ApplicationHistory;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.Disbursement;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.RuleCheck;
import com.sanchay.los.utility.IndianCurrencyFormatter;
import com.sanchay.los.utility.PdfWriter;
import com.sanchay.los.utility.PiiMasker;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Renders the Application Form (generated on credit approval) and the disbursement receipt as PDF.
 * Rendering is pure: same inputs give the same document, so a missing file can be regenerated.
 */
public class ApplicationFormService {
    public static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);
    public static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH);

    private final String brand;

    public ApplicationFormService(String brand) {
        this.brand = brand;
    }

    public byte[] renderApplicationForm(LoanApplication a, Customer cu, List<RuleCheck> checks,
                                        List<ApplicationHistory> history, String creditOfficer, LocalDateTime creditApprovedAt) {
        PdfWriter pdf = new PdfWriter("Loan Application Form", "Application No. " + a.getApplicationNumber()
                + "\nGenerated " + DATE_TIME.format(creditApprovedAt) + " IST\nBranch " + a.getBranchCode() + " - "
                + a.getBranchName(), brand);

        Map<String, String> applicant = new LinkedHashMap<>();
        applicant.put("Customer ID#", cu.getCustomerCode());
        applicant.put("Full name", cu.getFullName());
        applicant.put("Date of birth", DATE.format(cu.getDateOfBirth()));
        applicant.put("Age at submission", a.getSubmittedAt() == null ? "-" : cu.ageOn(a.getSubmittedAt().toLocalDate()) + " years");
        applicant.put("Mobile#", PiiMasker.mobile(cu.getMobile()));
        applicant.put("Email", cu.getEmail() == null ? "-" : PiiMasker.email(cu.getEmail()));
        applicant.put("Address", cu.formattedAddress());
        applicant.put("PAN#", PiiMasker.pan(cu.getPan()));
        applicant.put("Aadhaar#", PiiMasker.aadhaarFromLast4(cu.getAadhaarLast4()));
        applicant.put("KYC status", cu.getKycStatus().name());
        pdf.section("1. Applicant", applicant);

        Map<String, String> loan = new LinkedHashMap<>();
        loan.put("Application No.#", a.getApplicationNumber());
        loan.put("Product", a.getProduct().displayName());
        loan.put("Requested amount#", IndianCurrencyFormatter.inr(a.getRequestedAmount()));
        loan.put("Tenure", a.getTenureMonths() + " months");
        loan.put("Monthly net income#", IndianCurrencyFormatter.inr(a.getMonthlyIncome()));
        loan.put("Existing obligations#", IndianCurrencyFormatter.inr(a.getExistingMonthlyObligations()));
        loan.put("Co-borrower", a.hasCoBorrower() ? a.getCoBorrowerName() + " (" + a.getCoBorrowerRelation() + ")" : "None");
        loan.put("Branch", a.getBranchCode() + " - " + a.getBranchName());
        pdf.section("2. Loan request", loan);

        Map<String, String> assessment = new LinkedHashMap<>();
        assessment.put("Interest rate (p.a.)", a.getAnnualInterestRate().stripTrailingZeros().toPlainString() + "%");
        assessment.put("Proposed EMI#", IndianCurrencyFormatter.inr(a.getProposedEmi()));
        assessment.put("FOIR", IndianCurrencyFormatter.percent(a.getFoirPercentage()));
        assessment.put("Eligibility", Boolean.TRUE.equals(a.getEligible()) ? "Eligible" : "Not eligible");
        assessment.put("Submitted", a.getSubmittedAt() == null ? "-" : DATE_TIME.format(a.getSubmittedAt()));
        assessment.put("Submitted by", a.getSubmittedBy());
        pdf.section("3. Eligibility assessment", assessment);

        List<List<String>> rows = new ArrayList<>();
        for (RuleCheck c : checks) {
            rows.add(List.of(c.label(), c.expected(), c.actual(), c.passed() ? "PASS" : "FAIL"));
        }
        if (!rows.isEmpty()) {
            pdf.table("Rules applied (snapshot at submission)", List.of("Rule", "Required", "Actual", "Result"), rows, List.of());
        }

        Map<String, String> approval = new LinkedHashMap<>();
        approval.put("Reviewer", a.getReviewerCode());
        approval.put("Review decision", a.getDecidedAt() == null ? "-" : "Approved on " + DATE_TIME.format(a.getDecidedAt()));
        approval.put("Approved amount#", IndianCurrencyFormatter.inr(a.getApprovedAmount()));
        approval.put("Approved tenure", a.getTenureMonths() + " months");
        approval.put("Credit officer", creditOfficer);
        approval.put("Credit approval", DATE_TIME.format(creditApprovedAt));
        approval.put("Reviewer remarks", a.getDecisionReason() == null ? "-" : a.getDecisionReason());
        pdf.section("4. Approval", approval);
        pdf.callout("CREDIT APPROVED for " + IndianCurrencyFormatter.inr(a.getApprovedAmount()) + " over "
                + a.getTenureMonths() + " months at " + a.getAnnualInterestRate().stripTrailingZeros().toPlainString()
                + "% p.a. (EMI " + IndianCurrencyFormatter.inr(a.getProposedEmi()) + ")", PdfWriter.FOREST);

        List<List<String>> trail = new ArrayList<>();
        for (ApplicationHistory h : history) {
            trail.add(List.of(DATE_TIME.format(h.performedAt()), h.action().name(),
                    (h.oldStatus() == null ? "-" : h.oldStatus().name()) + " > " + h.newStatus().name(), h.performedBy()));
        }
        pdf.table("Audit trail", List.of("When (IST)", "Action", "Status", "By"), trail, List.of());
        pdf.signatures(List.of("Loan officer: " + a.getCreatedBy(), "Reviewer: " + a.getReviewerCode(),
                "Credit officer: " + creditOfficer));
        pdf.note("Personal identifiers are masked. This document was generated by " + brand
                + " at credit approval and is stored against the application.");
        return pdf.finish();
    }

    public byte[] renderReceipt(LoanApplication a, Customer cu, Disbursement d) {
        PdfWriter pdf = new PdfWriter("Disbursement Receipt", "Reference " + d.reference() + "\n"
                + DATE_TIME.format(d.disbursedAt()) + " IST", brand);
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Reference#", d.reference());
        m.put("Application No.#", a.getApplicationNumber());
        m.put("Customer", cu.getFullName() + " (" + cu.getCustomerCode() + ")");
        m.put("Product", a.getProduct().displayName());
        m.put("Amount disbursed#", IndianCurrencyFormatter.inr(d.amount()));
        m.put("Approved amount#", IndianCurrencyFormatter.inr(a.getApprovedAmount()));
        m.put("Date and time", DATE_TIME.format(d.disbursedAt()) + " IST");
        m.put("Branch", a.getBranchCode() + " - " + a.getBranchName());
        m.put("Disbursed by", d.disbursedBy());
        m.put("Mobile#", PiiMasker.mobile(cu.getMobile()));
        pdf.section("Disbursement details", m);
        pdf.callout("Simulated disbursement of " + IndianCurrencyFormatter.inr(d.amount()) + " completed.", PdfWriter.FOREST);
        pdf.note("This is a simulated disbursement for demonstration. The record is pushed to NG_CORE_BANKING by the CoreDataPush utility.");
        return pdf.finish();
    }
}
