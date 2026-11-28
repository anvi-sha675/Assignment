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

// console input helpers, every read asks again until the value is ok
public final class ConsoleIO {
    public static final String RESET = "\u001B[0m";
    private final BufferedReader in;
    private final PrintStream out;
    private final boolean color;
    private volatile Duration idleLimit;

    public static final class SessionExpired extends RuntimeException {
        public SessionExpired() {
            super("session expired", null, false, false);
        }
    }

    public static final class Cancelled extends RuntimeException {
        public Cancelled() {
            super("cancelled", null, false, false);
        }
    }

    // on a real terminal every read (normal and hidden) goes through System.console(), so there is only one
    // reader and it uses the terminal's own encoding; piped input falls back to System.in as UTF-8
    private final Console console;
    private boolean warnedVisible;

    public ConsoleIO(boolean color) {
        this.console = interactive() ? System.console() : null;
        this.in = console == null ? new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)) : null;
        this.out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        this.color = color;
    }

    // must run before anything touches System.console(): use the JDK's plain console instead of the
    // JLine based one, so the terminal keeps its normal line editing (backspace) and hides passwords
    public static void useBuiltInConsole() {
        if (System.getProperty("jdk.console") == null) {
            System.setProperty("jdk.console", "java.base");
        }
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
        String line;
        try {
            line = clean(console != null ? console.readLine() : in.readLine());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        checkIdle(started);
        if (line == null || line.trim().equalsIgnoreCase("cancel")) {
            throw new Cancelled();
        }
        return line;
    }

    // on newer JDKs System.console() is not null even when input is piped, so check isTerminal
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

    // hides the password on a real terminal, otherwise falls back to a normal read
    public String readPassword(String prompt) {
        if (console != null) {
            out.print(prompt);
            out.flush();
            long started = System.nanoTime();
            char[] pw = console.readPassword();
            checkIdle(started);
            if (pw == null) {
                throw new Cancelled();
            }
            String value = clean(new String(pw));
            java.util.Arrays.fill(pw, '\0');
            if (value.trim().equalsIgnoreCase("cancel")) {
                throw new Cancelled();
            }
            return value;
        }
        if (!warnedVisible) {
            warn("No interactive console detected: hidden fields will be visible while you type.");
            warnedVisible = true;
        }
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
        return read(prompt, ConsoleIO::parseDate);
    }

    public LocalDate readOptionalDate(String prompt) {
        return read(prompt, s -> s.isBlank() ? null : parseDate(s));
    }

    // some terminals send backspace / arrow keys as raw characters instead of editing the line,
    // so apply backspace here and drop escape sequences and other control characters
    static String clean(String line) {
        if (line == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(line.length());
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '\b' || ch == '\u007f') {
                if (sb.length() > 0) {
                    sb.setLength(sb.length() - 1);
                }
            } else if (ch == '\u001b') {
                // skip ESC [ ... letter  or  ESC O letter (arrow keys, delete, home, end)
                if (i + 1 < line.length() && (line.charAt(i + 1) == '[' || line.charAt(i + 1) == 'O')) {
                    i += 2;
                    while (i < line.length() && !Character.isLetter(line.charAt(i)) && line.charAt(i) != '~') {
                        i++;
                    }
                }
            } else if (ch == '\t') {
                sb.append(' ');
            } else if (!Character.isISOControl(ch) && Character.getType(ch) != Character.FORMAT) {
                // FORMAT drops zero width spaces and BOMs that come along when text is pasted
                sb.append(ch);
            }
        }
        // NFKC turns non-breaking spaces into spaces and full width digits/letters into normal ones
        String s = java.text.Normalizer.normalize(sb, java.text.Normalizer.Form.NFKC);
        return s.replace('‘', '\'').replace('’', '\'').replace('“', '"').replace('”', '"')
                .replace('–', '-').replace('—', '-');
    }

    // accepts 2006-10-05, 2006-10-5, 2006/10/5 and also 05-10-2006 (day first)
    static LocalDate parseDate(String raw) {
        String s = raw.trim();
        String[] p = s.split("[-/.]");
        if (p.length != 3 || !s.matches("[0-9]{1,4}[-/.][0-9]{1,2}[-/.][0-9]{1,4}")) {
            throw new IllegalArgumentException("enter the date as yyyy-MM-dd, e.g. 2006-10-05 (got \"" + s + "\")");
        }
        int y;
        int m = Integer.parseInt(p[1]);
        int d;
        if (p[0].length() == 4) {
            y = Integer.parseInt(p[0]);
            d = Integer.parseInt(p[2]);
        } else if (p[2].length() == 4) {
            y = Integer.parseInt(p[2]);
            d = Integer.parseInt(p[0]);
        } else {
            throw new IllegalArgumentException("the year needs 4 digits, e.g. 2006-10-05 (got \"" + s + "\")");
        }
        if (m < 1 || m > 12) {
            throw new IllegalArgumentException("month must be 1 to 12 (got " + m + ")");
        }
        int maxDay = java.time.YearMonth.of(y, m).lengthOfMonth();
        if (d < 1 || d > maxDay) {
            throw new IllegalArgumentException("day must be 1 to " + maxDay + " for that month (got " + d + ")");
        }
        return LocalDate.of(y, m, d);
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
