package com.sanchay.los.web.dto;

import com.sanchay.los.dao.CustomerDao;
import com.sanchay.los.model.ApplicationHistory;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.Disbursement;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.RuleCheck;
import com.sanchay.los.model.RuleViolation;
import com.sanchay.los.utility.PiiMasker;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Response views. Personal identifiers are masked; amounts are serialised as strings. */
public final class Views {

    private Views() {
    }

    public record CustomerListItem(long id, String customerCode, String fullName, String mobileMasked, LocalDate dateOfBirth,
                                   int age, String city, String kycStatus, int activeApplications, int totalApplications,
                                   BigDecimal disbursedTotal) {
        public static CustomerListItem of(CustomerDao.CustomerSummary s, LocalDate businessDate) {
            Customer c = s.customer();
            return new CustomerListItem(c.getCustomerId(), c.getCustomerCode(), c.getFullName(), PiiMasker.mobile(c.getMobile()),
                    c.getDateOfBirth(), Period.between(c.getDateOfBirth(), businessDate).getYears(), c.getCity(),
                    c.getKycStatus().name(), s.activeApplications(), s.totalApplications(), s.disbursedTotal());
        }
    }

    /** Full mobile is shown only to loan officers (who need it to edit); everyone else sees it masked. */
    public record CustomerDetail(long id, String customerCode, String fullName, LocalDate dateOfBirth, int age, String mobile,
                                 String mobileMasked, String emailMasked, String email, String addressLine1, String addressLine2,
                                 String city, String state, String pinCode, String panMasked, String aadhaarMasked,
                                 String kycStatus, LocalDateTime createdAt, String createdBy, LocalDateTime updatedAt,
                                 int version) {
        public static CustomerDetail of(Customer c, LocalDate businessDate, RequestContext viewer) {
            boolean maker = viewer.hasRole(Role.LOAN_OFFICER);
            return new CustomerDetail(c.getCustomerId(), c.getCustomerCode(), c.getFullName(), c.getDateOfBirth(),
                    Period.between(c.getDateOfBirth(), businessDate).getYears(), maker ? c.getMobile() : null,
                    PiiMasker.mobile(c.getMobile()), PiiMasker.email(c.getEmail()), maker ? c.getEmail() : null,
                    c.getAddressLine1(), c.getAddressLine2(), c.getCity(), c.getState(), c.getPinCode(), PiiMasker.pan(c.getPan()),
                    PiiMasker.aadhaarFromLast4(c.getAadhaarLast4()), c.getKycStatus().name(), c.getCreatedAt(), c.getCreatedBy(),
                    c.getUpdatedAt(), c.getVersion());
        }
    }

    public record ApplicationListItem(long id, String applicationNumber, long customerId, String customerCode, String customerName,
                                      String product, String branchCode, BigDecimal requestedAmount, int tenureMonths,
                                      BigDecimal proposedEmi, BigDecimal foirPercentage, String status, String statusLabel,
                                      String rejectionStage, LocalDateTime createdAt, LocalDateTime submittedAt,
                                      LocalDateTime decidedAt, boolean creditApproved, BigDecimal approvedAmount,
                                      String createdBy, String reviewerCode, String creditApprovedBy,
                                      LocalDateTime creditApprovedAt) {
        public static ApplicationListItem of(LoanApplication a) {
            return new ApplicationListItem(a.getApplicationId(), a.getApplicationNumber(), a.getCustomerId(), a.getCustomerCode(),
                    a.getCustomerName(), a.getProduct().name(), a.getBranchCode(), a.getRequestedAmount(), a.getTenureMonths(),
                    a.getProposedEmi(), a.getFoirPercentage(), a.getStatus().name(), a.getStatus().label(),
                    a.getRejectionStage() == null ? null : a.getRejectionStage().name(), a.getCreatedAt(), a.getSubmittedAt(),
                    a.getDecidedAt(), a.isCreditApproved(), a.getApprovedAmount(), a.getCreatedBy(), a.getReviewerCode(),
                    a.getCreditApprovedBy(), a.getCreditApprovedAt());
        }
    }

