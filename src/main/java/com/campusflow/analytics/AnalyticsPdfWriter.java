package com.campusflow.analytics;

import com.campusflow.analytics.AnalyticsReport.Table;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/**
 * Renders an {@link AnalyticsReport} as an A4 landscape PDF with embedded DejaVu Sans (Bitstream Vera licence, see
 * {@code resources/fonts/DEJAVU-LICENSE.txt}), which covers Latin, Cyrillic and the Kazakh letters
 * Ә Ғ Қ Ң Ө Ұ Ү Һ І. Fonts are subset-embedded so a document stays small and does not depend on viewer fonts.
 */
final class AnalyticsPdfWriter {

    private static final String REGULAR_FONT = "/fonts/DejaVuSans.ttf";
    private static final String BOLD_FONT = "/fonts/DejaVuSans-Bold.ttf";
    private static final PDRectangle PAGE_SIZE = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
    private static final float MARGIN = 36f;
    private static final float BODY_SIZE = 8f;
    private static final float LEADING = 10.5f;
    private static final float PAD = 3f;
    private static final float FIRST_COLUMN_WEIGHT = 2.2f;
    private static final Color ACCENT = new Color(0x00, 0x2F, 0xA7);
    private static final Color HEADER_FILL = new Color(0xE8, 0xED, 0xFA);
    private static final Color RULE = new Color(0xC9, 0xCF, 0xE0);

    private final PDDocument document = new PDDocument();
    private final PDType0Font regular;
    private final PDType0Font bold;
    private final List<PDPage> pages = new ArrayList<>();
    private PDPageContentStream stream;
    private float y;

    private AnalyticsPdfWriter() throws IOException {
        regular = load(REGULAR_FONT);
        bold = load(BOLD_FONT);
    }

