package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.UserPreferences;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserPreferencesRepository extends JpaRepository<UserPreferences, String> {

    List<UserPreferences> findByDailyDigestTrue();
}
