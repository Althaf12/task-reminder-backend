package com.eternivity.taskreminder.calendar;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Writes an iCalendar (RFC 5545) document: CRLF line ends, text escaped, lines folded at 75 bytes. */
public final class IcsWriter {

    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private IcsWriter() {}

    public static String write(List<CalendarEntry> entries, ZoneId zone, String uidDomain, Instant now) {
        StringBuilder out = new StringBuilder();
        line(out, "BEGIN:VCALENDAR");
        line(out, "VERSION:2.0");
        line(out, "PRODID:-//Eternivity//Task Reminder//EN");
        line(out, "CALSCALE:GREGORIAN");
        line(out, "METHOD:PUBLISH");
        line(out, "X-WR-CALNAME:Task Reminder");
        line(out, "X-WR-TIMEZONE:" + zone.getId());
        // Asks calendar apps to check for changes every hour
        line(out, "REFRESH-INTERVAL;VALUE=DURATION:PT1H");
        line(out, "X-PUBLISHED-TTL:PT1H");
        for (CalendarEntry e : entries) {
            line(out, "BEGIN:VEVENT");
            line(out, "UID:" + e.taskId() + "@" + uidDomain);
            line(out, "DTSTAMP:" + UTC.format(now));
            line(out, "DTSTART;TZID=" + zone.getId() + ":" + LOCAL.format(LocalDateTime.ofInstant(e.start(), zone)));
            line(out, "DTEND;TZID=" + zone.getId() + ":" + LOCAL.format(LocalDateTime.ofInstant(e.end(), zone)));
            line(out, "SUMMARY:" + text(e.title()));
            if (!e.description().isEmpty()) line(out, "DESCRIPTION:" + text(e.description()));
            if (e.rrule() != null) line(out, e.rrule());
            for (int minutes : e.alertMinutes()) {
                line(out, "BEGIN:VALARM");
                line(out, "ACTION:DISPLAY");
                line(out, "DESCRIPTION:" + text(e.title()));
                line(out, "TRIGGER:-PT" + minutes + "M");
                line(out, "END:VALARM");
            }
            line(out, "END:VEVENT");
        }
        line(out, "END:VCALENDAR");
        return out.toString();
    }

    static String text(String value) {
        return value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replace("\r\n", "\\n").replace("\n", "\\n").replace("\r", "\\n");
    }

    /** Appends a content line, folded so no physical line passes 75 bytes (never inside a character). */
    static void line(StringBuilder out, String content) {
        int bytes = 0;
        int limit = 75;
        for (int i = 0; i < content.length(); ) {
            int cp = content.codePointAt(i);
            int size = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > limit) {
                out.append("\r\n ");
                bytes = 1;
            }
            out.appendCodePoint(cp);
            bytes += size;
            i += Character.charCount(cp);
        }
        out.append("\r\n");
    }
}
