package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.model.User;
import com.eternivity.taskreminder.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class UserService {

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    /** Records the visit, creating the user on the first one. */
    @Transactional
    public void seen(String userId, String email) {
        LocalDateTime now = LocalDateTime.now();
        User user = users.findById(userId).orElseGet(() -> {
            User created = new User();
            created.setUserId(userId);
            created.setCreatedAt(now);
            return created;
        });
        user.setStatus("ACTIVE");
        user.setEmail(email);
        user.setLastSeenAt(now);
        users.save(user);
    }
}
