package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.dto.TaskDto.DueReminder;
import com.eternivity.taskreminder.dto.TaskDto.TaskRequest;
import com.eternivity.taskreminder.dto.TaskDto.TaskView;
import com.eternivity.taskreminder.exception.BadRequestException;
import com.eternivity.taskreminder.exception.ResourceNotFoundException;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.TaskReminder;
import com.eternivity.taskreminder.repository.TaskReminderRepository;
import com.eternivity.taskreminder.repository.TaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** A user's own tasks. Every lookup includes the user id, so nobody reaches another user's tasks. */
@Service
public class TaskService {

    /** Open tasks: earliest due first, undated last, then newest. */
    public static final Comparator<Task> OPEN_ORDER = Comparator
            .comparing(Task::getDueAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Task::getCreatedAt, Comparator.reverseOrder());
    /** Done tasks: most recently finished first. */
    private static final Comparator<Task> DONE_ORDER = Comparator
            .comparing(Task::getCompletedAt, Comparator.nullsLast(Comparator.reverseOrder()));

    private final TaskRepository tasks;
    private final TaskReminderRepository reminders;
    private final UserService userService;

    public TaskService(TaskRepository tasks, TaskReminderRepository reminders, UserService userService) {
        this.tasks = tasks;
        this.reminders = reminders;
        this.userService = userService;
    }

    @Transactional(readOnly = true)
    public List<TaskView> list(String userId, Task.Status status) {
        List<Task> found = status == null ? tasks.findByUserId(userId) : tasks.findByUserIdAndStatus(userId, status);
        return found.stream()
                .sorted(Comparator.comparing((Task t) -> t.getStatus() == Task.Status.DONE)
                        .thenComparing((a, b) -> a.getStatus() == Task.Status.DONE ? DONE_ORDER.compare(a, b) : OPEN_ORDER.compare(a, b)))
                .map(TaskView::of)
                .toList();
    }

    /** The categories the user has used, A to Z. */
    @Transactional(readOnly = true)
    public List<String> categories(String userId) {
        return tasks.findCategories(userId).stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    @Transactional(readOnly = true)
    public TaskView get(String userId, UUID id) {
        return TaskView.of(require(userId, id));
    }

    @Transactional
    public TaskView create(String userId, TaskRequest req) {
        // The frontend syncs the user first; this covers a direct API call
        userService.ensureExists(userId);
        Task task = new Task();
        task.setUserId(userId);
        apply(task, req);
        return TaskView.of(tasks.save(task));
    }

    @Transactional
    public TaskView update(String userId, UUID id, TaskRequest req) {
        Task task = require(userId, id);
        apply(task, req);
        return TaskView.of(tasks.saveAndFlush(task));
    }

    @Transactional
    public void delete(String userId, UUID id) {
        tasks.delete(require(userId, id));
    }

    @Transactional
    public TaskView complete(String userId, UUID id) {
        Task task = require(userId, id);
        if (task.getStatus() != Task.Status.DONE) {
            task.setStatus(Task.Status.DONE);
            task.setCompletedAt(Instant.now());
        }
        return TaskView.of(tasks.saveAndFlush(task));
    }

    @Transactional
    public TaskView reopen(String userId, UUID id) {
        Task task = require(userId, id);
        task.setStatus(Task.Status.OPEN);
        task.setCompletedAt(null);
        return TaskView.of(tasks.saveAndFlush(task));
    }

    /**
     * Reminders whose time has come. The app shows what this returns, so each one counts as delivered
     * and is not emailed as well.
     */
    @Transactional
    public List<DueReminder> dueReminders(String userId) {
        Instant now = Instant.now();
        List<TaskReminder> due = reminders.findDue(userId, now);
        due.stream().filter(r -> r.getNotifiedAt() == null).forEach(r -> r.setNotifiedAt(now));
        return due.stream().map(DueReminder::of).toList();
    }

    @Transactional
    public DueReminder dismissReminder(String userId, UUID reminderId) {
        TaskReminder reminder = reminders.findByIdAndUserId(reminderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found"));
        if (reminder.getDismissedAt() == null) reminder.setDismissedAt(Instant.now());
        return DueReminder.of(reminder);
    }

    private void apply(Task task, TaskRequest req) {
        task.setTitle(req.title().trim());
        task.setNotes(req.notes() == null || req.notes().isBlank() ? null : req.notes().trim());
        task.setCategory(category(task.getUserId(), req.category()));
        task.setPriority(req.priority() == null ? Task.Priority.MEDIUM : req.priority());
        task.setDueAt(req.dueAt());
        syncReminders(task, req.reminders());
        linkDependencies(task, req.dependsOn());
    }

    /**
     * Makes the task wait on exactly these tasks of the same user. Refused: the task itself, a task that
     * is not the user's, and a link that closes a circle (two tasks each waiting on the other).
     */
    private void linkDependencies(Task task, List<UUID> requested) {
        Set<UUID> wanted = requested == null ? Set.of() : new LinkedHashSet<>(requested);
        if (task.getId() != null && wanted.contains(task.getId())) {
            throw new BadRequestException("A task cannot wait on itself");
        }
        List<Task> found = wanted.isEmpty() ? List.of() : tasks.findAllById(wanted).stream()
                .filter(t -> t.getUserId().equals(task.getUserId())).toList();
        if (found.size() != wanted.size()) throw new BadRequestException("A task it waits on was not found");
        // A new task has no id yet, so nothing can wait on it and no circle is possible
        if (task.getId() != null && found.stream().anyMatch(t -> waitsOn(t, task.getId()))) {
            throw new BadRequestException("Those tasks would wait on each other");
        }
        task.getDependsOn().clear();
        task.getDependsOn().addAll(found);
    }

    /** Whether start waits on target, directly or through other tasks. */
    private static boolean waitsOn(Task start, UUID target) {
        Deque<Task> next = new ArrayDeque<>(List.of(start));
        Set<UUID> seen = new HashSet<>();
        while (!next.isEmpty()) {
            Task t = next.pop();
            if (t.getId().equals(target)) return true;
            if (seen.add(t.getId())) next.addAll(t.getDependsOn());
        }
        return false;
    }

    /**
     * The category as typed, tidied: spaces trimmed and runs of spaces made one, blank meaning none.
     * A category the user already has in another case ("office" for "Office") takes the existing
     * spelling, so one category never splits in two.
     */
    private String category(String userId, String typed) {
        if (typed == null || typed.isBlank()) return null;
        String tidy = typed.trim().replaceAll("\\s+", " ");
        String key = tidy.toLowerCase(Locale.ROOT);
        return tasks.findCategories(userId).stream()
                .filter(c -> c.toLowerCase(Locale.ROOT).equals(key))
                .findFirst().orElse(tidy);
    }

    /**
     * Makes the task's reminders match the requested times (to the second, without duplicates).
     * A time that stays keeps its row, so a dismissed reminder stays dismissed; a new time is a new
     * reminder, even if an older one was dismissed.
     */
    private static void syncReminders(Task task, List<Instant> requested) {
        TreeSet<Instant> wanted = new TreeSet<>();
        if (requested != null) requested.forEach(t -> wanted.add(t.truncatedTo(ChronoUnit.SECONDS)));
        task.getReminders().removeIf(r -> !wanted.remove(r.getRemindAt().truncatedTo(ChronoUnit.SECONDS)));
        wanted.forEach(t -> task.getReminders().add(new TaskReminder(task, t)));
        task.getReminders().sort(Comparator.comparing(TaskReminder::getRemindAt));
    }

    private Task require(String userId, UUID id) {
        return tasks.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found"));
    }
}
