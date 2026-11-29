package com.sanchay.los.console;

import com.sanchay.los.model.ApplicationStatus;
import com.sanchay.los.model.exception.ValidationException;
import com.sanchay.los.service.ApplicationService;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Validated console input: every read re-prompts until the value is valid (or the user types
 * "cancel"). ANSI colours are used when the terminal supports them, plain text otherwise.
 */
public final class ConsoleIO {
    public static final String RESET = "\u001B[0m";
    private final BufferedReader in;
    private final PrintStream out;
    private final boolean color;
    /** When set, input that arrives after the terminal sat idle this long is discarded and the session ends. */
    private volatile Duration idleLimit;

    /** Thrown when input arrives after the idle limit: the signed-in session has timed out. */
    public static final class SessionExpired extends RuntimeException {
        public SessionExpired() {
            super("session expired", null, false, false);
        }
    }

    /** Thrown when the user types "cancel" at any prompt. */
    public static final class Cancelled extends RuntimeException {
        public Cancelled() {
            super("cancelled", null, false, false);
        }
    }

    public ConsoleIO(boolean color) {
        this.in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        this.out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        this.color = color;
    }

    public PrintStream out() {
        return out;
    }

    public String c(String ansi, String text) {
        return color ? ansi + text + RESET : text;
    }

    public String bold(String s) {
        return c("\u001B[1m", s);
    }

    public String dim(String s) {
        return c("\u001B[2m", s);
    }

    public String green(String s) {
        return c("\u001B[32m", s);
    }

    public String red(String s) {
        return c("\u001B[31m", s);
    }

    public String amber(String s) {
        return c("\u001B[33m", s);
    }

    public String blue(String s) {
        return c("\u001B[34m", s);
    }

    /** Status rendered with the same colour family as the web UI (plain text fallback). */
    public String status(ApplicationStatus s) {
        String label = "[" + s.name() + "]";
        return switch (s) {
            case DRAFT -> dim(label);
            case UNDER_REVIEW -> amber(label);
            case APPROVED -> c("\u001B[36m", "[CREDIT_APPROVAL]");
            case DISBURSED -> green(label);
            case CORE_BANKING_PUSH -> blue(label);
            case EXIT -> bold(label);
            case REJECTED -> red(label);
        };
    }

    public void println(String s) {
        out.println(s);
    }

    public void blank() {
        out.println();
    }

    public void ok(String s) {
        out.println(green("OK  ") + s);
    }

    public void error(String s) {
        out.println(red("ERR ") + s);
    }

    public void warn(String s) {
        out.println(amber("!   ") + s);
    }

    public void heading(String s) {
        out.println();
        out.println(bold(s));
        out.println(dim("-".repeat(Math.max(10, s.length()))));
    }

    /** Starts (non-null) or stops (null) the idle timeout for the signed-in session. */
    public void idleLimit(Duration limit) {
        this.idleLimit = limit;
    }

    private void checkIdle(long startedNanos) {
        Duration limit = idleLimit;
        if (limit != null && System.nanoTime() - startedNanos > limit.toNanos()) {
            throw new SessionExpired();
        }
    }

    public String readLine(String prompt) {
        out.print(prompt);
        out.flush();
        long started = System.nanoTime();
        try {
            String line = in.readLine();
            checkIdle(started);
            if (line == null) {
                throw new Cancelled();
            }
            if (line.trim().equalsIgnoreCase("cancel")) {
                throw new Cancelled();
            }
            return line;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * True when stdin/stdout are a real terminal. On JDK 22+ System.console() is non-null even when input
     * is piped, so Console.isTerminal() (looked up reflectively; the code targets Java 21) decides.
     */
    public static boolean interactive() {
        Console console = System.console();
        if (console == null) {
            return false;
        }
        try {
            return (Boolean) Console.class.getMethod("isTerminal").invoke(console);
        } catch (ReflectiveOperationException e) {
            return true;
        }
    }

    /** Masked password input when a real console is attached; visible input otherwise (with a warning). */
    public String readPassword(String prompt) {
        Console console = interactive() ? System.console() : null;
        if (console != null) {
            long started = System.nanoTime();
            char[] pw = console.readPassword(prompt);
            checkIdle(started);
            if (pw == null) {
                throw new Cancelled();
            }
            String value = new String(pw);
            java.util.Arrays.fill(pw, '\0');
            return value;
        }
        warn("No interactive console detected: the password will be visible while you type.");
        return readLine(prompt);
    }

    public <T> T read(String prompt, Function<String, T> parser) {
        while (true) {
            String raw = readLine(prompt);
            try {
                return parser.apply(raw);
            } catch (ValidationException e) {
                error(e.fieldErrors().isEmpty() ? e.getMessage() : String.join("; ", e.fieldErrors().values()));
            } catch (IllegalArgumentException | DateTimeParseException e) {
                error("Invalid value: " + e.getMessage());
            }
        }
    }

    public String readRequired(String prompt) {
        return read(prompt, s -> {
            if (s.isBlank()) {
                throw new IllegalArgumentException("a value is required");
            }
            return s.trim();
        });
    }

    public String readOptional(String prompt) {
        String s = readLine(prompt);
        return s.isBlank() ? null : s.trim();
    }

    public int readInt(String prompt, int min, int max) {
        return read(prompt, s -> {
            if (!s.trim().matches("^-?[0-9]{1,9}$")) {
                throw new IllegalArgumentException("enter a whole number");
            }
            int v = Integer.parseInt(s.trim());
            if (v < min || v > max) {
                throw new IllegalArgumentException("enter a number from " + min + " to " + max);
            }
            return v;
        });
    }

    public long readLong(String prompt) {
        return read(prompt, s -> {
            if (!s.trim().matches("^[0-9]{1,18}$")) {
                throw new IllegalArgumentException("enter a numeric id");
            }
            return Long.parseLong(s.trim());
        });
    }

    public BigDecimal readMoney(String prompt, boolean zeroAllowed) {
        return read(prompt, s -> ApplicationService.parseMoney("amount", s, zeroAllowed));
    }

    public int readTenure(String prompt) {
        return read(prompt, ApplicationService::parseTenure);
    }

    public LocalDate readDate(String prompt) {
        return read(prompt, s -> LocalDate.parse(s.trim()));
    }

    public LocalDate readOptionalDate(String prompt) {
        return read(prompt, s -> s.isBlank() ? null : LocalDate.parse(s.trim()));
    }

    public <E extends Enum<E>> E readEnum(String prompt, Class<E> type) {
        return read(prompt, s -> Enum.valueOf(type, s.trim().toUpperCase(Locale.ROOT)));
    }

    public <E extends Enum<E>> E readOptionalEnum(String prompt, Class<E> type) {
        return read(prompt, s -> s.isBlank() ? null : Enum.valueOf(type, s.trim().toUpperCase(Locale.ROOT)));
    }

    public String readChoice(String prompt, List<String> choices) {
        return read(prompt, s -> {
            String v = s.trim().toUpperCase(Locale.ROOT);
            if (!choices.contains(v)) {
                throw new IllegalArgumentException("choose one of " + choices);
            }
            return v;
        });
    }

    public boolean confirm(String prompt) {
        return readChoice(prompt + " [Y/N]: ", List.of("Y", "N", "YES", "NO")).startsWith("Y");
    }

    public void pause() {
        readLine(dim("Press Enter to continue..."));
    }
}
