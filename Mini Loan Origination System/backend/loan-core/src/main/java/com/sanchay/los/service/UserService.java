package com.sanchay.los.service;

import com.sanchay.los.dao.Jdbc;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.dao.UserDao;
import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.AuthenticationException;
import com.sanchay.los.model.exception.ConcurrencyException;
import com.sanchay.los.model.exception.DuplicateResourceException;
import com.sanchay.los.model.exception.NotFoundException;
import com.sanchay.los.model.exception.ValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Users, BCrypt (cost 12) passwords, password policy, and account lockout after N failed attempts.
 * Shared by the web login (Spring Security provider) and the console login.
 */
public class UserService {
    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final TransactionManager tx;
    private final UserDao users;
    private final BusinessClock clock;
    private final AuditService audit;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    /** Hash compared against when the user does not exist, so unknown users take as long as wrong passwords. */
    private final String dummyHash = encoder.encode(java.util.UUID.randomUUID().toString());
    private final int maxFailed;
    private final int lockoutMinutes;

    public record UserInput(String userCode, String fullName, String branchCode, Set<Role> roles, Boolean active) {
    }

    public UserService(TransactionManager tx, UserDao users, BusinessClock clock, AuditService audit, int maxFailed,
                       int lockoutMinutes) {
        this.tx = tx;
        this.users = users;
        this.clock = clock;
        this.audit = audit;
        this.maxFailed = maxFailed;
        this.lockoutMinutes = lockoutMinutes;
    }

    /** The only message a failed sign-in ever shows, so callers cannot tell which accounts exist or are locked. */
    public static final String SIGN_IN_FAILED = "Invalid user code or password, or the account is locked or disabled. "
            + "Repeated failures lock the account for a while; contact an administrator if you need help.";

    /**
     * Verifies credentials. Failed attempts are counted atomically; after {@code maxFailed} the account is locked
     * for {@code lockoutMinutes} (real wall-clock time, not the business date).
     * <p>
     * Every failure (unknown user, wrong password, locked, disabled) returns the same code and message and costs
     * one BCrypt comparison, so neither the response nor its timing reveals whether an account exists or its state.
     * The real reason is written to the audit log.
     */
    public AppUser authenticate(String userCode, String password, String ip, String userAgent) {
        String code = userCode == null ? "" : userCode.trim().toUpperCase();
        String pw = password == null ? "" : password;
        RequestContext ctx = new RequestContext(code.length() > 30 ? code.substring(0, 30) : code, Set.of(), ip, userAgent);
        String target = "user/" + ctx.userCode();
        AppUser u = code.isEmpty() || code.length() > 30 ? null : tx.read(c -> users.findByCode(c, code)).orElse(null);
        if (u == null) {
            encoder.matches(pw, dummyHash);
            audit.record(AuditService.LOGIN_FAILURE, ctx, target, "Unknown user", false);
            throw failed();
        }
        LocalDateTime now = clock.systemNow();
        boolean locked = u.lockedUntil() != null && u.lockedUntil().isAfter(now);
        if (locked || !u.active()) {
            encoder.matches(pw, dummyHash);
            audit.record(AuditService.LOGIN_FAILURE, ctx, target, locked
                    ? "Attempt while locked until " + DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(u.lockedUntil())
                    : "Inactive account", false);
            throw failed();
        }
        if (!encoder.matches(pw, u.passwordHash())) {
            LocalDateTime lockUntil = now.plusMinutes(lockoutMinutes);
            int failed = tx.inTransaction(t -> users.recordFailedLogin(t.connection(), u.userId(), now, maxFailed, lockUntil));
            audit.record(AuditService.LOGIN_FAILURE, ctx, target, "Bad password (attempt " + failed + ")", false);
            if (failed >= maxFailed) {
                audit.record(AuditService.ACCOUNT_LOCKED, ctx, target, "Locked for " + lockoutMinutes + " minutes after "
                        + failed + " failed attempts", false);
            }
            throw failed();
        }
        boolean recorded = tx.inTransaction(t -> users.recordSuccessfulLogin(t.connection(), u.userId(), now));
        if (!recorded) {
            audit.record(AuditService.LOGIN_FAILURE, ctx, target, "Locked or disabled during sign-in", false);
            throw failed();
        }
        audit.record(AuditService.LOGIN_SUCCESS, new RequestContext(code, u.roles(), ip, userAgent), target,
                "Roles " + u.roles(), true);
        return find(code);
    }

    private static AuthenticationException failed() {
        return new AuthenticationException("BAD_CREDENTIALS", SIGN_IN_FAILED);
    }

