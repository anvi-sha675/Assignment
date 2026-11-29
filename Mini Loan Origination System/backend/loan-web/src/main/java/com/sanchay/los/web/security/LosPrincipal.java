package com.sanchay.los.web.security;

import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.Role;

import java.io.Serializable;
import java.time.Instant;
import java.util.Set;

/**
 * The signed-in user stored in the HTTP session.
 *
 * @param accountVersion  the user's account version when the session was issued; a password change or an
 *                        administrator edit of the account increments it and so revokes the session
 * @param authenticatedAt when the user signed in; drives the absolute session timeout
 */
public record LosPrincipal(String userCode, String fullName, String branchCode, Set<Role> roles,
                           boolean mustChangePassword, int accountVersion, Instant authenticatedAt)
        implements Serializable {
    public LosPrincipal {
        roles = Set.copyOf(roles);
    }

    public static LosPrincipal of(AppUser u, Instant authenticatedAt) {
        return new LosPrincipal(u.userCode(), u.fullName(), u.branchCode(), u.roles(), u.mustChangePassword(),
                u.version(), authenticatedAt);
    }

    /** After the user changes their own password: same session, new account version. */
    public LosPrincipal withPasswordChanged(int newAccountVersion) {
        return new LosPrincipal(userCode, fullName, branchCode, roles, false, newAccountVersion, authenticatedAt);
    }
}
