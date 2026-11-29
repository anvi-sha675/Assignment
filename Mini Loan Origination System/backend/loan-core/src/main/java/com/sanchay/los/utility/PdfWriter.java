package com.sanchay.los.utility;

import com.lowagie.text.Chunk;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

/**
 * Thin builder over OpenPDF for the bank's documents: ink header band, hairline-ruled key/value
 * sections and tables. Uses the standard Helvetica / Courier fonts (amounts are prefixed "INR").
 */
public final class PdfWriter {
    public static final Color INK = new Color(0x0E, 0x1A, 0x2B);
    public static final Color BRASS = new Color(0xB7, 0x86, 0x2C);
    public static final Color LINE = new Color(0xE3, 0xDE, 0xD3);
    public static final Color PAPER = new Color(0xF6, 0xF4, 0xEF);
    public static final Color MUTED = new Color(0x5B, 0x66, 0x76);
    public static final Color BRICK = new Color(0xA2, 0x3B, 0x2A);
    public static final Color FOREST = new Color(0x2F, 0x6B, 0x3A);

    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, Color.WHITE);
    private static final Font SUBTITLE = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, new Color(0xD8, 0xD2, 0xC4));
    private static final Font SECTION = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, INK);
    private static final Font LABEL = FontFactory.getFont(FontFactory.HELVETICA, 8, MUTED);
    private static final Font VALUE = FontFactory.getFont(FontFactory.HELVETICA, 9.5f, INK);
    private static final Font MONO = FontFactory.getFont(FontFactory.COURIER_BOLD, 9.5f, INK);
    private static final Font SMALL = FontFactory.getFont(FontFactory.HELVETICA, 7.5f, MUTED);
    private static final Font TH = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, INK);
    private static final Font TD = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, INK);

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final Document doc = new Document(PageSize.A4, 42, 42, 36, 42);

    public PdfWriter(String title, String subtitle, String brand) {
        try {
            com.lowagie.text.pdf.PdfWriter w = com.lowagie.text.pdf.PdfWriter.getInstance(doc, out);
            w.setPdfVersion(com.lowagie.text.pdf.PdfWriter.VERSION_1_7);
            doc.addTitle(title);
            doc.addCreator(brand);
            doc.open();
            PdfPTable band = new PdfPTable(new float[]{3f, 2f});
            band.setWidthPercentage(100);
            PdfPCell left = new PdfPCell();
            left.setBackgroundColor(INK);
            left.setBorder(Rectangle.NO_BORDER);
            left.setPadding(12);
            left.addElement(new Paragraph(brand.toUpperCase(), FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, BRASS)));
            left.addElement(new Paragraph(title, TITLE));
            PdfPCell right = new PdfPCell();
            right.setBackgroundColor(INK);
            right.setBorder(Rectangle.NO_BORDER);
            right.setPadding(12);
            right.setHorizontalAlignment(Element.ALIGN_RIGHT);
            Paragraph sub = new Paragraph(subtitle, SUBTITLE);
            sub.setAlignment(Element.ALIGN_RIGHT);
            right.addElement(sub);
            band.addCell(left);
            band.addCell(right);
            doc.add(band);
            PdfPTable rule = new PdfPTable(1);
            rule.setWidthPercentage(100);
            PdfPCell brass = new PdfPCell(new Phrase(" "));
            brass.setFixedHeight(3);
            brass.setBackgroundColor(BRASS);
            brass.setBorder(Rectangle.NO_BORDER);
            rule.addCell(brass);
            doc.add(rule);
        } catch (DocumentException e) {
            throw new IllegalStateException("Could not start PDF", e);
        }
    }

    /** Section heading followed by a 2-column grid of label/value pairs. Keys ending in "#" render in mono. */
    public PdfWriter section(String heading, Map<String, String> fields) {
        heading(heading);
        PdfPTable t = new PdfPTable(4);
        t.setWidthPercentage(100);
        try {
            t.setWidths(new float[]{1.3f, 2f, 1.3f, 2f});
        } catch (DocumentException e) {
            throw new IllegalStateException(e);
        }
        int n = 0;
        for (Map.Entry<String, String> f : fields.entrySet()) {
            boolean mono = f.getKey().endsWith("#");
            String label = mono ? f.getKey().substring(0, f.getKey().length() - 1) : f.getKey();
            t.addCell(cell(new Phrase(label, LABEL), false));
            t.addCell(cell(new Phrase(f.getValue() == null || f.getValue().isBlank() ? "-" : f.getValue(), mono ? MONO : VALUE), false));
            n++;
        }
        if (n % 2 == 1) {
            t.addCell(cell(new Phrase(""), false));
            t.addCell(cell(new Phrase(""), false));
        }
        add(t);
        return this;
    }

    /** Table with a header row. Columns listed in rightAligned are right-aligned (amounts). */
    public PdfWriter table(String heading, List<String> header, List<List<String>> rows, List<Integer> rightAligned) {
        heading(heading);
        PdfPTable t = new PdfPTable(header.size());
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        for (int i = 0; i < header.size(); i++) {
            PdfPCell h = cell(new Phrase(header.get(i), TH), true);
            h.setBackgroundColor(PAPER);
            if (rightAligned.contains(i)) {
                h.setHorizontalAlignment(Element.ALIGN_RIGHT);
            }
            t.addCell(h);
        }
        for (List<String> row : rows) {
            for (int i = 0; i < row.size(); i++) {
                PdfPCell c = cell(new Phrase(row.get(i), TD), true);
                if (rightAligned.contains(i)) {
                    c.setHorizontalAlignment(Element.ALIGN_RIGHT);
                }
                t.addCell(c);
            }
        }
        add(t);
        return this;
    }

    /** Highlighted statement line (e.g. decision). */
    public PdfWriter callout(String text, Color color) {
        PdfPTable t = new PdfPTable(1);
        t.setWidthPercentage(100);
        t.setSpacingBefore(10);
        PdfPCell c = new PdfPCell(new Phrase(text, FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, color)));
        c.setBorder(Rectangle.LEFT);
        c.setBorderWidthLeft(3);
        c.setBorderColorLeft(color);
        c.setPadding(8);
        c.setBackgroundColor(PAPER);
        t.addCell(c);
        add(t);
        return this;
    }

    public PdfWriter note(String text) {
        Paragraph p = new Paragraph(text, SMALL);
        p.setSpacingBefore(6);
        add(p);
        return this;
    }

    /** Signature blocks. */
    public PdfWriter signatures(List<String> roles) {
        PdfPTable t = new PdfPTable(roles.size());
        t.setWidthPercentage(100);
        t.setSpacingBefore(28);
        for (String r : roles) {
            PdfPCell c = new PdfPCell();
            c.setBorder(Rectangle.TOP);
            c.setBorderColor(INK);
            c.setPaddingTop(4);
            c.addElement(new Paragraph(r, SMALL));
            PdfPCell spacer = new PdfPCell(c);
            t.addCell(spacer);
        }
        add(t);
        return this;
    }

    public byte[] finish() {
        doc.close();
        return out.toByteArray();
    }

    private void heading(String text) {
        Paragraph p = new Paragraph();
        p.setSpacingBefore(12);
        p.setSpacingAfter(4);
        p.add(new Chunk(text.toUpperCase(), SECTION));
        add(p);
    }

    private static PdfPCell cell(Phrase p, boolean ruled) {
        PdfPCell c = new PdfPCell(p);
        c.setBorder(ruled ? Rectangle.BOTTOM : Rectangle.BOTTOM);
        c.setBorderColor(LINE);
        c.setBorderWidth(0.6f);
        c.setPaddingTop(4);
        c.setPaddingBottom(5);
        c.setPaddingLeft(3);
        c.setPaddingRight(3);
        return c;
    }

    private void add(Element e) {
        try {
            doc.add(e);
        } catch (DocumentException ex) {
            throw new IllegalStateException("Could not write PDF", ex);
        }
    }
}
