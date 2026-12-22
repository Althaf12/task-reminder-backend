package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.google.GoogleEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface GoogleEventRepository extends JpaRepository<GoogleEvent, GoogleEvent.Key> {

    List<GoogleEvent> findByUserId(String userId);

    @Modifying
    @Query("delete from GoogleEvent e where e.userId = ?1")
    void deleteByUser(String userId);
}
