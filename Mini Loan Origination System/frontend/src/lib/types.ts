export type Role = 'LOAN_OFFICER' | 'REVIEWER' | 'CREDIT_OFFICER' | 'DISBURSEMENT_OFFICER' | 'AUDITOR' | 'ADMIN';
export type Status = 'DRAFT' | 'UNDER_REVIEW' | 'APPROVED' | 'REJECTED' | 'DISBURSED' | 'CORE_BANKING_PUSH' | 'EXIT';
export type Product = 'PERSONAL' | 'EDUCATION';
export type Money = string;

export interface Me {
  userCode: string;
  fullName: string;
  branchCode: string | null;
  roles: Role[];
  mustChangePassword: boolean;
}

export interface Page<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
  totalPages: number;
}

export interface ProductRules {
  product: Product;
  versionNo: number;
  minAmount: Money;
  maxAmount: Money;
  minTenureMonths: number;
  maxTenureMonths: number;
  minMonthlyIncome: Money;
  annualInterestRate: string;
  maxFoirPercent: string;
  coBorrowerAllowed: boolean;
  minAgeYears: number;
  maxAgeYears: number;
  effectiveFrom: string;
  changedBy: string;
  changedAt: string;
  changeReason: string;
}

export interface Branch {
  branchCode: string;
  branchName: string;
  city: string;
  state: string;
  active: boolean;
}

export interface Meta {
  brand: string;
  profile: string;
  businessDate: { businessDate: string; systemDate: string; overridden: boolean };
  branches: Branch[];
  products: Record<Product, ProductRules>;
  corePushHealthy: boolean;
  faultInjectionAvailable: boolean;
  faultArmed: string | null;
  overdueThresholdDays: number;
}

export interface CustomerListItem {
  id: number;
  customerCode: string;
  fullName: string;
  mobileMasked: string;
  dateOfBirth: string;
  age: number;
  city: string;
  kycStatus: string;
  activeApplications: number;
  totalApplications: number;
  disbursedTotal: Money;
}

export interface CustomerDetail {
  id: number;
  customerCode: string;
  fullName: string;
  dateOfBirth: string;
  age: number;
  mobile: string | null;
  mobileMasked: string;
  email: string | null;
  emailMasked: string;
  addressLine1: string;
  addressLine2: string | null;
  city: string;
  state: string;
  pinCode: string;
  panMasked: string;
  aadhaarMasked: string;
  kycStatus: string;
  createdAt: string;
  createdBy: string;
  updatedAt: string | null;
  version: number;
}

export interface ApplicationListItem {
  id: number;
  applicationNumber: string;
  customerId: number;
  customerCode: string;
  customerName: string;
  product: Product;
  branchCode: string;
  requestedAmount: Money;
  tenureMonths: number;
  proposedEmi: Money | null;
  foirPercentage: string | null;
  status: Status;
  statusLabel: string;
  rejectionStage: string | null;
  createdAt: string;
  submittedAt: string | null;
  decidedAt: string | null;
  creditApproved: boolean;
  approvedAmount: Money | null;
  createdBy: string;
  reviewerCode: string | null;
  creditApprovedBy: string | null;
  creditApprovedAt: string | null;
}

export interface RuleCheck {
  ruleCode: string;
  label: string;
  passed: boolean;
  expected: string;
  actual: string;
  message: string;
}

export interface RuleViolation {
  ruleCode: string;
  message: string;
  expected: string;
  actual: string;
}

export interface DisbursementView {
  id: number;
  reference: string;
  amount: Money;
  branchCode: string;
  disbursedAt: string;
  disbursedBy: string;
}

