package com.campusflow.analytics;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Format-neutral tabular report (ANALYTICS-02) that is rendered as CSV (UTF-8 BOM, ';' separator, formula-neutralised
 * cells) or as PDF. All text is already localised by the builder.
 */
public record AnalyticsReport(String title, List<String> metaLines, List<Table> tables) {
    public record Table(String heading, List<String> headers, List<List<String>> rows) {}

    static final String UTF8_BOM = "﻿";
    static final char SEPARATOR = ';';

    /** Plain numbers such as 12, -3, +2.5, 40,5 or 7.5% cannot be interpreted as formulas and stay numeric in a sheet. */
    private static final Pattern NUMERIC = Pattern.compile("[+-]?\\d+([.,]\\d+)?%?");

    public byte[] toCsv() {
        StringBuilder csv = new StringBuilder(UTF8_BOM);
        appendRow(csv, List.of(title));
        for (String line : metaLines) {
            appendRow(csv, List.of(line));
        }
        for (Table table : tables) {
            csv.append("\r\n");
            appendRow(csv, List.of(table.heading()));
            appendRow(csv, table.headers());
            for (List<String> row : table.rows()) {
                appendRow(csv, row);
            }
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void appendRow(StringBuilder sb, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                sb.append(SEPARATOR);
            }
            sb.append(sanitizeCell(cells.get(i)));
        }
        sb.append("\r\n");
    }

    /**
     * Neutralises spreadsheet formula injection (cells starting with =, +, -, @, tab or CR get a leading apostrophe,
     * except plain numbers) and applies RFC 4180 quoting for the semicolon separator (commas need no quoting).
     */
    static String sanitizeCell(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        char first = raw.charAt(0);
        String value = raw;
        boolean dangerous = first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r';
        if (dangerous && !NUMERIC.matcher(raw).matches()) {
            value = "'" + raw;
        }
        boolean quote =
            value.indexOf(SEPARATOR) >= 0 ||
            value.indexOf('"') >= 0 ||
            value.indexOf('\n') >= 0 ||
            value.indexOf('\r') >= 0 ||
            value.startsWith(" ") ||
            value.endsWith(" ");
        return quote ? "\"" + value.replace("\"", "\"\"") + "\"" : value;
    }
}
