package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.TaskListMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TaskListMemberRepository extends JpaRepository<TaskListMember, TaskListMember.Key> {

    List<TaskListMember> findByListIdInOrderByJoinedAt(Collection<UUID> listIds);

    List<TaskListMember> findByListId(UUID listId);

    boolean existsByListIdAndUserId(UUID listId, String userId);

    long countByListId(UUID listId);
}
