package com.eternivity.taskreminder.controller;

import com.eternivity.taskreminder.dto.TaskDto.DueReminder;
import com.eternivity.taskreminder.dto.TaskDto.SnoozeRequest;
import com.eternivity.taskreminder.dto.TaskDto.TaskRequest;
import com.eternivity.taskreminder.dto.TaskDto.TaskView;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.security.CurrentUser;
import com.eternivity.taskreminder.service.TaskService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class TaskController {

    private final TaskService service;

    public TaskController(TaskService service) {
        this.service = service;
    }

    /** The home list, or a shared list's tasks (list=id); all, or only OPEN or DONE ones. */
    @GetMapping("/tasks")
    public List<TaskView> list(@CurrentUser String userId, @RequestParam(required = false) Task.Status status,
                               @RequestParam(name = "list", required = false) UUID listId) {
        return service.list(userId, status, listId);
    }

    @PostMapping("/tasks")
    public ResponseEntity<TaskView> create(@CurrentUser String userId, @Valid @RequestBody TaskRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(userId, request));
    }

    @GetMapping("/tasks/{id}")
    public TaskView get(@CurrentUser String userId, @PathVariable UUID id) {
        return service.get(userId, id);
    }

    @PutMapping("/tasks/{id}")
    public TaskView update(@CurrentUser String userId, @PathVariable UUID id, @Valid @RequestBody TaskRequest request) {
        return service.update(userId, id, request);
    }

    @DeleteMapping("/tasks/{id}")
    public ResponseEntity<Void> delete(@CurrentUser String userId, @PathVariable UUID id) {
        service.delete(userId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/tasks/{id}/complete")
    public TaskView complete(@CurrentUser String userId, @PathVariable UUID id) {
        return service.complete(userId, id);
    }

    @PostMapping("/tasks/{id}/reopen")
    public TaskView reopen(@CurrentUser String userId, @PathVariable UUID id) {
        return service.reopen(userId, id);
    }

    @PostMapping("/tasks/{id}/checklist/{itemId}/toggle")
    public TaskView toggleChecklistItem(@CurrentUser String userId, @PathVariable UUID id, @PathVariable UUID itemId) {
        return service.toggleChecklistItem(userId, id, itemId);
    }

    @GetMapping("/categories")
    public List<String> categories(@CurrentUser String userId) {
        return service.categories(userId);
    }

    /** Reminders whose time has passed, not dismissed, on open tasks. The frontend polls this. */
    @GetMapping("/reminders/due")
    public List<DueReminder> dueReminders(@CurrentUser String userId) {
        return service.dueReminders(userId);
    }

    @PostMapping("/reminders/{id}/dismiss")
    public DueReminder dismissReminder(@CurrentUser String userId, @PathVariable UUID id) {
        return service.dismissReminder(userId, id);
    }

    @PostMapping("/reminders/{id}/snooze")
    public TaskView snooze(@CurrentUser String userId, @PathVariable UUID id, @Valid @RequestBody SnoozeRequest request) {
        return service.snooze(userId, id, request.until());
    }
}
