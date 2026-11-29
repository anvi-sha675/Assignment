package com.sanchay.los.console;

import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.RequestContext;

import java.time.Instant;

/**
 * The signed-in console user.
 *
 * @param ctx             user code and roles passed to every service call
 * @param accountVersion  the user's account version at sign-in; a password reset or administrator edit ends the session
 * @param authenticatedAt sign-in time, for the absolute session timeout
 */
public record ConsoleSession(RequestContext ctx, int accountVersion, Instant authenticatedAt) {

    static final String CLIENT = "console";
    static final String AGENT = "sanchay-los-console";

    static ConsoleSession of(AppUser u) {
        return new ConsoleSession(new RequestContext(u.userCode(), u.roles(), CLIENT, AGENT), u.version(),
                Instant.now());
    }
}
