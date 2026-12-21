package com.eternivity.taskreminder.controller;

import com.eternivity.taskreminder.security.CurrentUser;
import com.eternivity.taskreminder.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/user")
public class UserController {

    /** The user id always comes from the token, never from the body. */
    public record SyncRequest(@NotBlank @Email @Size(max = 100) String email) {}

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    /** Called by the frontend at the start of each signed-in session. */
    @PostMapping
    public Map<String, String> sync(@CurrentUser String userId, @Valid @RequestBody SyncRequest request) {
        service.seen(userId, request.email());
        return Map.of("status", "success", "userId", userId);
    }
}
