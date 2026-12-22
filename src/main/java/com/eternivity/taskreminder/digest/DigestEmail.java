package com.eternivity.taskreminder.digest;

import com.eternivity.taskreminder.model.Task;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Builds the morning email. Task titles are the user's own text, so everything is HTML-escaped. */
final class DigestEmail {

    /** Longer lists are cut here, with a line saying how many more there are. */
    static final int MAX_ROWS = 30;

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    record Section(String title, List<Task> tasks) {}

    private final List<Section> sections;
    /** Sections are categories rather than days, so each row says when its task is due. */
    private final boolean byCategory;
    private final int overdueCount;
    private final int dueTodayCount;
    private final Instant startOfToday;
    private final LocalDate today;
    private final ZoneId zone;
    private final String appUrl;
    private final int total;

    /** openTasks must already be in display order (earliest due first, undated last). */
    DigestEmail(List<Task> openTasks, LocalDate today, ZoneId zone, String appUrl) {
        this.today = today;
        this.zone = zone;
        this.appUrl = appUrl;
        this.total = openTasks.size();
        this.startOfToday = today.atStartOfDay(zone).toInstant();
        Instant startOfTomorrow = today.plusDays(1).atStartOfDay(zone).toInstant();
        List<Task> overdue = new ArrayList<>(), dueToday = new ArrayList<>(), later = new ArrayList<>(), undated = new ArrayList<>();
        for (Task t : openTasks) {
            Instant due = t.getDueAt();
            if (due == null) undated.add(t);
            else if (due.isBefore(startOfToday)) overdue.add(t);
            else if (due.isBefore(startOfTomorrow)) dueToday.add(t);
            else later.add(t);
        }
        overdueCount = overdue.size();
        dueTodayCount = dueToday.size();
        byCategory = openTasks.stream().anyMatch(t -> t.getCategory() != null);
        sections = byCategory ? byCategory(openTasks)
                : List.of(new Section("Overdue", overdue), new Section("Due today", dueToday),
                        new Section("Coming up", later), new Section("No due date", undated));
    }

    /** One section per category, A to Z, each keeping the tasks' order; tasks without one come last. */
    private static List<Section> byCategory(List<Task> openTasks) {
        Map<String, List<Task>> groups = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<Task> none = new ArrayList<>();
        for (Task t : openTasks) {
            if (t.getCategory() == null) none.add(t);
            else groups.computeIfAbsent(t.getCategory(), c -> new ArrayList<>()).add(t);
        }
        List<Section> list = new ArrayList<>();
        groups.forEach((category, tasks) -> list.add(new Section(category, tasks)));
        list.add(new Section("No category", none));
        return list;
    }

    private boolean isOverdue(Task t) {
        return t.getDueAt() != null && t.getDueAt().isBefore(startOfToday);
    }

    String subject() {
        int overdue = overdueCount, dueToday = dueTodayCount;
        StringBuilder s = new StringBuilder(total == 1 ? "1 open task" : total + " open tasks");
        List<String> parts = new ArrayList<>();
        if (overdue > 0) parts.add(overdue + " overdue");
        if (dueToday > 0) parts.add(dueToday + " due today");
        if (!parts.isEmpty()) s.append(" (").append(String.join(", ", parts)).append(")");
        return s.append(" · ").append(today.format(SHORT_DAY)).toString();
    }

