package com.eternivity.taskreminder.controller;

import com.eternivity.taskreminder.dto.StatsDto.StatsView;
import com.eternivity.taskreminder.security.CurrentUser;
import com.eternivity.taskreminder.service.StatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
public class StatsController {

    private final StatsService service;

    public StatsController(StatsService service) {
        this.service = service;
    }

    /** Streak and the weekly review. */
    @GetMapping("/api/v1/stats")
    public StatsView stats(@CurrentUser String userId) {
        return service.stats(userId, Instant.now());
    }
}
