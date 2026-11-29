package com.sanchay.los.service;

import com.sanchay.los.dao.CustomerDao;
import com.sanchay.los.dao.DocumentDao;
import com.sanchay.los.dao.HistoryDao;
import com.sanchay.los.dao.LoanApplicationDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.ApplicationDocument;
import com.sanchay.los.model.ApplicationHistory;
import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.Customer;
import com.sanchay.los.model.HistoryAction;
import com.sanchay.los.model.LoanApplication;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.BusinessRuleException;
import com.sanchay.los.model.exception.InvalidStateTransitionException;
import com.sanchay.los.model.exception.NotFoundException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * CREDIT APPROVAL stage (status APPROVED). "Submit Credit Approval" runs in ONE transaction:
 * set credit_approved_by/at, render the Application Form PDF to a temp file, insert application_document,
 * write history. The PDF is moved into place atomically only after commit; on rollback the temp file is deleted.
 * If rendering fails, nothing is persisted.
 */
public class CreditApprovalService {
    public static final String APPLICATION_FORM = "APPLICATION_FORM";

    private final TransactionManager tx;
    private final LoanApplicationDao applications;
    private final CustomerDao customers;
    private final HistoryDao history;
    private final DocumentDao documents;
    private final ApplicationFormService forms;
    private final ApplicationService applicationService;
    private final BusinessClock clock;
    private final Path documentsDir;

    public CreditApprovalService(TransactionManager tx, LoanApplicationDao applications, CustomerDao customers,
                                 HistoryDao history, DocumentDao documents, ApplicationFormService forms,
                                 ApplicationService applicationService, BusinessClock clock, Path documentsDir) {
        this.tx = tx;
        this.applications = applications;
        this.customers = customers;
        this.history = history;
        this.documents = documents;
        this.forms = forms;
        this.applicationService = applicationService;
        this.clock = clock;
        this.documentsDir = documentsDir;
    }

    public record CreditApprovalOutcome(LoanApplication application, ApplicationDocument document) {
    }

    public CreditApprovalOutcome submit(long applicationId, String remarks, RequestContext ctx) {
        Access.requireAny(ctx, Role.CREDIT_OFFICER);
        String note = ReviewService.optionalRemarks(remarks);
        return tx.inTransaction(t -> {
            Connection c = t.connection();
            LoanApplication a = lockAtCreditStage(c, applicationId);
            Access.requireNotReviewerOrMaker(ctx, a, "give credit approval for");
            LocalDateTime now = clock.now();
            ReviewService.requireOne(applications.markCreditApproved(c, a.getApplicationId(), ctx.userCode(), note, now,
                    a.getVersion()), a);
            LoanApplication approved = applications.findById(c, a.getApplicationId()).orElseThrow();
            Customer cu = customers.findById(c, a.getCustomerId()).orElseThrow();
            history.insert(c, a.getApplicationId(), HistoryAction.CREDIT_APPROVE, ApplicationStatus.APPROVED,
                    ApplicationStatus.APPROVED, ctx.userCode(), now,
                    "Credit approval submitted; Application Form generated" + (note == null ? "" : ". Remarks: " + note));
            List<ApplicationHistory> trail = new ArrayList<>(history.findByApplication(c, a.getApplicationId()));

            byte[] pdf = forms.renderApplicationForm(approved, cu, applicationService.storedChecks(approved), trail,
                    ctx.userCode(), now);
            String fileName = fileName(approved);
            Path finalPath = documentsDir.resolve(fileName).toAbsolutePath().normalize();
            Path temp = writeTemp(pdf);
            t.afterRollback(() -> deleteQuietly(temp));
            t.afterCommit(() -> moveIntoPlace(temp, finalPath));
            long docId = documents.insert(c, a.getApplicationId(), APPLICATION_FORM, fileName, finalPath.toString(),
                    "application/pdf", pdf.length, sha256(pdf), now, ctx.userCode());
            ApplicationDocument doc = new ApplicationDocument(docId, a.getApplicationId(), APPLICATION_FORM, fileName,
                    finalPath.toString(), "application/pdf", pdf.length, sha256(pdf), now, ctx.userCode());
            return new CreditApprovalOutcome(approved, doc);
        });
    }

