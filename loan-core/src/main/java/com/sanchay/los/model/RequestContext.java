package com.sanchay.los.model;

import java.util.Set;

// who did the action, passed into every service call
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
