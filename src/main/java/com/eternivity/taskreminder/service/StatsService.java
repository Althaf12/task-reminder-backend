package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.dto.StatsDto.CategoryCount;
import com.eternivity.taskreminder.dto.StatsDto.DayCount;
import com.eternivity.taskreminder.dto.StatsDto.StatsView;
import com.eternivity.taskreminder.dto.StatsDto.WeekView;
import com.eternivity.taskreminder.dto.TaskDto.TaskView;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.repository.TaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Streaks and the weekly review, counted in the user's own days (their time zone). */
@Service
public class StatsService {

    private final TaskRepository tasks;
    private final UserService userService;

    public StatsService(TaskRepository tasks, UserService userService) {
        this.tasks = tasks;
        this.userService = userService;
    }

    @Transactional(readOnly = true)
    public StatsView stats(String userId, Instant now) {
        ZoneId zone = userService.zoneOf(userId);
        LocalDate today = LocalDate.ofInstant(now, zone);
        List<LocalDate> doneDays = tasks.findCompletionTimes(userId).stream().map(t -> LocalDate.ofInstant(t, zone)).toList();
        Map<LocalDate, Long> perDay = doneDays.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        List<DayCount> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate d = monday.plusDays(i);
            days.add(new DayCount(d, perDay.getOrDefault(d, 0L).intValue()));
        }
        int lastWeek = 0;
        for (int i = 1; i <= 7; i++) lastWeek += perDay.getOrDefault(monday.minusDays(i), 0L).intValue();

        Instant weekStart = monday.atStartOfDay(zone).toInstant();
        List<CategoryCount> categories = tasks.findCompletedSince(userId, weekStart).stream()
                .collect(Collectors.groupingBy(t -> t.getCategory() == null ? "" : t.getCategory(), Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(5)
                .map(e -> new CategoryCount(e.getKey().isEmpty() ? null : e.getKey(), e.getValue().intValue()))
                .toList();
        long added = tasks.countCreated(userId, weekStart, monday.plusDays(7).atStartOfDay(zone).toInstant());

        List<Task> overdue = tasks.findResponsible(userId, Task.Status.OPEN).stream()
                .filter(t -> t.getDueAt() != null && t.getDueAt().isBefore(now))
                .sorted(Comparator.comparing(Task::getDueAt)).toList();

        WeekView week = new WeekView(monday, days, days.stream().mapToInt(DayCount::done).sum(), lastWeek, added, categories);
        return new StatsView(streak(perDay.keySet(), today), bestStreak(perDay.keySet()),
                perDay.getOrDefault(today, 0L).intValue(), week, overdue.size(),
                overdue.stream().limit(5).map(TaskView::of).toList());
    }

    /** Days in a row ending today, or ending yesterday when nothing is done yet today. */
    static int streak(Set<LocalDate> days, LocalDate today) {
        LocalDate day = days.contains(today) ? today : today.minusDays(1);
        int count = 0;
        while (days.contains(day)) {
            count++;
            day = day.minusDays(1);
        }
        return count;
    }

    static int bestStreak(Set<LocalDate> days) {
        int best = 0;
        int run = 0;
        LocalDate previous = null;
        for (LocalDate d : new TreeSet<>(days)) {
            run = previous != null && previous.plusDays(1).equals(d) ? run + 1 : 1;
            best = Math.max(best, run);
            previous = d;
        }
        return best;
    }
}
