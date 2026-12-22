package com.eternivity.taskreminder.controller;

import com.eternivity.taskreminder.dto.PreferencesDto.PreferencesRequest;
import com.eternivity.taskreminder.dto.PreferencesDto.PreferencesView;
import com.eternivity.taskreminder.security.CurrentUser;
import com.eternivity.taskreminder.service.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class UserController {

    /** The user id always comes from the token, never from the body. timeZone is the browser's IANA zone. */
    public record SyncRequest(@NotBlank @Email @Size(max = 100) String email, @Size(max = 64) String timeZone,
                              @Size(max = 100) String name) {}

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    /** Called by the frontend at the start of each signed-in session. */
    @PostMapping("/api/user")
    public Map<String, String> sync(@CurrentUser String userId, @Valid @RequestBody SyncRequest request) {
        service.seen(userId, request.email(), request.timeZone(), request.name());
        return Map.of("status", "success", "userId", userId);
    }

    @GetMapping("/api/v1/preferences")
    public PreferencesView preferences(@CurrentUser String userId) {
        return service.getPreferences(userId);
    }

    @PutMapping("/api/v1/preferences")
    public PreferencesView updatePreferences(@CurrentUser String userId, @Valid @RequestBody PreferencesRequest request) {
        return service.updatePreferences(userId, request);
    }
}
