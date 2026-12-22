package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.dto.TaskDto;
import com.eternivity.taskreminder.dto.TaskDto.ChecklistItemRequest;
import com.eternivity.taskreminder.dto.TaskDto.TaskRequest;
import com.eternivity.taskreminder.dto.TaskDto.TaskView;
import com.eternivity.taskreminder.dto.TaskDto.DueReminder;
import com.eternivity.taskreminder.exception.BadRequestException;
import com.eternivity.taskreminder.exception.ResourceNotFoundException;
import com.eternivity.taskreminder.model.ChecklistItem;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.TaskReminder;
import com.eternivity.taskreminder.repository.TaskListMemberRepository;
import com.eternivity.taskreminder.repository.TaskListRepository;
import com.eternivity.taskreminder.repository.TaskReminderRepository;
import com.eternivity.taskreminder.repository.TaskRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Tasks. A private task is reached only by its creator; a task on a shared list by every member of that list.
 * Every lookup goes through that rule (TaskRepository.VISIBLE), so nobody reaches anyone else's tasks.
 */
@Service
public class TaskService {

    /** Open tasks: earliest due first, undated last, then newest. */
    public static final Comparator<Task> OPEN_ORDER = Comparator
            .comparing(Task::getDueAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Task::getCreatedAt, Comparator.reverseOrder());
    /** Done tasks: most recently finished first. */
    private static final Comparator<Task> DONE_ORDER = Comparator
            .comparing(Task::getCompletedAt, Comparator.nullsLast(Comparator.reverseOrder()));

    static final Duration MAX_SNOOZE = Duration.ofDays(30);

    private final TaskRepository tasks;
    private final TaskReminderRepository reminders;
    private final TaskListRepository lists;
    private final TaskListMemberRepository members;
    private final UserService userService;
    private final ApplicationEventPublisher events;

    public TaskService(TaskRepository tasks, TaskReminderRepository reminders, TaskListRepository lists,
                       TaskListMemberRepository members, UserService userService, ApplicationEventPublisher events) {
        this.tasks = tasks;
        this.reminders = reminders;
        this.lists = lists;
        this.members = members;
        this.userService = userService;
        this.events = events;
    }

    /**
     * Without a list: the home list (private tasks, and shared ones given to the user or to nobody).
     * With a list: all of that list's tasks, for its members.
     */
    @Transactional(readOnly = true)
    public List<TaskView> list(String userId, Task.Status status, UUID listId) {
        List<Task> found;
        if (listId == null) {
            found = tasks.findHome(userId);
        } else {
            requireList(userId, listId);
            found = tasks.findByListId(listId);
        }
        return found.stream()
                .filter(t -> status == null || t.getStatus() == status)
                .sorted(Comparator.comparing((Task t) -> t.getStatus() == Task.Status.DONE)
                        .thenComparing((a, b) -> a.getStatus() == Task.Status.DONE ? DONE_ORDER.compare(a, b) : OPEN_ORDER.compare(a, b)))
                .map(TaskView::of)
                .toList();
    }