    String html() {
        StringBuilder b = new StringBuilder(4096);
        b.append("<!DOCTYPE html><html><body style=\"margin:0;padding:0;background:#f4f5f5;\">")
         .append("<div style=\"max-width:560px;margin:0 auto;padding:24px 16px;font-family:-apple-system,Segoe UI,Roboto,Arial,sans-serif;color:#1d2321;\">")
         .append("<p style=\"margin:0 0 4px;font-size:13px;color:#5f6b68;\">Task Reminder</p>")
         .append("<h1 style=\"margin:0 0 20px;font-size:20px;font-weight:600;\">").append(esc(today.format(DAY))).append("</h1>")
         .append("<div style=\"background:#ffffff;border:1px solid #e3e6e5;border-radius:12px;padding:8px 20px;\">");
        int shown = 0;
        for (Section section : sections) {
            if (section.tasks().isEmpty() || shown >= MAX_ROWS) continue;
            boolean overdueSection = !byCategory && section.title().equals("Overdue");
            b.append("<h2 style=\"margin:16px 0 4px;font-size:13px;font-weight:600;color:")
             .append(overdueSection ? "#b3261e" : "#5f6b68").append(";\">")
             .append(esc(section.title())).append(" · ").append(section.tasks().size()).append("</h2>")
             .append("<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" style=\"border-collapse:collapse;\">");
            for (Task t : section.tasks()) {
                if (shown++ >= MAX_ROWS) break;
                boolean overdue = isOverdue(t);
                b.append("<tr><td style=\"padding:8px 0;border-top:1px solid #eef0ef;font-size:15px;\">");
                if (t.getPriority() == Task.Priority.HIGH) {
                    b.append("<span style=\"color:#b3261e;font-weight:600;\" title=\"High priority\">! </span>");
                }
                b.append(esc(t.getTitle())).append("</td>")
                 .append("<td align=\"right\" style=\"padding:8px 0 8px 12px;border-top:1px solid #eef0ef;font-size:13px;white-space:nowrap;color:")
                 .append(overdue ? "#b3261e" : "#5f6b68").append(";\">")
                 .append(esc(byCategory && overdue ? "Overdue, " + when(t.getDueAt()) : when(t.getDueAt()))).append("</td></tr>");
            }
            b.append("</table>");
        }
        if (total > MAX_ROWS) {
            b.append("<p style=\"margin:12px 0 4px;font-size:13px;color:#5f6b68;\">and ")
             .append(total - MAX_ROWS).append(" more</p>");
        }
        b.append("<div style=\"height:12px;\"></div></div>")
         .append("<p style=\"margin:20px 0;\"><a href=\"").append(esc(appUrl)).append("\" style=\"display:inline-block;background:#0d7466;color:#ffffff;text-decoration:none;font-size:14px;font-weight:600;padding:10px 16px;border-radius:8px;\">Open Task Reminder</a></p>")
         .append("<p style=\"margin:0;font-size:12px;color:#8a9491;\">You get this email each morning while you have open tasks. ")
         .append("To stop it, turn off the daily email in <a href=\"").append(esc(appUrl)).append("/profile\" style=\"color:#5f6b68;\">your profile</a>.</p>")
         .append("</div></body></html>");
        return b.toString();
    }

    /** Plain-text part, for mail apps that do not show HTML. */
    String text() {
        StringBuilder b = new StringBuilder("Task Reminder, ").append(today.format(DAY)).append("\n");
        int shown = 0;
        for (Section section : sections) {
            if (section.tasks().isEmpty() || shown >= MAX_ROWS) continue;
            b.append("\n").append(section.title()).append(" (").append(section.tasks().size()).append(")\n");
            for (Task t : section.tasks()) {
                if (shown++ >= MAX_ROWS) break;
                b.append("- ").append(t.getPriority() == Task.Priority.HIGH ? "[high] " : "").append(t.getTitle());
                String when = when(t.getDueAt());
                if (byCategory && isOverdue(t)) when = "overdue, " + when;
                if (!when.isEmpty()) b.append(" (").append(when).append(")");
                b.append("\n");
            }
        }
        if (total > MAX_ROWS) b.append("and ").append(total - MAX_ROWS).append(" more\n");
        return b.append("\nOpen Task Reminder: ").append(appUrl)
                .append("\nTo stop this email, turn it off in your profile: ").append(appUrl).append("/profile\n").toString();
    }

    private String when(Instant due) {
        if (due == null) return "";
        ZonedDateTime local = due.atZone(zone);
        LocalDate day = local.toLocalDate();
        String time = local.format(TIME);
        if (day.equals(today)) return time;
        if (day.equals(today.minusDays(1))) return "Yesterday " + time;
        if (day.equals(today.plusDays(1))) return "Tomorrow " + time;
        return local.format(SHORT_DAY) + ", " + time;
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (char c : s.toCharArray()) {
            switch (c) {
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '&' -> b.append("&amp;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(c);
            }
        }
        return b.toString();
    }
}