    public LoanApplication reject(long applicationId, String reason, RequestContext ctx) {
        Access.requireAny(ctx, Role.CREDIT_OFFICER);
        String r = ReviewService.requireReason(reason);
        return tx.inTransaction(t -> {
            Connection c = t.connection();
            LoanApplication a = lockAtCreditStage(c, applicationId);
            a.getStatus().assertTransition(ApplicationStatus.REJECTED, ctx.userCode());
            Access.requireNotReviewerOrMaker(ctx, a, "decide credit approval for");
            LocalDateTime now = clock.now();
            ReviewService.requireOne(applications.markCreditRejected(c, a.getApplicationId(), ctx.userCode(), r, now,
                    a.getVersion()), a);
            history.insert(c, a.getApplicationId(), HistoryAction.CREDIT_REJECT, ApplicationStatus.APPROVED,
                    ApplicationStatus.REJECTED, ctx.userCode(), now, "Rejected at credit approval: " + r);
            return applications.findById(c, a.getApplicationId()).orElseThrow();
        });
    }

    /** Application Form bytes. Regenerated (and re-saved) from the database if the file is missing. */
    public byte[] applicationForm(long applicationId) {
        LoanApplication a = applicationService.get(applicationId);
        ApplicationDocument doc = tx.read(c -> documents.find(c, applicationId, APPLICATION_FORM))
                .orElseThrow(() -> new NotFoundException("No Application Form yet for " + a.getApplicationNumber()
                        + " (it is generated at credit approval)"));
        Path p = Path.of(doc.storagePath());
        try {
            if (Files.exists(p)) {
                return Files.readAllBytes(p);
            }
            Customer cu = tx.read(c -> customers.findById(c, a.getCustomerId())).orElseThrow();
            byte[] pdf = forms.renderApplicationForm(a, cu, applicationService.storedChecks(a),
                    applicationService.history(applicationId), a.getCreditApprovedBy(), a.getCreditApprovedAt());
            Files.createDirectories(p.getParent());
            Path temp = writeTemp(pdf);
            moveIntoPlace(temp, p);
            return pdf;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the Application Form", e);
        }
    }

    public List<ApplicationDocument> documents(long applicationId) {
        return tx.read(c -> documents.findByApplication(c, applicationId));
    }

    private LoanApplication lockAtCreditStage(Connection c, long id) throws java.sql.SQLException {
        LoanApplication a = applications.findByIdForUpdate(c, id)
                .orElseThrow(() -> new NotFoundException("Application " + id + " not found"));
        if (a.getStatus() != ApplicationStatus.APPROVED) {
            throw new InvalidStateTransitionException(a.getStatus(), "Credit approval actions are only possible in CREDIT APPROVAL"
                    + " (status APPROVED); " + a.getApplicationNumber() + " is " + a.getStatus());
        }
        if (a.isCreditApproved()) {
            throw new BusinessRuleException("CREDIT_ALREADY_APPROVED", "Credit approval for " + a.getApplicationNumber()
                    + " was already submitted by " + a.getCreditApprovedBy() + "; it is waiting for disbursement");
        }
        return a;
    }

    static String fileName(LoanApplication a) {
        return "application-form-" + a.getApplicationNumber().replace('/', '-') + ".pdf";
    }

    private Path writeTemp(byte[] pdf) {
        try {
            Files.createDirectories(documentsDir);
            Path temp = Files.createTempFile(documentsDir, ".tmp-form-", ".pdf");
            Files.write(temp, pdf);
            return temp;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write the Application Form", e);
        }
    }

    private static void moveIntoPlace(Path temp, Path target) {
        try {
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not move the Application Form into place", e);
        }
    }

    private static void deleteQuietly(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
            // temp file in our own directory; a leftover is harmless and is overwritten next time
        }
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