    public record ApplicationDetail(long id, String applicationNumber, long customerId, String customerCode, String customerName,
                                    String product, String branchCode, String branchName, BigDecimal requestedAmount,
                                    int tenureMonths, BigDecimal monthlyIncome, BigDecimal existingMonthlyObligations,
                                    String coBorrowerName, String coBorrowerRelation, BigDecimal annualInterestRate,
                                    BigDecimal proposedEmi, BigDecimal foirPercentage, Boolean eligible,
                                    List<RuleViolation> violations, List<RuleCheck> checks, String ruleSnapshot,
                                    String status, String statusLabel, String rejectionStage, LocalDateTime createdAt,
                                    String createdBy, LocalDateTime updatedAt, LocalDateTime submittedAt, String submittedBy,
                                    LocalDateTime decidedAt, String reviewerCode, String decisionReason,
                                    String creditApprovedBy, LocalDateTime creditApprovedAt, String creditDecisionReason,
                                    BigDecimal approvedAmount, int corePushAttempts, String corePushLastError, int version,
                                    boolean hasApplicationForm, DisbursementView disbursement, List<String> allowedActions,
                                    List<String> blockedReasons) {
    }

    public record DisbursementView(long id, String reference, BigDecimal amount, String branchCode, LocalDateTime disbursedAt,
                                   String disbursedBy) {
        public static DisbursementView of(Disbursement d) {
            return d == null ? null : new DisbursementView(d.disbursementId(), d.reference(), d.amount(), d.branchCode(),
                    d.disbursedAt(), d.disbursedBy());
        }
    }

    public record HistoryView(long id, String action, String oldStatus, String newStatus, String performedBy,
                              LocalDateTime performedAt, String remarks) {
        public static HistoryView of(ApplicationHistory h) {
            return new HistoryView(h.historyId(), h.action().name(), h.oldStatus() == null ? null : h.oldStatus().name(),
                    h.newStatus().name(), h.performedBy(), h.performedAt(), h.remarks());
        }
    }

    public record PageView<T>(List<T> items, long total, int page, int size, int totalPages) {
    }

    public record Me(String userCode, String fullName, String branchCode, Set<Role> roles, boolean mustChangePassword) {
    }

    /**
     * Actions the viewer may take right now (state machine + role + maker-checker). The UI shows only
     * these; the services still enforce every rule if a hidden action is forced.
     */
    public static List<String> allowedActions(LoanApplication a, RequestContext ctx, boolean hasForm, List<String> blocked) {
        List<String> out = new ArrayList<>();
        String u = ctx.userCode();
        boolean maker = Objects.equals(u, a.getCreatedBy()) || Objects.equals(u, a.getSubmittedBy());
        switch (a.getStatus()) {
            case DRAFT -> {
                if (ctx.hasRole(Role.LOAN_OFFICER)) {
                    out.add("EDIT");
                    out.add("SUBMIT");
                }
            }
            case UNDER_REVIEW -> {
                if (ctx.hasRole(Role.REVIEWER)) {
                    if (maker) {
                        blocked.add("You created or submitted this application, so another reviewer must decide it (maker-checker).");
                    } else {
                        out.add("APPROVE");
                        out.add("REJECT");
                    }
                }
            }
            case APPROVED -> {
                if (!a.isCreditApproved() && ctx.hasRole(Role.CREDIT_OFFICER)) {
                    if (maker || Objects.equals(u, a.getReviewerCode())) {
                        blocked.add("You took part earlier in this application, so another credit officer must decide it.");
                    } else {
                        out.add("CREDIT_APPROVE");
                        out.add("CREDIT_REJECT");
                    }
                }
                if (a.isCreditApproved() && hasForm && ctx.hasRole(Role.DISBURSEMENT_OFFICER)) {
                    if (maker || Objects.equals(u, a.getReviewerCode()) || Objects.equals(u, a.getCreditApprovedBy())) {
                        blocked.add("You took part earlier in this application, so another officer must disburse it.");
                    } else {
                        out.add("DISBURSE");
                    }
                }
            }
            default -> {
            }
        }
        if (a.getStatus() == ApplicationStatus.DISBURSED || a.getStatus() == ApplicationStatus.CORE_BANKING_PUSH) {
            blocked.add("The CoreDataPush utility moves this application through the system stages automatically.");
        }
        return out;
    }
}
