package com.eternivity.taskreminder.service;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * When a repeating task comes round again. The frontend has the same rules (src/tasks/recurrence.ts) for the
 * calendar's future occurrences; change both together.
 *
 * <p>The next occurrence follows the pattern from the due date, in the user's time zone, at the same time of
 * day. Occurrences already past are skipped, so a task done late moves to its next date still to come.
 */
public final class Recurrence {

    private Recurrence() {}

    public enum Unit { DAY, WEEK, MONTH, YEAR }

    public static final int MAX_EVERY = 365;

    /**
     * @param every    1 = every day/week/month/year, 2 = every other one, ...
     * @param weekdays WEEK only: the days of the week; empty or null means the due date's weekday
     * @param monthDay MONTH only: the day of the month (1-31); a short month uses its last day
     */
    public record Rule(Unit unit, int every, Set<DayOfWeek> weekdays, Integer monthDay) {
        public Rule {
            if (unit == null) throw new IllegalArgumentException("unit is required");
            if (every < 1 || every > MAX_EVERY) throw new IllegalArgumentException("every must be 1 to " + MAX_EVERY);
            if (monthDay != null && (monthDay < 1 || monthDay > 31)) throw new IllegalArgumentException("monthDay must be 1 to 31");
            weekdays = weekdays == null || weekdays.isEmpty() ? null : Set.copyOf(EnumSet.copyOf(weekdays));
        }
    }

    /** The first occurrence after due that is also after now. */
    public static Instant next(Rule rule, Instant due, Instant now, ZoneId zone) {
        LocalDateTime current = LocalDateTime.ofInstant(due, zone);
        for (int i = 0; i < 5000; i++) {
            current = step(rule, current);
            Instant at = current.atZone(zone).toInstant();
            if (at.isAfter(now)) return at;
        }
        throw new IllegalStateException("No next occurrence found");
    }

    private static LocalDateTime step(Rule rule, LocalDateTime from) {
        return switch (rule.unit()) {
            case DAY -> from.plusDays(rule.every());
            case WEEK -> rule.weekdays() == null ? from.plusWeeks(rule.every()) : nextWeekday(rule, from);
            case MONTH -> {
                int day = rule.monthDay() == null ? from.getDayOfMonth() : rule.monthDay();
                YearMonth month = YearMonth.from(from).plusMonths(rule.every());
                yield from.with(month.atDay(Math.min(day, month.lengthOfMonth())));
            }
            case YEAR -> from.plusYears(rule.every());
        };
    }

    /** The next listed weekday, in this week or in a week a multiple of every weeks on. */
    private static LocalDateTime nextWeekday(Rule rule, LocalDateTime from) {
        LocalDate anchor = from.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate day = from.toLocalDate();
        while (true) {
            day = day.plusDays(1);
            long weeks = ChronoUnit.WEEKS.between(anchor, day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
            if (weeks % rule.every() == 0 && rule.weekdays().contains(day.getDayOfWeek())) return from.with(day);
        }
    }

    /** The rule as an iCalendar RRULE line, for the calendar feed and Google Calendar. */
    public static String rrule(Rule rule) {
        StringBuilder s = new StringBuilder("RRULE:FREQ=").append(switch (rule.unit()) {
            case DAY -> "DAILY";
            case WEEK -> "WEEKLY";
            case MONTH -> "MONTHLY";
            case YEAR -> "YEARLY";
        });
        if (rule.every() > 1) s.append(";INTERVAL=").append(rule.every());
        if (rule.unit() == Unit.WEEK && rule.weekdays() != null) {
            s.append(";BYDAY=").append(rule.weekdays().stream().sorted()
                    .map(d -> d.name().substring(0, 2)).collect(Collectors.joining(",")));
        }
        if (rule.unit() == Unit.MONTH && rule.monthDay() != null) {
            int day = rule.monthDay();
            if (day <= 28) {
                s.append(";BYMONTHDAY=").append(day);
            } else {
                // The 29th to 31st: the last of the days from the 28th up to it that the month has
                s.append(";BYMONTHDAY=").append(IntStream.rangeClosed(28, day).mapToObj(String::valueOf)
                        .collect(Collectors.joining(","))).append(";BYSETPOS=-1");
            }
        }
        return s.toString();
    }
}