    /** The categories on tasks the user can see, A to Z. */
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
        apply(userId, task, req);
        Task saved = tasks.save(task);
        changed(saved);
        return TaskView.of(saved);
    }

    @Transactional
    public TaskView update(String userId, UUID id, TaskRequest req) {
        Task task = require(userId, id);
        Set<String> before = involved(task);
        apply(userId, task, req);
        Task saved = tasks.saveAndFlush(task);
        changed(saved, before);
        return TaskView.of(saved);
    }

    @Transactional
    public void delete(String userId, UUID id) {
        Task task = require(userId, id);
        Set<String> before = involved(task);
        tasks.delete(task);
        events.publishEvent(new TasksChangedEvent(before));
    }

    /** Ticks the task. A repeating task also gets its next occurrence, once. */
    @Transactional
    public TaskView complete(String userId, UUID id) {
        Task task = require(userId, id);
        Set<String> before = involved(task);
        if (task.getStatus() != Task.Status.DONE) {
            task.setStatus(Task.Status.DONE);
            task.setCompletedAt(Instant.now());
            task.setCompletedBy(userId);
        }
        if (task.repeatRule() != null && task.getDueAt() != null
                && (task.getRepeatNextId() == null || !tasks.existsById(task.getRepeatNextId()))) {
            Task next = tasks.save(nextOccurrence(task));
            task.setRepeatNextId(next.getId());
        }
        Task saved = tasks.saveAndFlush(task);
        changed(saved, before);
        return TaskView.of(saved);
    }

    @Transactional
    public TaskView reopen(String userId, UUID id) {
        Task task = require(userId, id);
        task.setStatus(Task.Status.OPEN);
        task.setCompletedAt(null);
        task.setCompletedBy(null);
        Task saved = tasks.saveAndFlush(task);
        changed(saved);
        return TaskView.of(saved);
    }

    @Transactional
    public TaskView toggleChecklistItem(String userId, UUID taskId, UUID itemId) {
        Task task = require(userId, taskId);
        ChecklistItem item = task.getChecklist().stream().filter(i -> i.getId().equals(itemId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Checklist item not found"));
        item.setDone(!item.isDone());
        Task saved = tasks.saveAndFlush(task);
        changed(saved);
        return TaskView.of(saved);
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
        TaskReminder reminder = requireReminder(userId, reminderId);
        if (reminder.getDismissedAt() == null) reminder.setDismissedAt(Instant.now());
        return DueReminder.of(reminder);
    }

    /** Dismisses the reminder and sets a new one for the task at until (later, within 30 days). */
    @Transactional
    public TaskView snooze(String userId, UUID reminderId, Instant until) {
        TaskReminder reminder = requireReminder(userId, reminderId);
        Instant now = Instant.now();
        Instant at = until.truncatedTo(ChronoUnit.SECONDS);
        if (!at.isAfter(now)) throw new BadRequestException("Snooze until a time still to come");
        if (at.isAfter(now.plus(MAX_SNOOZE))) throw new BadRequestException("Snooze for 30 days at most");
        if (reminder.getDismissedAt() == null) reminder.setDismissedAt(now);
        Task task = reminder.getTask();
        TaskReminder again = task.getReminders().stream()
                .filter(r -> r.getRemindAt().truncatedTo(ChronoUnit.SECONDS).equals(at)).findFirst().orElse(null);
        if (again == null) {
            if (task.getReminders().stream().filter(r -> r.getDismissedAt() == null).count() >= TaskDto.MAX_REMINDERS) {
                throw new BadRequestException("This task already has " + TaskDto.MAX_REMINDERS + " reminders");
            }
            task.getReminders().add(new TaskReminder(task, at));
            task.getReminders().sort(Comparator.comparing(TaskReminder::getRemindAt));
        } else {
            again.setDismissedAt(null);
            again.setNotifiedAt(null);
        }
        Task saved = tasks.saveAndFlush(task);
        changed(saved);
        return TaskView.of(saved);
    }

    private void apply(String userId, Task task, TaskRequest req) {
        task.setTitle(req.title().trim());
        task.setNotes(req.notes() == null || req.notes().isBlank() ? null : req.notes().trim());
        placeOnList(userId, task, req.listId(), req.assigneeId());
        task.setCategory(category(userId, req.category()));
        task.setPriority(req.priority() == null ? Task.Priority.MEDIUM : req.priority());
        task.setDueAt(req.dueAt());
        task.setRepeatRule(rule(task, req.repeat()));
        syncReminders(task, req.reminders());
        syncChecklist(task, req.checklist());
        linkDependencies(userId, task, req.dependsOn());
        task.getReminders().forEach(r -> r.setUserId(task.responsibleUserId()));
    }

    /** A list the user is a member of, and a member of it to give the task to. */
    private void placeOnList(String userId, Task task, UUID listId, String assigneeId) {
        String assignee = assigneeId == null || assigneeId.isBlank() ? null : assigneeId;
        if (listId != null) requireList(userId, listId);
        if (assignee != null && (listId == null || !members.existsByListIdAndUserId(listId, assignee))) {
            throw new BadRequestException("A task can only be given to a member of its list");
        }
        task.setListId(listId);
        task.setAssigneeId(assignee);
    }

    private Recurrence.Rule rule(Task task, TaskDto.Repeat repeat) {
        if (repeat == null) return null;
        if (task.getDueAt() == null) throw new BadRequestException("A repeating task needs a due date");
        Integer monthDay = repeat.monthDay();
        if (repeat.unit() == Recurrence.Unit.MONTH && monthDay == null) {
            monthDay = LocalDateTime.ofInstant(task.getDueAt(), userService.zoneOf(task.responsibleUserId())).getDayOfMonth();
        }
        return new Recurrence.Rule(repeat.unit(), repeat.every(),
                repeat.unit() == Recurrence.Unit.WEEK && repeat.weekdays() != null ? Set.copyOf(repeat.weekdays()) : null,
                repeat.unit() == Recurrence.Unit.MONTH ? monthDay : null);
    }

    /** The next occurrence: the same task at the next date, reminders as far before it, checklist unticked. */
    private Task nextOccurrence(Task done) {
        Instant now = Instant.now();
        Instant due = Recurrence.next(done.repeatRule(), done.getDueAt(), now, userService.zoneOf(done.responsibleUserId()));
        Duration shift = Duration.between(done.getDueAt(), due);
        Task next = new Task();
        next.setUserId(done.getUserId());
        next.setListId(done.getListId());
        next.setAssigneeId(done.getAssigneeId());
        next.setTitle(done.getTitle());
        next.setNotes(done.getNotes());
        next.setCategory(done.getCategory());
        next.setPriority(done.getPriority());
        next.setDueAt(due);
        next.setRepeatRule(done.repeatRule());
        new TreeSet<>(done.getReminders().stream().map(r -> r.getRemindAt().plus(shift)).toList())
                .forEach(at -> next.getReminders().add(new TaskReminder(next, at)));
        int position = 0;
        for (ChecklistItem item : done.getChecklist()) {
            ChecklistItem copy = new ChecklistItem(next, item.getTitle(), false);
            copy.setPosition(position++);
            next.getChecklist().add(copy);
        }
        return next;
    }

    /** Makes the checklist match the request: steps with a known id are kept (and renamed), others added. */
    private static void syncChecklist(Task task, List<ChecklistItemRequest> requested) {
        List<ChecklistItemRequest> wanted = requested == null ? List.of() : requested;
        Map<UUID, ChecklistItem> existing = new HashMap<>();
        task.getChecklist().forEach(i -> existing.put(i.getId(), i));
        List<ChecklistItem> result = new ArrayList<>();
        for (ChecklistItemRequest r : wanted) {
            ChecklistItem item = r.id() == null ? null : existing.remove(r.id());
            if (item == null) item = new ChecklistItem(task, r.title().trim(), r.done());
            item.setTitle(r.title().trim());
            item.setDone(r.done());
            item.setPosition(result.size());
            result.add(item);
        }
        task.getChecklist().clear();
        task.getChecklist().addAll(result);
    }

    /**
     * Makes the task wait on exactly these tasks. They must be in the same place: the same shared list, or
     * the same user's private tasks. Refused too: the task itself, and a link that closes a circle.
     */
    private void linkDependencies(String userId, Task task, List<UUID> requested) {
        Set<UUID> wanted = requested == null ? Set.of() : new LinkedHashSet<>(requested);
        if (task.getId() != null && wanted.contains(task.getId())) {
            throw new BadRequestException("A task cannot wait on itself");
        }
        List<Task> found = wanted.isEmpty() ? List.of() : tasks.findAllById(wanted).stream()
                .filter(t -> sameScope(t, task) && tasks.findVisible(t.getId(), userId).isPresent()).toList();
        if (found.size() != wanted.size()) {
            throw new BadRequestException("A task it waits on was not found on the same list");
        }
        // A new task has no id yet, so nothing can wait on it and no circle is possible
        if (task.getId() != null && found.stream().anyMatch(t -> waitsOn(t, task.getId()))) {
            throw new BadRequestException("Those tasks would wait on each other");
        }
        task.getDependsOn().clear();
        task.getDependsOn().addAll(found);
    }

    private static boolean sameScope(Task a, Task b) {
        return Objects.equals(a.getListId(), b.getListId()) && (a.getListId() != null || a.getUserId().equals(b.getUserId()));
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
     * A category already in use in another case ("office" for "Office") takes the existing spelling,
     * so one category never splits in two.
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

    /** Everyone whose reminders, emails or calendar a change to this task can touch. */
    static Set<String> involved(Task task) {
        Set<String> users = new HashSet<>();
        users.add(task.getUserId());
        if (task.getAssigneeId() != null) users.add(task.getAssigneeId());
        return users;
    }

    private void changed(Task task) {
        events.publishEvent(new TasksChangedEvent(involved(task)));
    }

    private void changed(Task task, Set<String> before) {
        Set<String> users = new HashSet<>(before);
        users.addAll(involved(task));
        events.publishEvent(new TasksChangedEvent(users));
    }

    private void requireList(String userId, UUID listId) {
        lists.findForMember(listId, userId).orElseThrow(() -> new ResourceNotFoundException("List not found"));
    }

    private TaskReminder requireReminder(String userId, UUID reminderId) {
        return reminders.findByIdAndUserId(reminderId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Reminder not found"));
    }

    private Task require(String userId, UUID id) {
        return tasks.findVisible(id, userId).orElseThrow(() -> new ResourceNotFoundException("Task not found"));
    }
}
