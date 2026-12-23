package com.eternivity.taskreminder.calendar;

import com.eternivity.taskreminder.exception.ResourceNotFoundException;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.UserPreferences;
import com.eternivity.taskreminder.repository.TaskRepository;
import com.eternivity.taskreminder.repository.UserPreferencesRepository;
import com.eternivity.taskreminder.security.Secrets;
import com.eternivity.taskreminder.service.TaskService;
import com.eternivity.taskreminder.service.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The private calendar feed: a secret link any calendar app can subscribe to, read only. It lists the open
 * tasks the user is responsible for that have a time. Only the link's hash is stored, so the link is shown
 * once; making a new one stops the old one.
 */
@Service
public class FeedService {

    private final UserPreferencesRepository preferences;
    private final TaskRepository tasks;
    private final UserService userService;

    @Value("${app.api-url:http://localhost:8084}")
    private String apiUrl;

    @Value("${app.base-url:http://localhost:5179}")
    private String appUrl;

    public FeedService(UserPreferencesRepository preferences, TaskRepository tasks, UserService userService) {
        this.preferences = preferences;
        this.tasks = tasks;
        this.userService = userService;
    }

    /** A new link, replacing any old one. */
    @Transactional
    public String create(String userId) {
        userService.ensureExists(userId);
        UserPreferences prefs = preferences.findById(userId).orElseGet(() -> new UserPreferences(userId));
        String token = Secrets.randomToken();
        prefs.setFeedTokenHash(Secrets.sha256(token));
        preferences.save(prefs);
        return apiUrl + "/api/v1/feed/" + token + ".ics";
    }

    @Transactional
    public void delete(String userId) {
        preferences.findById(userId).ifPresent(p -> {
            p.setFeedTokenHash(null);
            preferences.save(p);
        });
    }

    @Transactional(readOnly = true)
    public boolean active(String userId) {
        return preferences.findById(userId).map(p -> p.getFeedTokenHash() != null).orElse(false);
    }

    @Transactional(readOnly = true)
    public String calendar(String token) {
        UserPreferences prefs = preferences.findByFeedTokenHash(Secrets.sha256(token))
                .filter(p -> !userService.isClosing(p.getUserId()))
                .orElseThrow(() -> new ResourceNotFoundException("Feed not found"));
        String userId = prefs.getUserId();
        List<CalendarEntry> entries = tasks.findResponsible(userId, Task.Status.OPEN).stream()
                .sorted(TaskService.OPEN_ORDER)
                .map(t -> CalendarEntry.of(t, appUrl)).filter(Objects::nonNull).toList();
        String host = URI.create(appUrl).getHost();
        return IcsWriter.write(entries, userService.zoneOf(userId), host == null ? "tasks.eternivity.com" : host, Instant.now());
    }
}
