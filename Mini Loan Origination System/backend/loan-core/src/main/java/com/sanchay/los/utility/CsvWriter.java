package com.sanchay.los.utility;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * RFC 4180 CSV writer: CRLF line endings, fields quoted when they contain a comma, quote, CR or LF,
 * embedded quotes doubled. Files start with a UTF-8 BOM so Excel opens them correctly.
 * Values that start with = + - @ are prefixed with an apostrophe to stop CSV formula injection.
 */
public final class CsvWriter {
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private CsvWriter() {
    }

    /** Writes to a temp file in the same directory, then atomically moves it into place. */
    public static Path writeAtomically(Path target, List<String> header, List<List<String>> rows) {
        try {
            Files.createDirectories(target.toAbsolutePath().getParent());
            Path tmp = Files.createTempFile(target.toAbsolutePath().getParent(), ".tmp-", ".csv");
            try {
                try (OutputStream out = Files.newOutputStream(tmp)) {
                    write(out, header, rows);
                }
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not write CSV " + target.getFileName(), e);
        }
    }

    /** Streams CSV (with BOM) to any output stream, e.g. an HTTP response. */
    public static void write(OutputStream out, List<String> header, List<List<String>> rows) throws IOException {
        out.write(UTF8_BOM);
        Writer w = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writeRow(w, header);
        for (List<String> row : rows) {
            writeRow(w, row);
        }
        w.flush();
    }

    private static void writeRow(Writer w, List<String> fields) throws IOException {
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                w.write(',');
            }
            w.write(escape(fields.get(i)));
        }
        w.write("\r\n");
    }

    static String escape(String raw) {
        if (raw == null) {
            return "";
        }
        String v = raw;
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0 && !looksNumeric(v)) {
            v = "'" + v;
        }
        boolean quote = v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0;
        if (!quote) {
            return v;
        }
        return '"' + v.replace("\"", "\"\"") + '"';
    }

    private static boolean looksNumeric(String v) {
        return v.matches("-?[0-9][0-9,]*(\\.[0-9]+)?");
    }
}
