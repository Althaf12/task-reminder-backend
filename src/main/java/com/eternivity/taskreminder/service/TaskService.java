package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.dto.TaskDto.TaskRequest;
import com.eternivity.taskreminder.dto.TaskDto.TaskView;
import com.eternivity.taskreminder.exception.ResourceNotFoundException;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.repository.TaskRepository;
import com.eternivity.taskreminder.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** A user's own tasks. Every lookup includes the user id, so nobody reaches another user's tasks. */
@Service
public class TaskService {

    /** Open tasks: earliest due first, undated last, then newest. Done tasks: most recently finished first. */
    private static final Comparator<Task> OPEN_ORDER = Comparator
            .comparing(Task::getDueAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Task::getCreatedAt, Comparator.reverseOrder());
    private static final Comparator<Task> DONE_ORDER = Comparator
            .comparing(Task::getCompletedAt, Comparator.nullsLast(Comparator.reverseOrder()));

    private final TaskRepository tasks;
    private final UserRepository users;
    private final UserService userService;

    public TaskService(TaskRepository tasks, UserRepository users, UserService userService) {
        this.tasks = tasks;
        this.users = users;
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

    @Transactional(readOnly = true)
    public TaskView get(String userId, UUID id) {
        return TaskView.of(require(userId, id));
    }

    @Transactional
    public TaskView create(String userId, TaskRequest req) {
        if (!users.existsById(userId)) {
            // The frontend syncs the user first; this covers a direct API call
            userService.seen(userId, "unknown@eternivity.com");
        }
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

    @Transactional(readOnly = true)
    public List<TaskView> dueReminders(String userId) {
        return tasks.findDueReminders(userId, Instant.now()).stream().map(TaskView::of).toList();
    }

    @Transactional
    public TaskView dismissReminder(String userId, UUID id) {
        Task task = require(userId, id);
        task.setReminderDismissedAt(Instant.now());
        return TaskView.of(tasks.saveAndFlush(task));
    }

    private void apply(Task task, TaskRequest req) {
        task.setTitle(req.title().trim());
        task.setNotes(req.notes() == null || req.notes().isBlank() ? null : req.notes().trim());
        task.setPriority(req.priority() == null ? Task.Priority.MEDIUM : req.priority());
        task.setDueAt(req.dueAt());
        if (!Objects.equals(task.getRemindAt(), req.remindAt())) {
            // A new reminder time is a new reminder, even if the old one was dismissed
            task.setRemindAt(req.remindAt());
            task.setReminderDismissedAt(null);
        }
    }

    private Task require(String userId, UUID id) {
        return tasks.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found"));
    }
}
