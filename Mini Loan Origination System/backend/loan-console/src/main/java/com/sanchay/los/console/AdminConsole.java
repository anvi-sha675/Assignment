package com.sanchay.los.console;

import com.sanchay.los.config.CoreContext;
import com.sanchay.los.model.AppUser;
import com.sanchay.los.model.AuditEvent;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.service.Access;
import com.sanchay.los.service.UserService;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Administration from the console: users (create, edit roles / branch / active, reset password) and the
 * audit log. Same services and the same role rules as the web API; every change is audited by the service.
 */
final class AdminConsole {
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm", Locale.ENGLISH);

    private final CoreContext core;
    private final ConsoleIO io;

    AdminConsole(CoreContext core, ConsoleIO io) {
        this.core = core;
        this.io = io;
    }

    void listUsers(RequestContext user) {
        List<AppUser> users = core.userService().list(user);
        TablePrinter t = new TablePrinter(List.of("User", "Name", "Branch", "Roles", "Active", "Must change pw", "Failed",
                "Locked until", "Last sign-in"));
        for (AppUser u : users) {
            t.row(u.userCode(), u.fullName(), u.branchCode() == null ? "" : u.branchCode(), roles(u.roles()),
                    u.active() ? "yes" : io.red("no"), u.mustChangePassword() ? "yes" : "no", String.valueOf(u.failedAttempts()),
                    u.lockedUntil() == null ? "" : DT.format(u.lockedUntil()), u.lastLoginAt() == null ? "" : DT.format(u.lastLoginAt()));
        }
        io.println(t.render());
        io.println(io.dim(users.size() + " user(s)"));
    }

    void createUser(RequestContext user) {
        Access.requireAny(user, Role.ADMIN);
        String code = io.readRequired("New user code (3-30 chars, e.g. LO.PRIYA): ").toUpperCase(Locale.ROOT);
        String name = io.readRequired("Full name: ");
        String branch = io.readOptional("Branch code (blank = none): ");
        Set<Role> roles = readRoles("Roles", null);
        String temp = readNewPassword("Temporary password (user must change it at first sign-in)");
        AppUser u = core.userService().create(new UserService.UserInput(code, name, branch, roles, true), temp, user);
        io.ok("Created " + u.userCode() + " " + roles(u.roles()) + "; password change required at first sign-in.");
    }

    void editUser(RequestContext user) {
        Access.requireAny(user, Role.ADMIN);
        AppUser u = core.userService().find(io.readRequired("User code: ").trim().toUpperCase(Locale.ROOT));
        io.println(io.dim("Press Enter to keep the current value."));
        String name = keep("Full name", u.fullName());
        String branch = io.readOptional("Branch code [" + (u.branchCode() == null ? "none" : u.branchCode()) + ", - to clear]: ");
        branch = branch == null ? u.branchCode() : branch.equals("-") ? null : branch;
        Set<Role> roles = readRoles("Roles", u.roles());
        String active = io.readOptional("Active (Y/N) [" + (u.active() ? "Y" : "N") + "]: ");
        boolean isActive = active == null ? u.active() : active.trim().toUpperCase(Locale.ROOT).startsWith("Y");
        AppUser updated = core.userService().update(u.userCode(), new UserService.UserInput(u.userCode(), name, branch, roles,
                isActive), u.version(), user);
        io.ok("Updated " + updated.userCode() + " " + roles(updated.roles()) + (updated.active() ? "" : " (disabled)")
                + ". Any open session of this user ends at its next action.");
    }

    void resetPassword(RequestContext user) {
        Access.requireAny(user, Role.ADMIN);
        String code = io.readRequired("User code: ").trim().toUpperCase(Locale.ROOT);
        core.userService().find(code);
        String temp = readNewPassword("Temporary password");
        core.userService().resetPassword(code, temp, user);
        io.ok("Password of " + code + " reset; unlocked; change required at next sign-in. Open sessions of " + code + " end now.");
    }

    void auditLog(RequestContext user) {
        List<String> types = core.auditService().eventTypes(user);
        io.println(io.dim("Event types: " + String.join(", ", types)));
        String type = io.readOptional("Event type (blank = all): ");
        String who = io.readOptional("User code (blank = all): ");
        LocalDate from = io.readOptionalDate("From date yyyy-MM-dd (blank = any): ");
        LocalDate to = io.readOptionalDate("To date yyyy-MM-dd (blank = any): ");
        PageResult<AuditEvent> page = core.auditService().search(user, type == null ? null : type.toUpperCase(Locale.ROOT),
                who == null ? null : who.toUpperCase(Locale.ROOT), from, to, 0, 50);
        TablePrinter t = new TablePrinter(List.of("When", "Event", "User", "Target", "Result", "Details"));
        for (AuditEvent e : page.items()) {
            String details = e.details() == null ? "" : e.details();
            t.row(DT.format(e.occurredAt()), e.eventType(), e.userCode() == null ? "" : e.userCode(),
                    e.target() == null ? "" : e.target(), "SUCCESS".equals(e.outcome()) ? e.outcome() : io.red(e.outcome()),
                    details.length() > 70 ? details.substring(0, 69) + "…" : details);
        }
        io.println(t.isEmpty() ? io.dim("No matching events.") : t.render());
        io.println(io.dim("Showing " + page.items().size() + " of " + page.total() + " event(s), newest first."));
    }

    private String keep(String label, String current) {
        String v = io.readOptional(label + " [" + current + "]: ");
        return v == null ? current : v;
    }

    private Set<Role> readRoles(String label, Set<Role> current) {
        io.println(io.dim("  " + Arrays.stream(Role.values()).map(r -> r.name() + " (" + r.label() + ")")
                .collect(Collectors.joining(", "))));
        String hint = current == null ? "" : " [" + roles(current) + "]";
        return io.read(label + ", comma separated" + hint + ": ", s -> {
            if (s.isBlank()) {
                if (current != null) {
                    return current;
                }
                throw new IllegalArgumentException("assign at least one role");
            }
            EnumSet<Role> set = EnumSet.noneOf(Role.class);
            for (String part : s.split("[,\\s]+")) {
                if (!part.isBlank()) {
                    set.add(Role.valueOf(part.trim().toUpperCase(Locale.ROOT)));
                }
            }
            return set;
        });
    }

    private String readNewPassword(String label) {
        while (true) {
            String p = io.readPassword(label + " (10+ chars, upper, lower, digit, symbol): ");
            String again = io.readPassword("Repeat: ");
            if (!p.equals(again)) {
                io.error("Passwords do not match.");
                continue;
            }
            return p;
        }
    }

    static String roles(Set<Role> roles) {
        return roles.stream().sorted().map(Role::name).collect(Collectors.joining(","));
    }
}
