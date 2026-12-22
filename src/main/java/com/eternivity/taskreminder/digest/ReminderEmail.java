package com.eternivity.taskreminder.digest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static com.eternivity.taskreminder.digest.DigestEmail.esc;

/** The email for reminders the app has not shown. Task text is the user's own, so it is HTML-escaped. */
final class ReminderEmail {

    /** One reminder: its task's title, category (or null) and due time (or null). */
    record Item(String title, String category, Instant dueAt) {}

    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final int SUBJECT_LENGTH = 120;

    private final List<Item> items;
    private final LocalDate today;
    private final ZoneId zone;
    private final String appUrl;

    /** Items are stacked by category, A to Z, those without one last. */
    ReminderEmail(List<Item> items, Instant now, ZoneId zone, String appUrl) {
        this.items = items.stream()
                .sorted(Comparator.comparing(Item::category, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
        this.today = now.atZone(zone).toLocalDate();
        this.zone = zone;
        this.appUrl = appUrl;
    }

    String subject() {
        if (items.size() == 1) return "Reminder: " + items.get(0).title();
        String s = items.size() + " reminders: " + String.join(", ", items.stream().map(Item::title).toList());
        return s.length() <= SUBJECT_LENGTH ? s : s.substring(0, SUBJECT_LENGTH - 1) + "…";
    }

    String html() {
        StringBuilder b = new StringBuilder(2048);
        b.append("<!DOCTYPE html><html><body style=\"margin:0;padding:0;background:#f4f5f5;\">")
         .append("<div style=\"max-width:560px;margin:0 auto;padding:24px 16px;font-family:-apple-system,Segoe UI,Roboto,Arial,sans-serif;color:#1d2321;\">")
         .append("<p style=\"margin:0 0 4px;font-size:13px;color:#5f6b68;\">Task Reminder</p>")
         .append("<h1 style=\"margin:0 0 20px;font-size:20px;font-weight:600;\">")
         .append(items.size() == 1 ? "Reminder" : items.size() + " reminders").append("</h1>")
         .append("<div style=\"background:#ffffff;border:1px solid #e3e6e5;border-radius:12px;padding:4px 20px;\">");
        boolean first = true;
        for (Item item : items) {
            b.append("<div style=\"padding:14px 0;").append(first ? "" : "border-top:1px solid #eef0ef;").append("\">")
             .append("<div style=\"font-size:16px;font-weight:600;\">").append(esc(item.title())).append("</div>");
            String meta = meta(item);
            if (!meta.isEmpty()) {
                b.append("<div style=\"margin-top:4px;font-size:13px;color:").append(overdue(item) ? "#b3261e" : "#5f6b68")
                 .append(";\">").append(esc(meta)).append("</div>");
            }
            b.append("</div>");
            first = false;
        }
        b.append("</div>")
         .append("<p style=\"margin:20px 0;\"><a href=\"").append(esc(appUrl)).append("\" style=\"display:inline-block;background:#0d7466;color:#ffffff;text-decoration:none;font-size:14px;font-weight:600;padding:10px 16px;border-radius:8px;\">Open Task Reminder</a></p>")
         .append("<p style=\"margin:0;font-size:12px;color:#8a9491;\">You get this email for reminders you set, when Task Reminder is not open to show them. ")
         .append("To stop these emails, turn off reminder emails in <a href=\"").append(esc(appUrl)).append("/profile\" style=\"color:#5f6b68;\">your profile</a>.</p>")
         .append("</div></body></html>");
        return b.toString();
    }

    /** Plain-text part, for mail apps that do not show HTML. */
    String text() {
        StringBuilder b = new StringBuilder(items.size() == 1 ? "Reminder" : items.size() + " reminders").append("\n\n");
        for (Item item : items) {
            b.append("- ").append(item.title());
            String meta = meta(item);
            if (!meta.isEmpty()) b.append(" (").append(meta).append(")");
            b.append("\n");
        }
        return b.append("\nOpen Task Reminder: ").append(appUrl)
                .append("\nTo stop these emails, turn them off in your profile: ").append(appUrl).append("/profile\n").toString();
    }

    private boolean overdue(Item item) {
        return item.dueAt() != null && item.dueAt().atZone(zone).toLocalDate().isBefore(today);
    }

    /** "Office · Due Today 6:00 PM", either part left out when missing. */
    private String meta(Item item) {
        String due = item.dueAt() == null ? null : (overdue(item) ? "Overdue, " : "Due ") + when(item.dueAt());
        if (item.category() == null) return due == null ? "" : due;
        return due == null ? item.category() : item.category() + " · " + due;
    }

    private String when(Instant at) {
        ZonedDateTime local = at.atZone(zone);
        LocalDate day = local.toLocalDate();
        String time = local.format(TIME);
        if (day.equals(today)) return "today " + time;
        if (day.equals(today.minusDays(1))) return "yesterday " + time;
        if (day.equals(today.plusDays(1))) return "tomorrow " + time;
        return local.format(SHORT_DAY) + ", " + time;
    }
}
