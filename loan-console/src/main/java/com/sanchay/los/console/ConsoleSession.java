package com.sanchay.los.console;

import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.RequestContext;

import java.time.Instant;

public record ConsoleSession(RequestContext ctx, int accountVersion, Instant authenticatedAt) {

    static final String CLIENT = "console";
    static final String AGENT = "sanchay-los-console";

    static ConsoleSession of(AppUser u) {
        return new ConsoleSession(new RequestContext(u.userCode(), u.roles(), CLIENT, AGENT), u.version(),
                Instant.now());
    }
}
