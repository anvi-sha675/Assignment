package com.sanchay.los.model;

import java.util.Set;

/**
 * Who is performing an action, and from where. Passed explicitly into every service command so
 * that history, audit and maker-checker checks never depend on framework thread-locals.
 */
public record RequestContext(String userCode, Set<Role> roles, String ipAddress, String userAgent) {

    public RequestContext {
        roles = Set.copyOf(roles);
    }

    public static RequestContext system(String actor) {
        return new RequestContext(actor, Set.of(), "local", "system");
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }

    public boolean hasAnyRole(Role... candidates) {
        for (Role r : candidates) {
            if (roles.contains(r)) {
                return true;
            }
        }
        return false;
    }
}
