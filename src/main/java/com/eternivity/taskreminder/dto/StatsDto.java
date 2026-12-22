package com.eternivity.taskreminder.dto;

import com.eternivity.taskreminder.dto.TaskDto.TaskView;

import java.time.LocalDate;
import java.util.List;

public final class StatsDto {

    private StatsDto() {}

    public record DayCount(LocalDate date, int done) {}

    public record CategoryCount(String category, int done) {}

    /** Monday to Sunday of the current week, in the user's time zone. */
    public record WeekView(LocalDate start, List<DayCount> days, int done, int lastWeekDone, long added,
                           List<CategoryCount> categories) {}

    /**
     * streak: local days in a row, up to today, with at least one task ticked; it holds through today
     * when yesterday counted. slipped: the earliest overdue tasks, five at most.
     */
    public record StatsView(int streak, int bestStreak, int doneToday, WeekView week, int overdue, List<TaskView> slipped) {}
}