export interface ApplicationDetail {
  id: number;
  applicationNumber: string;
  customerId: number;
  customerCode: string;
  customerName: string;
  product: Product;
  branchCode: string;
  branchName: string;
  requestedAmount: Money;
  tenureMonths: number;
  monthlyIncome: Money;
  existingMonthlyObligations: Money;
  coBorrowerName: string | null;
  coBorrowerRelation: string | null;
  annualInterestRate: string | null;
  proposedEmi: Money | null;
  foirPercentage: string | null;
  eligible: boolean | null;
  violations: RuleViolation[];
  checks: RuleCheck[];
  ruleSnapshot: string | null;
  status: Status;
  statusLabel: string;
  rejectionStage: 'SUBMISSION' | 'UNDER_REVIEW' | 'CREDIT_APPROVAL' | null;
  createdAt: string;
  createdBy: string;
  updatedAt: string | null;
  submittedAt: string | null;
  submittedBy: string | null;
  decidedAt: string | null;
  reviewerCode: string | null;
  decisionReason: string | null;
  creditApprovedBy: string | null;
  creditApprovedAt: string | null;
  creditDecisionReason: string | null;
  approvedAmount: Money | null;
  corePushAttempts: number;
  corePushLastError: string | null;
  version: number;
  hasApplicationForm: boolean;
  disbursement: DisbursementView | null;
  allowedActions: string[];
  blockedReasons: string[];
}

export interface HistoryItem {
  id: number;
  action: string;
  oldStatus: Status | null;
  newStatus: Status;
  performedBy: string;
  performedAt: string;
  remarks: string | null;
}

export interface EligibilityResult {
  annualInterestRate: string;
  emi: Money;
  foirPercent: string;
  eligible: boolean;
  checks: RuleCheck[];
}

export interface Receipt {
  applicationNumber: string;
  applicationId: number;
  customerCode: string;
  customerName: string;
  product: string;
  amount: Money;
  reference: string;
  disbursedAt: string;
  branchCode: string;
  branchName: string;
  disbursedBy: string;
}

export interface UtilityRun {
  runId: number;
  utilityName: 'OVERDUE_REVIEW' | 'CORE_DATA_PUSH';
  triggerType: 'SCHEDULED' | 'MANUAL';
  startedAt: string;
  completedAt: string | null;
  result: 'RUNNING' | 'SUCCESS' | 'FAILED' | 'PARTIAL' | 'SKIPPED';
  applicationsProcessed: number;
  alertsCreated: number;
  filePath: string | null;
  errorMessage: string | null;
  triggeredBy: string;
}

export interface SystemAlert {
  alertId: number;
  applicationId: number;
  applicationNumber: string;
  customerName: string;
  alertType: string;
  alertDate: string;
  details: string;
  createdAt: string;
  acknowledgedBy: string | null;
  acknowledgedAt: string | null;
}

export interface CoreBankingRecord {
  coreId: number;
  customerId: number;
  customerCode: string;
  applicationId: number;
  applicationNumber: string;
  customerName: string;
  address: string;
  dateOfBirth: string;
  kycDetails: string;
  approvedAmount: Money;
  disbursedAmount: Money;
  disbursedDate: string;
  disbursementReference: string;
  pushedAt: string;
}

export interface Reconciliation {
  disbursedOrLater: number;
  coreRows: number;
  pushedAndExited: number;
  pendingPush: number;
  missing: number;
  duplicates: number;
  amountMismatches: number;
  disbursedTotal: Money;
  coreTotal: Money;
  stuck: Array<{ applicationId: number; applicationNumber: string; status: string; attempts: number; lastError: string; nextAttemptAt: string | null }>;
  missingItems: Array<{ applicationId: number; applicationNumber: string; status: string }>;
  mismatchItems: Array<{ applicationId: number; applicationNumber: string; approvedAmount: Money; disbursedAmount: Money; coreApproved: Money | null; coreDisbursed: Money | null }>;
}

export interface AuditEvent {
  auditId: number;
  eventType: string;
  userCode: string | null;
  occurredAt: string;
  businessDate: string;
  ipAddress: string | null;
  userAgent: string | null;
  target: string | null;
  details: string | null;
  outcome: 'SUCCESS' | 'FAILURE';
}

export const STATUS_ORDER: Status[] = ['DRAFT', 'UNDER_REVIEW', 'APPROVED', 'DISBURSED', 'CORE_BANKING_PUSH', 'EXIT'];

export const STATUS_LABEL: Record<Status, string> = {
  DRAFT: 'Draft',
  UNDER_REVIEW: 'Under Review',
  APPROVED: 'Credit Approval',
  REJECTED: 'Rejected',
  DISBURSED: 'Disbursed',
  CORE_BANKING_PUSH: 'Core Banking Push',
  EXIT: 'Exit',
};
