package com.sanchay.los.console;

import com.sanchay.los.config.CoreContext;
import com.sanchay.los.config.LosProperties;
import com.sanchay.los.config.LosPropertiesLoader;
import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.exception.LosException;

import java.time.Duration;

// console entry point, no web server needed
public final class ConsoleApplication {

    private ConsoleApplication() {
    }

    public static void main(String[] args) {
        ConsoleIO.useBuiltInConsole();
        boolean color = ConsoleIO.interactive() && System.getenv("NO_COLOR") == null;
        boolean utilities = true;
        for (String a : args) {
            if (a.equals("--no-color")) {
                color = false;
            } else if (a.equals("--no-utilities")) {
                utilities = false;
            }
        }
        ConsoleIO io = new ConsoleIO(color);
        LosProperties props = LosPropertiesLoader.load();
        io.println(io.bold(props.brandName()) + io.dim("  console  |  profile " + props.profile()));
        CoreContext core;
        try {
            core = new CoreContext(props).startApplication(utilities);
        } catch (RuntimeException e) {
            io.error("Could not start: " + e.getMessage());
            io.println(io.dim("Check DB_URL, DB_USER and DB_PASSWORD (see README)."));
            System.exit(2);
            return;
        }
        CoreContext started = core;
        Runtime.getRuntime().addShutdownHook(new Thread(started::close, "los-shutdown"));
        int exitCode = 0;
        try {
            ConsoleSession session = login(io, started);
            new MenuController(started, io, session, () -> login(io, started)).run();
            io.println("Shutting down utilities gracefully...");
        } catch (ConsoleIO.Cancelled e) {
            io.println("Bye.");
        } catch (TooManyAttempts e) {
            io.error("Too many failed sign-in attempts. Exiting.");
            exitCode = 1;
        }
        System.exit(exitCode);
    }

    static final int MAX_SIGN_IN_ATTEMPTS = 5;

    static final class TooManyAttempts extends RuntimeException {
        TooManyAttempts() {
            super("too many failed sign-in attempts", null, false, false);
        }
    }

    static ConsoleSession login(ConsoleIO io, CoreContext core) {
        io.idleLimit(null);
        for (int attempt = 1; attempt <= MAX_SIGN_IN_ATTEMPTS; attempt++) {
            String code = io.readLine("User code: ");
            String password = io.readPassword("Password: ");
            AppUser u;
            try {
                u = core.userService().authenticate(code, password, ConsoleSession.CLIENT, ConsoleSession.AGENT);
            } catch (LosException e) {
                io.error(e.getMessage());
                continue;
            }
            ConsoleSession session = ConsoleSession.of(u);
            if (u.mustChangePassword()) {
                io.warn("You must change your password before continuing.");
                while (true) {
                    String next = io.readPassword("New password (10+ chars, upper, lower, digit, symbol): ");
                    String again = io.readPassword("Repeat new password: ");
                    if (!next.equals(again)) {
                        io.error("Passwords do not match.");
                        continue;
                    }
                    try {
                        core.userService().changePassword(u.userCode(), password, next, session.ctx());
                        io.ok("Password changed.");
                        break;
                    } catch (LosException e) {
                        io.error(e.getMessage());
                    }
                }
                // password change bumped the version, reload it
                session = new ConsoleSession(session.ctx(), core.userService().find(u.userCode()).version(),
                        session.authenticatedAt());
            }
            io.ok("Welcome, " + u.fullName() + " " + io.dim(u.roles().toString()));
            io.idleLimit(Duration.ofMinutes(core.props().sessionIdleMinutes()));
            return session;
        }
        throw new TooManyAttempts();
    }
}
