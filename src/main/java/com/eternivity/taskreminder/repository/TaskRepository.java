package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.Task;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskRepository extends JpaRepository<Task, UUID> {

    List<Task> findByUserId(String userId);

    List<Task> findByUserIdAndStatus(String userId, Task.Status status);

    Optional<Task> findByIdAndUserId(UUID id, String userId);

    /** Open tasks whose reminder time has come and that the user has not dismissed yet. */
    @Query("select t from Task t where t.userId = :userId and t.status = com.eternivity.taskreminder.model.Task.Status.OPEN"
            + " and t.remindAt is not null and t.remindAt <= :now and t.reminderDismissedAt is null order by t.remindAt")
    List<Task> findDueReminders(String userId, Instant now);
}
