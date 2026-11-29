package com.sanchay.los.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Loan application aggregate (row of loan_application). Mutable only through services; the
 * status field is changed exclusively via guarded UPDATEs that consult {@link ApplicationStatus}.
 */
public final class LoanApplication {
    private long applicationId;
    private String applicationNumber;
    private long customerId;
    private String customerCode;
    private String customerName;
    private Product product;
    private String branchCode;
    private String branchName;
    private BigDecimal requestedAmount;
    private int tenureMonths;
    private BigDecimal monthlyIncome;
    private BigDecimal existingMonthlyObligations;
    private String coBorrowerName;
    private String coBorrowerRelation;
    private BigDecimal annualInterestRate;
    private BigDecimal proposedEmi;
    private BigDecimal foirPercentage;
    private Boolean eligible;
    private String eligibilityReasonsJson;
    private String ruleSnapshotJson;
    private ApplicationStatus status;
    private RejectionStage rejectionStage;
    private LocalDateTime createdAt;
    private String createdBy;
    private LocalDateTime updatedAt;
    private String updatedBy;
    private LocalDateTime submittedAt;
    private String submittedBy;
    private LocalDateTime decidedAt;
    private String reviewerCode;
    private String decisionReason;
    private String creditApprovedBy;
    private LocalDateTime creditApprovedAt;
    private String creditDecisionReason;
    private BigDecimal approvedAmount;
    private int corePushAttempts;
    private String corePushLastError;
    private LocalDateTime corePushNextAttemptAt;
    private int version;

    public boolean hasCoBorrower() {
        return coBorrowerName != null && !coBorrowerName.isBlank();
    }

    public boolean isCreditApproved() {
        return creditApprovedAt != null;
    }

    public long getApplicationId() { return applicationId; }
    public void setApplicationId(long applicationId) { this.applicationId = applicationId; }
    public String getApplicationNumber() { return applicationNumber; }
    public void setApplicationNumber(String applicationNumber) { this.applicationNumber = applicationNumber; }
    public long getCustomerId() { return customerId; }
    public void setCustomerId(long customerId) { this.customerId = customerId; }
    public String getCustomerCode() { return customerCode; }
    public void setCustomerCode(String customerCode) { this.customerCode = customerCode; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public Product getProduct() { return product; }
    public void setProduct(Product product) { this.product = product; }
    public String getBranchCode() { return branchCode; }
    public void setBranchCode(String branchCode) { this.branchCode = branchCode; }
    public String getBranchName() { return branchName; }
    public void setBranchName(String branchName) { this.branchName = branchName; }
    public BigDecimal getRequestedAmount() { return requestedAmount; }
    public void setRequestedAmount(BigDecimal requestedAmount) { this.requestedAmount = requestedAmount; }
    public int getTenureMonths() { return tenureMonths; }
    public void setTenureMonths(int tenureMonths) { this.tenureMonths = tenureMonths; }
    public BigDecimal getMonthlyIncome() { return monthlyIncome; }
    public void setMonthlyIncome(BigDecimal monthlyIncome) { this.monthlyIncome = monthlyIncome; }
    public BigDecimal getExistingMonthlyObligations() { return existingMonthlyObligations; }
    public void setExistingMonthlyObligations(BigDecimal v) { this.existingMonthlyObligations = v; }
    public String getCoBorrowerName() { return coBorrowerName; }
    public void setCoBorrowerName(String coBorrowerName) { this.coBorrowerName = coBorrowerName; }
    public String getCoBorrowerRelation() { return coBorrowerRelation; }
    public void setCoBorrowerRelation(String coBorrowerRelation) { this.coBorrowerRelation = coBorrowerRelation; }
    public BigDecimal getAnnualInterestRate() { return annualInterestRate; }
    public void setAnnualInterestRate(BigDecimal annualInterestRate) { this.annualInterestRate = annualInterestRate; }
    public BigDecimal getProposedEmi() { return proposedEmi; }
    public void setProposedEmi(BigDecimal proposedEmi) { this.proposedEmi = proposedEmi; }
    public BigDecimal getFoirPercentage() { return foirPercentage; }
    public void setFoirPercentage(BigDecimal foirPercentage) { this.foirPercentage = foirPercentage; }
    public Boolean getEligible() { return eligible; }
    public void setEligible(Boolean eligible) { this.eligible = eligible; }
    public String getEligibilityReasonsJson() { return eligibilityReasonsJson; }
    public void setEligibilityReasonsJson(String json) { this.eligibilityReasonsJson = json; }
    public String getRuleSnapshotJson() { return ruleSnapshotJson; }
    public void setRuleSnapshotJson(String ruleSnapshotJson) { this.ruleSnapshotJson = ruleSnapshotJson; }
    public ApplicationStatus getStatus() { return status; }
    public void setStatus(ApplicationStatus status) { this.status = status; }
    public RejectionStage getRejectionStage() { return rejectionStage; }
    public void setRejectionStage(RejectionStage rejectionStage) { this.rejectionStage = rejectionStage; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
    public String getSubmittedBy() { return submittedBy; }
    public void setSubmittedBy(String submittedBy) { this.submittedBy = submittedBy; }
    public LocalDateTime getDecidedAt() { return decidedAt; }
    public void setDecidedAt(LocalDateTime decidedAt) { this.decidedAt = decidedAt; }
    public String getReviewerCode() { return reviewerCode; }
    public void setReviewerCode(String reviewerCode) { this.reviewerCode = reviewerCode; }
    public String getDecisionReason() { return decisionReason; }
    public void setDecisionReason(String decisionReason) { this.decisionReason = decisionReason; }
    public String getCreditApprovedBy() { return creditApprovedBy; }
    public void setCreditApprovedBy(String creditApprovedBy) { this.creditApprovedBy = creditApprovedBy; }
    public LocalDateTime getCreditApprovedAt() { return creditApprovedAt; }
    public void setCreditApprovedAt(LocalDateTime creditApprovedAt) { this.creditApprovedAt = creditApprovedAt; }
    public String getCreditDecisionReason() { return creditDecisionReason; }
    public void setCreditDecisionReason(String creditDecisionReason) { this.creditDecisionReason = creditDecisionReason; }
    public BigDecimal getApprovedAmount() { return approvedAmount; }
    public void setApprovedAmount(BigDecimal approvedAmount) { this.approvedAmount = approvedAmount; }
    public int getCorePushAttempts() { return corePushAttempts; }
    public void setCorePushAttempts(int corePushAttempts) { this.corePushAttempts = corePushAttempts; }
    public String getCorePushLastError() { return corePushLastError; }
    public void setCorePushLastError(String corePushLastError) { this.corePushLastError = corePushLastError; }
    public LocalDateTime getCorePushNextAttemptAt() { return corePushNextAttemptAt; }
    public void setCorePushNextAttemptAt(LocalDateTime t) { this.corePushNextAttemptAt = t; }
    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }
}
