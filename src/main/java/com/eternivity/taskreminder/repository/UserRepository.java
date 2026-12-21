package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, String> {
}
