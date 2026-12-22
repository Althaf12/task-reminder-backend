package com.eternivity.taskreminder.controller;

import com.eternivity.taskreminder.calendar.FeedService;
import com.eternivity.taskreminder.google.GoogleCalendarService;
import com.eternivity.taskreminder.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** What is connected: the calendar feed and Google Calendar, for the profile page. */
@RestController
public class IntegrationController {

    private final FeedService feed;
    private final GoogleCalendarService google;

    public IntegrationController(FeedService feed, GoogleCalendarService google) {
        this.feed = feed;
        this.google = google;
    }

    @GetMapping("/api/v1/integrations")
    public Map<String, Object> integrations(@CurrentUser String userId) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("feed", Map.of("active", feed.active(userId)));
        out.put("google", google.status(userId));
        return out;
    }
}
