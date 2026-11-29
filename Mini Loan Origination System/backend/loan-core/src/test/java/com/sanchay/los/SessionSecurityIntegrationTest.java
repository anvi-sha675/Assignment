package com.sanchay.los;

import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.exception.AuthenticationException;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.service.UserService;
import com.sanchay.los.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Session revocation, uniform sign-in failures and lockout under parallel guessing. */
class SessionSecurityIntegrationTest extends IntegrationTestBase {
    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final String TEMP = "Temp#Pass12345";

    private AppUser newUser(Role... roles) {
        String code = "SEC.U" + SEQ.incrementAndGet();
        return core.userService().create(new UserService.UserInput(code, "Security Test", "BR001",
                EnumSet.copyOf(List.of(roles)), true), TEMP, ctx("ADMIN", Role.ADMIN));
    }

    @Test
    @DisplayName("A session ends when the user is disabled, their roles change or their password is reset")
    void sessionRevocation() {
        UserService users = core.userService();
        var adminCtx = ctx("ADMIN", Role.ADMIN);

        AppUser u = users.authenticate(newUser(Role.REVIEWER).userCode(), TEMP, "ip", "ua");
        assertThat(users.sessionRevocationReason(u.userCode(), u.roles(), u.version())).isEmpty();
        users.resetPassword(u.userCode(), "Reset#Pass12345", adminCtx);
        assertThat(users.sessionRevocationReason(u.userCode(), u.roles(), u.version())).contains("Password or account changed");

        AppUser v = users.find(newUser(Role.REVIEWER).userCode());
        users.update(v.userCode(), new UserService.UserInput(v.userCode(), v.fullName(), "BR001",
                EnumSet.of(Role.REVIEWER, Role.CREDIT_OFFICER), true), v.version(), adminCtx);
        assertThat(users.sessionRevocationReason(v.userCode(), v.roles(), v.version())).contains("Roles changed");

        AppUser w = users.find(newUser(Role.LOAN_OFFICER).userCode());
        users.update(w.userCode(), new UserService.UserInput(w.userCode(), w.fullName(), "BR001",
                EnumSet.of(Role.LOAN_OFFICER), false), w.version(), adminCtx);
        assertThat(users.sessionRevocationReason(w.userCode(), w.roles(), w.version())).contains("Account disabled");

        assertThat(users.sessionRevocationReason("NOT.A.USER", EnumSet.of(Role.ADMIN), 0)).contains("User no longer exists");
    }

    @Test
    @DisplayName("Changing your own password keeps the session valid with the new account version")
    void ownPasswordChange() {
        UserService users = core.userService();
        AppUser u = users.authenticate(newUser(Role.AUDITOR).userCode(), TEMP, "ip", "ua");
        users.changePassword(u.userCode(), TEMP, "Mine#Secret2026", ctx(u.userCode(), Role.AUDITOR));
        int newVersion = users.find(u.userCode()).version();
        assertThat(newVersion).isNotEqualTo(u.version());
        assertThat(users.sessionRevocationReason(u.userCode(), u.roles(), newVersion)).isEmpty();
    }

    @Test
    @DisplayName("Wrong current password on password change counts towards the lockout")
    void wrongCurrentPasswordLocks() {
        UserService users = core.userService();
        AppUser u = newUser(Role.REVIEWER);
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> users.changePassword(u.userCode(), "not-my-password", "Next#Secret2026",
                    ctx(u.userCode(), Role.REVIEWER))).isInstanceOf(ValidationException.class);
        }
        assertThat(users.find(u.userCode()).lockedUntil()).isNotNull();
        assertThatThrownBy(() -> users.authenticate(u.userCode(), TEMP, "ip", "ua"))
                .isInstanceOf(AuthenticationException.class).hasMessage(UserService.SIGN_IN_FAILED);
    }

    @Test
    @DisplayName("Parallel wrong-password attempts cannot slip past the lockout")
    void parallelGuessingLocks() throws Exception {
        UserService users = core.userService();
        AppUser u = newUser(Role.REVIEWER);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> guesses = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                String guess = "Guess#" + i + "abcdef";
                guesses.add(() -> {
                    try {
                        users.authenticate(u.userCode(), guess, "ip", "ua");
                        return true;
                    } catch (AuthenticationException e) {
                        return false;
                    }
                });
            }
            for (Future<Boolean> f : pool.invokeAll(guesses)) {
                assertThat(f.get()).isFalse();
            }
        } finally {
            pool.shutdownNow();
        }
        AppUser after = users.find(u.userCode());
        assertThat(after.failedAttempts()).isGreaterThanOrEqualTo(5);
        assertThat(after.lockedUntil()).isNotNull();
        assertThatThrownBy(() -> users.authenticate(u.userCode(), TEMP, "ip", "ua")).isInstanceOf(AuthenticationException.class);
    }
}
