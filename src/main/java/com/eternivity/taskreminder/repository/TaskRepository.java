package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.Task;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskRepository extends JpaRepository<Task, UUID> {

    List<Task> findByUserId(String userId);

    List<Task> findByUserIdAndStatus(String userId, Task.Status status);

    Optional<Task> findByIdAndUserId(UUID id, String userId);

    long countByUserIdAndStatus(String userId, Task.Status status);
}
