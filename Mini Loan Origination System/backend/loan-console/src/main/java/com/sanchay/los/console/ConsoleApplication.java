package com.sanchay.los.console;

import com.sanchay.los.config.CoreContext;
import com.sanchay.los.config.LosProperties;
import com.sanchay.los.config.LosPropertiesLoader;
import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.exception.LosException;

import java.time.Duration;

/**
 * Entry point of the menu-driven console. Uses the same core (services, DAOs, utilities) as the
 * web application, and runs without starting a web server.
 * <pre>
 *   java -jar loan-console/target/sanchay-los-console.jar [--no-color] [--no-utilities]
 * </pre>
 */
public final class ConsoleApplication {

    private ConsoleApplication() {
    }

    public static void main(String[] args) {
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

    /** Ends the console after this many failed sign-ins in a row (the account lockout applies as well). */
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
                // the password change incremented the account version; take the fresh one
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
