package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.TaskList;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskListRepository extends JpaRepository<TaskList, UUID> {

    @Query("select l from TaskList l where l.id in (select m.listId from TaskListMember m where m.userId = :me) order by l.name")
    List<TaskList> findForMember(String me);

    @Query("select l from TaskList l where l.id = :id and l.id in (select m.listId from TaskListMember m where m.userId = :me)")
    Optional<TaskList> findForMember(UUID id, String me);

    Optional<TaskList> findByInviteHash(String inviteHash);

    long countByOwnerId(String ownerId);
}