    static byte[] render(AnalyticsReport report, String lang) {
        try {
            AnalyticsPdfWriter writer = new AnalyticsPdfWriter();
            try (writer.document) {
                return writer.write(report, lang);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private PDType0Font load(String resource) throws IOException {
        try (InputStream in = AnalyticsPdfWriter.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Missing font resource " + resource);
            }
            return PDType0Font.load(document, in, true);
        }
    }

    private byte[] write(AnalyticsReport report, String lang) throws IOException {
        document.getDocumentInformation().setTitle(report.title());
        document.getDocumentInformation().setCreator("CampusFlow");
        newPage();
        text(bold, 16f, ACCENT, MARGIN, y - 16f, report.title());
        y -= 26f;
        for (String line : report.metaLines()) {
            for (String wrapped : wrap(line, regular, 9f, PAGE_SIZE.getWidth() - 2 * MARGIN)) {
                text(regular, 9f, Color.DARK_GRAY, MARGIN, y - 9f, wrapped);
                y -= 12f;
            }
        }
        y -= 6f;
        for (Table table : report.tables()) {
            drawTable(table);
        }
        stream.close();
        drawFooters(lang);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    private void newPage() throws IOException {
        if (stream != null) {
            stream.close();
        }
        PDPage page = new PDPage(PAGE_SIZE);
        document.addPage(page);
        pages.add(page);
        stream = new PDPageContentStream(document, page);
        y = PAGE_SIZE.getHeight() - MARGIN;
    }

    private void ensure(float height) throws IOException {
        if (y - height < MARGIN + 14f) {
            newPage();
        }
    }

    private void drawTable(Table table) throws IOException {
        float width = PAGE_SIZE.getWidth() - 2 * MARGIN;
        float[] widths = columnWidths(table.headers().size(), width);
        List<List<String>> headerLines = cellLines(table.headers(), widths, bold);
        float headerHeight = rowHeight(headerLines);
        List<List<String>> firstRow = table.rows().isEmpty() ? null : cellLines(table.rows().get(0), widths, regular);
        ensure(18f + headerHeight + (firstRow == null ? 0 : rowHeight(firstRow)));
        text(bold, 11f, Color.BLACK, MARGIN, y - 11f, table.heading());
        y -= 18f;
        drawRow(headerLines, widths, headerHeight, bold, true);
        for (List<String> row : table.rows()) {
            List<List<String>> lines = cellLines(row, widths, regular);
            float height = rowHeight(lines);
            if (y - height < MARGIN + 14f) {
                newPage();
                drawRow(headerLines, widths, headerHeight, bold, true);
            }
            drawRow(lines, widths, height, regular, false);
        }
        y -= 12f;
    }

    private static float[] columnWidths(int columns, float total) {
        float weightSum = columns > 1 ? FIRST_COLUMN_WEIGHT + (columns - 1) : 1f;
        float[] widths = new float[columns];
        for (int i = 0; i < columns; i++) {
            widths[i] = total * ((i == 0 && columns > 1 ? FIRST_COLUMN_WEIGHT : 1f) / weightSum);
        }
        return widths;
    }

    private List<List<String>> cellLines(List<String> cells, float[] widths, PDType0Font font) {
        List<List<String>> result = new ArrayList<>();
        for (int i = 0; i < widths.length; i++) {
            result.add(wrap(i < cells.size() ? cells.get(i) : "", font, BODY_SIZE, widths[i] - 2 * PAD));
        }
        return result;
    }

    private static float rowHeight(List<List<String>> cellLines) {
        int lines = 1;
        for (List<String> cell : cellLines) {
            lines = Math.max(lines, cell.size());
        }
        return lines * LEADING + 2 * PAD;
    }

    private void drawRow(List<List<String>> cellLines, float[] widths, float height, PDType0Font font, boolean header) throws IOException {
        if (header) {
            stream.setNonStrokingColor(HEADER_FILL);
            stream.addRect(MARGIN, y - height, PAGE_SIZE.getWidth() - 2 * MARGIN, height);
            stream.fill();
        }
        float x = MARGIN;
        for (int i = 0; i < widths.length; i++) {
            float lineY = y - PAD - BODY_SIZE;
            for (String line : cellLines.get(i)) {
                text(font, BODY_SIZE, Color.BLACK, x + PAD, lineY, line);
                lineY -= LEADING;
            }
            x += widths[i];
        }
        stream.setStrokingColor(RULE);
        stream.setLineWidth(0.5f);
        stream.moveTo(MARGIN, y - height);
        stream.lineTo(PAGE_SIZE.getWidth() - MARGIN, y - height);
        stream.stroke();
        y -= height;
    }

    private void text(PDType0Font font, float size, Color color, float x, float baseline, String value) throws IOException {
        if (value.isEmpty()) {
            return;
        }
        stream.beginText();
        stream.setNonStrokingColor(color);
        stream.setFont(font, size);
        stream.newLineAtOffset(x, baseline);
        stream.showText(value);
        stream.endText();
    }

    private void drawFooters(String lang) throws IOException {
        int total = pages.size();
        for (int i = 0; i < total; i++) {
            try (
                PDPageContentStream footer = new PDPageContentStream(document, pages.get(i), PDPageContentStream.AppendMode.APPEND, true)
            ) {
                String label = AnalyticsReportText.text(lang, "page") + " " + (i + 1) + " / " + total;
                float labelWidth = (regular.getStringWidth(label) / 1000f) * 8f;
                footer.beginText();
                footer.setNonStrokingColor(Color.GRAY);
                footer.setFont(regular, 8f);
                footer.newLineAtOffset(PAGE_SIZE.getWidth() - MARGIN - labelWidth, MARGIN - 14f);
                footer.showText(label);
                footer.endText();
            }
        }
    }

    /** Word wrap by measured width; words wider than the cell are broken by characters. Unsupported glyphs become '?'. */
    private List<String> wrap(String raw, PDType0Font font, float size, float maxWidth) {
        List<String> lines = new ArrayList<>();
        String clean = printable(raw, font);
        StringBuilder line = new StringBuilder();
        for (String word : clean.split(" ")) {
            if (word.isEmpty()) {
                continue;
            }
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (width(candidate, font, size) <= maxWidth) {
                line = new StringBuilder(candidate);
                continue;
            }
            if (!line.isEmpty()) {
                lines.add(line.toString());
                line = new StringBuilder();
            }
            String rest = word;
            while (width(rest, font, size) > maxWidth && rest.length() > 1) {
                int cut = rest.length() - 1;
                while (cut > 1 && width(rest.substring(0, cut), font, size) > maxWidth) {
                    cut--;
                }
                lines.add(rest.substring(0, cut));
                rest = rest.substring(cut);
            }
            line.append(rest);
        }
        if (!line.isEmpty() || lines.isEmpty()) {
            lines.add(line.toString());
        }
        return lines;
    }

    private static float width(String value, PDType0Font font, float size) {
        try {
            return (font.getStringWidth(value) / 1000f) * size;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Collapses whitespace/control characters and replaces code points the embedded font cannot encode. */
    private static String printable(String raw, PDType0Font font) {
        StringBuilder sb = new StringBuilder();
        raw.codePoints().forEach(cp -> {
            if (Character.isWhitespace(cp) || Character.isISOControl(cp)) {
                sb.append(' ');
                return;
            }
            String s = new String(Character.toChars(cp));
            try {
                font.encode(s);
                sb.append(s);
            } catch (IOException | IllegalArgumentException e) {
                sb.append('?');
            }
        });
        return sb.toString();
    }
}
