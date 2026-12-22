package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.google.GoogleConnection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GoogleConnectionRepository extends JpaRepository<GoogleConnection, String> {

    List<GoogleConnection> findByStatus(GoogleConnection.Status status);
}
