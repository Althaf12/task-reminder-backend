package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.TaskReminder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskReminderRepository extends JpaRepository<TaskReminder, UUID> {

    /** Reminders whose time has come, not dismissed, on tasks that are still open. */
    @Query("select r from TaskReminder r join fetch r.task t where r.userId = :userId and r.dismissedAt is null"
            + " and r.remindAt <= :now and t.status = com.eternivity.taskreminder.model.Task.Status.OPEN"
            + " order by r.remindAt")
    List<TaskReminder> findDue(String userId, Instant now);

    Optional<TaskReminder> findByIdAndUserId(UUID id, String userId);

    /** Every user's reminders due in (from, to] that have not reached the user, on open tasks. */
    @Query("select r from TaskReminder r join fetch r.task t where r.notifiedAt is null and r.dismissedAt is null"
            + " and r.remindAt > :from and r.remindAt <= :to"
            + " and t.status = com.eternivity.taskreminder.model.Task.Status.OPEN order by r.remindAt")
    List<TaskReminder> findUnsent(Instant from, Instant to);
}
