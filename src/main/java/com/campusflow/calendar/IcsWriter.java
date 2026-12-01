package com.campusflow.calendar;

import com.campusflow.calendar.CalendarDtos.CalendarEventDTO;
import com.campusflow.shared.DeadlinePolicy;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Minimal RFC 5545 writer: CRLF line ends, TEXT escaping, 75-octet line folding, Asia/Almaty time zone. */
final class IcsWriter {

    static final String CRLF = "\r\n";
    static final int MAX_LINE_OCTETS = 75;
    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter LOCAL_DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss").withZone(
        DeadlinePolicy.ALMATY
    );
    private static final DateTimeFormatter UTC_DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(
        java.time.ZoneOffset.UTC
    );

    private IcsWriter() {}

    static byte[] write(List<CalendarEventDTO> events, String lang, Instant generatedAt) {
        StringBuilder out = new StringBuilder();
        appendFolded(out, "BEGIN:VCALENDAR");
        appendFolded(out, "VERSION:2.0");
        appendFolded(out, "PRODID:-//CampusFlow//Deadlines Calendar//EN");
        appendFolded(out, "CALSCALE:GREGORIAN");
        appendFolded(out, "METHOD:PUBLISH");
        appendFolded(out, "X-WR-CALNAME:CampusFlow");
        appendFolded(out, "X-WR-TIMEZONE:Asia/Almaty");
        appendFolded(out, "BEGIN:VTIMEZONE");
        appendFolded(out, "TZID:Asia/Almaty");
        appendFolded(out, "BEGIN:STANDARD");
        appendFolded(out, "DTSTART:19700101T000000");
        appendFolded(out, "TZOFFSETFROM:+0500");
        appendFolded(out, "TZOFFSETTO:+0500");
        appendFolded(out, "TZNAME:+05");
        appendFolded(out, "END:STANDARD");
        appendFolded(out, "END:VTIMEZONE");
        String stamp = UTC_DATE_TIME.format(generatedAt);
        for (CalendarEventDTO event : events) {
            appendFolded(out, "BEGIN:VEVENT");
            appendFolded(out, "UID:" + uid(event));
            appendFolded(out, "DTSTAMP:" + stamp);
            if (event.allDay()) {
                appendFolded(out, "DTSTART;VALUE=DATE:" + DATE.format(event.date()));
                appendFolded(out, "DTEND;VALUE=DATE:" + DATE.format(event.date().plusDays(1)));
            } else {
                appendFolded(out, "DTSTART;TZID=Asia/Almaty:" + LOCAL_DATE_TIME.format(event.startsAt()));
                appendFolded(out, "DTEND;TZID=Asia/Almaty:" + LOCAL_DATE_TIME.format(event.endsAt()));
            }
            appendFolded(out, "SUMMARY:" + escape(summary(event, lang)));
            String description = description(event, lang);
            if (!description.isEmpty()) appendFolded(out, "DESCRIPTION:" + escape(description));
            if (event.location() != null && !event.location().isBlank()) {
                appendFolded(out, "LOCATION:" + escape(event.location()));
            }
            appendFolded(out, "TRANSP:" + (event.allDay() ? "TRANSPARENT" : "OPAQUE"));
            appendFolded(out, "END:VEVENT");
        }
        appendFolded(out, "END:VCALENDAR");
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    static String uid(CalendarEventDTO event) {
        return event.id().toLowerCase(java.util.Locale.ROOT) + "@campusflow";
    }

    /** RFC 5545 section 3.3.11 TEXT escaping; stray control characters are dropped. */
    static String escape(String value) {
        if (value == null) return "";
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case ';' -> sb.append("\\;");
                case ',' -> sb.append("\\,");
                case '\n' -> sb.append("\\n");
                case '\r' -> {
                    if (i + 1 < value.length() && value.charAt(i + 1) == '\n') i++;
                    sb.append("\\n");
                }
                case '\t' -> sb.append(' ');
                default -> {
                    if (c >= 0x20 && c != 0x7f) sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    /** Appends one content line, folded so every physical line is at most 75 octets (UTF-8) without splitting a character. */
    static void appendFolded(StringBuilder out, String line) {
        int octets = 0;
        int limit = MAX_LINE_OCTETS;
        int i = 0;
        while (i < line.length()) {
            int codePoint = line.codePointAt(i);
            int size = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8).length;
            if (octets + size > limit) {
                out.append(CRLF).append(' ');
                octets = 0;
                limit = MAX_LINE_OCTETS - 1;
            }
            out.appendCodePoint(codePoint);
            octets += size;
            i += Character.charCount(codePoint);
        }
        out.append(CRLF);
    }

    private static String summary(CalendarEventDTO event, String lang) {
        String prefix = prefix(event, lang);
        return prefix + event.title();
    }

    private static String description(CalendarEventDTO event, String lang) {
        String project = switch (lang) {
            case "ru" -> "Проект: ";
            case "kk" -> "Жоба: ";
            default -> "Project: ";
        };
        if (event.projectTitle() == null || event.projectTitle().isBlank()) return "";
        return project + event.projectTitle();
    }

    private static String prefix(CalendarEventDTO event, String lang) {
        return switch (lang) {
            case "ru" -> switch (event.type()) {
                case PROJECT_DEADLINE -> "Дедлайн проекта: ";
                case MILESTONE_DEADLINE -> "Дедлайн этапа: ";
                case TASK_DEADLINE -> "Дедлайн задачи: ";
                case CONSULTATION -> "Консультация: ";
                case PREDEFENSE -> "Предзащита: ";
            };
            case "kk" -> switch (event.type()) {
                case PROJECT_DEADLINE -> "Жоба мерзімі: ";
                case MILESTONE_DEADLINE -> "Кезең мерзімі: ";
                case TASK_DEADLINE -> "Тапсырма мерзімі: ";
                case CONSULTATION -> "Кеңес: ";
                case PREDEFENSE -> "Алдын ала қорғау: ";
            };
            default -> switch (event.type()) {
                case PROJECT_DEADLINE -> "Project deadline: ";
                case MILESTONE_DEADLINE -> "Milestone deadline: ";
                case TASK_DEADLINE -> "Task deadline: ";
                case CONSULTATION -> "Consultation: ";
                case PREDEFENSE -> "Pre-defense: ";
            };
        };
    }
}
