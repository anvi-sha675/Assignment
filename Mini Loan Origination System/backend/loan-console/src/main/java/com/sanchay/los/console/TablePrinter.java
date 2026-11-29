package com.sanchay.los.console;

import java.util.ArrayList;
import java.util.List;

/**
 * Box-drawn tables for the console. Columns flagged as numeric are right-aligned (amounts are
 * passed in already formatted with Indian grouping). ANSI colour codes are ignored when measuring width.
 */
public final class TablePrinter {
    private final List<String> headers;
    private final boolean[] numeric;
    private final List<List<String>> rows = new ArrayList<>();
    private List<String> footer;

    public TablePrinter(List<String> headers, boolean... numeric) {
        this.headers = List.copyOf(headers);
        this.numeric = new boolean[headers.size()];
        for (int i = 0; i < numeric.length && i < this.numeric.length; i++) {
            this.numeric[i] = numeric[i];
        }
    }

    public TablePrinter row(String... cells) {
        List<String> r = new ArrayList<>();
        for (String c : cells) {
            r.add(c == null ? "" : c);
        }
        rows.add(r);
        return this;
    }

    public TablePrinter footer(String... cells) {
        footer = List.of(cells);
        return this;
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    static int visible(String s) {
        return s.replaceAll("\u001B\\[[0-9;]*m", "").length();
    }

    public String render() {
        int n = headers.size();
        int[] w = new int[n];
        for (int i = 0; i < n; i++) {
            w[i] = visible(headers.get(i));
        }
        List<List<String>> all = new ArrayList<>(rows);
        if (footer != null) {
            all.add(footer);
        }
        for (List<String> r : all) {
            for (int i = 0; i < n && i < r.size(); i++) {
                w[i] = Math.max(w[i], Math.min(60, visible(r.get(i))));
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(line('┌', '┬', '┐', w));
        sb.append(cells(headers, w, true));
        sb.append(line('├', '┼', '┤', w));
        for (List<String> r : rows) {
            sb.append(cells(r, w, false));
        }
        if (footer != null) {
            sb.append(line('├', '┼', '┤', w));
            sb.append(cells(footer, w, false));
        }
        sb.append(line('└', '┴', '┘', w));
        return sb.toString();
    }

    private static String line(char l, char m, char r, int[] w) {
        StringBuilder sb = new StringBuilder().append(l);
        for (int i = 0; i < w.length; i++) {
            sb.append("─".repeat(w[i] + 2)).append(i == w.length - 1 ? r : m);
        }
        return sb.append('\n').toString();
    }

    private String cells(List<String> r, int[] w, boolean header) {
        StringBuilder sb = new StringBuilder("│");
        for (int i = 0; i < w.length; i++) {
            String v = i < r.size() ? r.get(i) : "";
            if (visible(v) > 60) {
                v = v.substring(0, 59) + "…";
            }
            int pad = w[i] - visible(v);
            sb.append(' ');
            if (numeric[i] && !header) {
                sb.append(" ".repeat(pad)).append(v);
            } else {
                sb.append(v).append(" ".repeat(pad));
            }
            sb.append(" │");
        }
        return sb.append('\n').toString();
    }
}
