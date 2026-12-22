package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.service.Recurrence.Rule;
import com.eternivity.taskreminder.service.Recurrence.Unit;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecurrenceTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private static Instant at(String local) {
        return LocalDateTime.parse(local).atZone(IST).toInstant();
    }

    private static String local(Instant i) {
        return LocalDateTime.ofInstant(i, IST).toString();
    }

    @Test
    void dailyMovesOnByTheIntervalAndKeepsTheTime() {
        Rule every2Days = new Rule(Unit.DAY, 2, null, null);
        assertThat(local(Recurrence.next(every2Days, at("2026-12-22T09:00"), at("2026-12-22T10:00"), IST)))
                .isEqualTo("2026-12-24T09:00");
    }

    @Test
    void aLateCompletionSkipsTheMissedOccurrences() {
        Rule daily = new Rule(Unit.DAY, 1, null, null);
        // Due on the 20th, done on the 22nd at noon: the next is the 23rd, not the 21st or the 22nd
        assertThat(local(Recurrence.next(daily, at("2026-12-20T09:00"), at("2026-12-22T12:00"), IST)))
                .isEqualTo("2026-12-23T09:00");
    }

    @Test
    void weekdaysSkipTheWeekend() {
        Rule weekdays = new Rule(Unit.WEEK, 1, EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), null);
        // Friday 25 Dec 2026 -> Monday 28 Dec
        assertThat(local(Recurrence.next(weekdays, at("2026-12-25T08:00"), at("2026-12-25T08:30"), IST)))
                .isEqualTo("2026-12-28T08:00");
    }

    @Test
    void everyOtherWeekOnTwoDaysStaysInStep() {
        Rule rule = new Rule(Unit.WEEK, 2, EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), null);
        Instant mon = at("2026-12-21T18:00");
        Instant thu = Recurrence.next(rule, mon, mon, IST);
        assertThat(local(thu)).isEqualTo("2026-12-24T18:00");
        assertThat(local(Recurrence.next(rule, thu, thu, IST))).isEqualTo("2027-01-04T18:00");
    }

    @Test
    void weeklyWithoutDaysRepeatsOnTheSameWeekday() {
        Rule weekly = new Rule(Unit.WEEK, 1, null, null);
        assertThat(local(Recurrence.next(weekly, at("2026-12-22T09:00"), at("2026-12-22T09:00"), IST)))
                .isEqualTo("2026-12-29T09:00");
    }

    @Test
    void monthlyKeepsItsDayAndUsesTheLastDayOfShortMonths() {
        Rule on31st = new Rule(Unit.MONTH, 1, null, 31);
        Instant jan = at("2027-01-31T09:00");
        Instant feb = Recurrence.next(on31st, jan, jan, IST);
        assertThat(local(feb)).isEqualTo("2027-02-28T09:00");
        // The 31st again in March, not the 28th
        assertThat(local(Recurrence.next(on31st, feb, feb, IST))).isEqualTo("2027-03-31T09:00");
    }

    @Test
    void everyThreeMonths() {
        Rule quarterly = new Rule(Unit.MONTH, 3, null, 1);
        assertThat(local(Recurrence.next(quarterly, at("2027-01-01T10:00"), at("2027-01-01T10:00"), IST)))
                .isEqualTo("2027-04-01T10:00");
    }

    @Test
    void yearly() {
        Rule yearly = new Rule(Unit.YEAR, 1, null, null);
        assertThat(local(Recurrence.next(yearly, at("2026-12-25T07:00"), at("2026-12-25T07:00"), IST)))
                .isEqualTo("2027-12-25T07:00");
    }

    @Test
    void rruleForCalendars() {
        assertThat(Recurrence.rrule(new Rule(Unit.DAY, 1, null, null))).isEqualTo("RRULE:FREQ=DAILY");
        assertThat(Recurrence.rrule(new Rule(Unit.WEEK, 2, EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), null)))
                .isEqualTo("RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR");
        assertThat(Recurrence.rrule(new Rule(Unit.MONTH, 3, null, 1))).isEqualTo("RRULE:FREQ=MONTHLY;INTERVAL=3;BYMONTHDAY=1");
        // Late in the month: the last of those days that the month has
        assertThat(Recurrence.rrule(new Rule(Unit.MONTH, 1, null, 30)))
                .isEqualTo("RRULE:FREQ=MONTHLY;BYMONTHDAY=28,29,30;BYSETPOS=-1");
        assertThat(Recurrence.rrule(new Rule(Unit.YEAR, 1, null, null))).isEqualTo("RRULE:FREQ=YEARLY");
    }

    @Test
    void badRulesAreRefused() {
        assertThatThrownBy(() -> new Rule(Unit.DAY, 0, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Rule(Unit.DAY, 1000, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Rule(Unit.MONTH, 1, null, 32)).isInstanceOf(IllegalArgumentException.class);
    }
}