    /**
     * Re-checks a signed-in session against the database. Called on every web request and every console
     * action, so disabling a user, changing their roles or resetting their password ends their sessions
     * at once instead of when the session expires.
     *
     * @param sessionRoles   roles granted when the session started
     * @param accountVersion {@link AppUser#version()} when the session started (or after the user changed their own
     *                       password); every password change and administrator edit of the account increments it
     * @return empty if the session is still valid, otherwise the reason it was revoked
     */
    public Optional<String> sessionRevocationReason(String userCode, Set<Role> sessionRoles, int accountVersion) {
        AppUser u = tx.read(c -> users.findByCode(c, userCode)).orElse(null);
        if (u == null) {
            return Optional.of("User no longer exists");
        }
        if (!u.active()) {
            return Optional.of("Account disabled");
        }
        if (!u.roles().equals(Set.copyOf(sessionRoles))) {
            return Optional.of("Roles changed");
        }
        if (u.version() != accountVersion) {
            return Optional.of("Password or account changed");
        }
        return Optional.empty();
    }

    public AppUser find(String userCode) {
        return tx.read(c -> users.findByCode(c, userCode)).orElseThrow(() -> new NotFoundException("User " + userCode + " not found"));
    }

    public List<AppUser> list(RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN, Role.AUDITOR);
        return tx.read(users::findAll);
    }

    public void changePassword(String userCode, String currentPassword, String newPassword, RequestContext ctx) {
        AppUser u = find(userCode);
        if (currentPassword == null || !encoder.matches(currentPassword, u.passwordHash())) {
            // counts towards the lockout, so a hijacked session cannot guess the password to take over the account
            LocalDateTime now = clock.systemNow();
            int failed = tx.inTransaction(t -> users.recordFailedLogin(t.connection(), u.userId(), now, maxFailed,
                    now.plusMinutes(lockoutMinutes)));
            audit.record(AuditService.LOGIN_FAILURE, ctx, "user/" + userCode,
                    "Wrong current password on password change (attempt " + failed + ")", false);
            throw ValidationException.field("currentPassword", "Current password is incorrect");
        }
        if (encoder.matches(newPassword == null ? "" : newPassword, u.passwordHash())) {
            throw ValidationException.field("newPassword", "The new password must be different from the current one");
        }
        validatePolicy(userCode, newPassword);
        tx.run(t -> {
            users.updatePassword(t.connection(), u.userId(), encoder.encode(newPassword), false, clock.systemNow());
            audit.recordInTx(t.connection(), AuditService.PASSWORD_CHANGE, ctx, "user/" + userCode, "Password changed", true);
            return null;
        });
    }

    /** Admin creates a user with a temporary password; the user must change it at first login. */
    public AppUser create(UserInput in, String temporaryPassword, RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN);
        String code = validateUser(in, true);
        validatePolicy(code, temporaryPassword);
        try {
            tx.run(t -> {
                long id = users.insert(t.connection(), code, in.fullName().trim(), encoder.encode(temporaryPassword),
                        blank(in.branchCode()), true, clock.systemNow(), ctx.userCode());
                users.replaceRoles(t.connection(), id, in.roles());
                audit.recordInTx(t.connection(), AuditService.USER_CHANGE, ctx, "user/" + code,
                        "Created with roles " + in.roles(), true);
                return null;
            });
        } catch (RuntimeException e) {
            if (Jdbc.isDuplicateKey(e)) {
                throw new DuplicateResourceException("DUPLICATE_USER", "User code " + code + " already exists");
            }
            throw e;
        }
        return find(code);
    }

    public AppUser update(String userCode, UserInput in, int expectedVersion, RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN);
        validateUser(in, false);
        AppUser existing = find(userCode);
        if (existing.userCode().equals(ctx.userCode()) && (!Boolean.TRUE.equals(in.active()) || !in.roles().contains(Role.ADMIN))) {
            throw ValidationException.field("roles", "You cannot remove your own ADMIN role or deactivate yourself");
        }
        tx.run(t -> {
            if (users.updateProfile(t.connection(), existing.userId(), in.fullName().trim(), blank(in.branchCode()),
                    Boolean.TRUE.equals(in.active()), expectedVersion) == 0) {
                throw new ConcurrencyException("User " + userCode + " was changed by someone else. Reload and try again.");
            }
            users.replaceRoles(t.connection(), existing.userId(), in.roles());
            audit.recordInTx(t.connection(), AuditService.USER_CHANGE, ctx, "user/" + userCode,
                    "Roles " + existing.roles() + " -> " + in.roles() + ", active " + existing.active() + " -> " + in.active(), true);
            return null;
        });
        return find(userCode);
    }

    public void resetPassword(String userCode, String temporaryPassword, RequestContext ctx) {
        Access.requireAny(ctx, Role.ADMIN);
        AppUser u = find(userCode);
        validatePolicy(userCode, temporaryPassword);
        tx.run(t -> {
            users.updatePassword(t.connection(), u.userId(), encoder.encode(temporaryPassword), true, clock.systemNow());
            audit.recordInTx(t.connection(), AuditService.USER_CHANGE, ctx, "user/" + userCode,
                    "Password reset by administrator; change required at next login", true);
            return null;
        });
    }

    /** Creates the first ADMIN from ADMIN_BOOTSTRAP_PASSWORD when the user table is empty. */
    public boolean bootstrapAdmin(String password) {
        if (tx.read(users::count) > 0) {
            return false;
        }
        if (password == null || password.isBlank()) {
            log.warn("No users exist and ADMIN_BOOTSTRAP_PASSWORD is not set; nobody can log in until it is.");
            return false;
        }
        try {
            validatePolicy("ADMIN", password);
        } catch (ValidationException e) {
            log.error("ADMIN_BOOTSTRAP_PASSWORD does not meet the password policy ({}); bootstrap admin not created",
                    e.getMessage());
            return false;
        }
        tx.run(t -> {
            long id = users.insert(t.connection(), "ADMIN", "System Administrator", encoder.encode(password), "BR001",
                    true, clock.systemNow(), "SYSTEM");
            users.replaceRoles(t.connection(), id, EnumSet.of(Role.ADMIN));
            return null;
        });
        log.info("Bootstrap ADMIN user created (password change required at first login)");
        return true;
    }

    /** Demo profile: one user per role, password from DEMO_USER_PASSWORD, no forced change (documented). */
    public void seedDemoUsers(String password) {
        if (password == null || password.isBlank()) {
            log.warn("DEMO_USER_PASSWORD is not set; demo users are not created");
            return;
        }
        try {
            validatePolicy(null, password);
        } catch (ValidationException e) {
            log.error("DEMO_USER_PASSWORD does not meet the password policy ({}); demo users not created", e.getMessage());
            return;
        }
        Map<String, Object[]> demo = new LinkedHashMap<>();
        demo.put("LO.ANITA", new Object[]{"Anita Desai", "BR001", EnumSet.of(Role.LOAN_OFFICER)});
        demo.put("LO.RAVI", new Object[]{"Ravi Kumar", "BR002", EnumSet.of(Role.LOAN_OFFICER)});
        demo.put("RV.MEERA", new Object[]{"Meera Pillai", "BR001", EnumSet.of(Role.REVIEWER)});
        demo.put("RV.SANJAY", new Object[]{"Sanjay Rao", "BR003", EnumSet.of(Role.REVIEWER)});
        demo.put("CO.FARHAN", new Object[]{"Farhan Qureshi", "BR001", EnumSet.of(Role.CREDIT_OFFICER)});
        demo.put("DO.KAVYA", new Object[]{"Kavya Menon", "BR001", EnumSet.of(Role.DISBURSEMENT_OFFICER)});
        demo.put("AU.VIKRAM", new Object[]{"Vikram Bhat", "BR001", EnumSet.of(Role.AUDITOR)});
        demo.put("ADMIN", new Object[]{"System Administrator", "BR001", EnumSet.of(Role.ADMIN)});
        String hash = encoder.encode(password);
        tx.run(t -> {
            for (Map.Entry<String, Object[]> e : demo.entrySet()) {
                if (users.findByCode(t.connection(), e.getKey()).isEmpty()) {
                    @SuppressWarnings("unchecked")
                    Set<Role> roles = (Set<Role>) e.getValue()[2];
                    long id = users.insert(t.connection(), e.getKey(), (String) e.getValue()[0], hash,
                            (String) e.getValue()[1], false, clock.systemNow(), "SYSTEM");
                    users.replaceRoles(t.connection(), id, roles);
                }
            }
            return null;
        });
    }

    /** Password policy: at least 10 characters with upper case, lower case, a digit and a symbol; not the user code. */
    public static void validatePolicy(String userCode, String password) {
        if (password == null || password.length() < 10 || password.length() > 72
                || !password.matches(".*[A-Z].*") || !password.matches(".*[a-z].*")
                || !password.matches(".*[0-9].*") || !password.matches(".*[^A-Za-z0-9].*")) {
            throw ValidationException.field("newPassword", "Password must be 10 to 72 characters and include upper case, "
                    + "lower case, a digit and a symbol");
        }
        if (userCode != null && password.toUpperCase().contains(userCode.toUpperCase())) {
            throw ValidationException.field("newPassword", "Password must not contain the user code");
        }
    }

    private static String validateUser(UserInput in, boolean creating) {
        Map<String, String> e = new LinkedHashMap<>();
        String code = in.userCode() == null ? "" : in.userCode().trim().toUpperCase();
        if (creating && !code.matches("^[A-Z][A-Z0-9_.-]{2,29}$")) {
            e.put("userCode", "User code: 3 to 30 characters, starting with a letter (A-Z, 0-9, . _ -)");
        }
        if (in.fullName() == null || in.fullName().trim().length() < 2) {
            e.put("fullName", "Full name is required");
        }
        if (in.roles() == null || in.roles().isEmpty()) {
            e.put("roles", "Assign at least one role");
        }
        if (!e.isEmpty()) {
            throw new ValidationException("Please correct the user details", e);
        }
        return code;
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
