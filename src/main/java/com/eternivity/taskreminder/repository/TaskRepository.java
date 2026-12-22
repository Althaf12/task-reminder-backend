package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.Task;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Who sees a task: a private task (no list) only its creator; a list's task every member of the list.
 * Who is responsible for it (reminders, emails, calendars): the member it is given to, otherwise its creator.
 */
public interface TaskRepository extends JpaRepository<Task, UUID> {

    String VISIBLE = "((t.listId is null and t.userId = :me)"
            + " or t.listId in (select m.listId from TaskListMember m where m.userId = :me))";

    String RESPONSIBLE = "(t.assigneeId = :me or (t.assigneeId is null and t.userId = :me))";

    @Query("select t from Task t where t.id = :id and " + VISIBLE)
    Optional<Task> findVisible(UUID id, String me);

    /** The home list: private tasks, and list tasks given to me or to nobody. */
    @Query("select t from Task t where (t.listId is null and t.userId = :me)"
            + " or (t.listId in (select m.listId from TaskListMember m where m.userId = :me)"
            + " and (t.assigneeId is null or t.assigneeId = :me))")
    List<Task> findHome(String me);

    List<Task> findByListId(UUID listId);

    /** Tasks the user is responsible for, in one state. */
    @Query("select t from Task t where t.status = :status and " + RESPONSIBLE)
    List<Task> findResponsible(String me, Task.Status status);

    @Query("select distinct t.category from Task t where t.category is not null and " + VISIBLE)
    List<String> findCategories(String me);

    /** When the user finished each task they ticked, for streaks. */
    @Query("select t.completedAt from Task t where t.completedBy = :me and t.completedAt is not null")
    List<Instant> findCompletionTimes(String me);

    @Query("select t from Task t where t.completedBy = :me and t.completedAt >= :from")
    List<Task> findCompletedSince(String me, Instant from);

    @Query("select count(t) from Task t where t.createdAt >= :from and t.createdAt < :to and " + RESPONSIBLE)
    long countCreated(String me, Instant from, Instant to);
}
