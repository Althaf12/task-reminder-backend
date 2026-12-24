package com.eternivity.taskreminder.google;

import com.eternivity.taskreminder.calendar.CalendarEntry;
import com.eternivity.taskreminder.exception.BadRequestException;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.repository.GoogleConnectionRepository;
import com.eternivity.taskreminder.repository.GoogleEventRepository;
import com.eternivity.taskreminder.repository.TaskRepository;
import com.eternivity.taskreminder.security.Secrets;
import com.eternivity.taskreminder.security.TokenCipher;
import com.eternivity.taskreminder.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Google Calendar, one way: Task Reminder keeps a calendar of its own in the user's Google account, with an
 * event for each open task the user is responsible for that has a time (see {@link CalendarEntry}). Finished
 * and deleted tasks lose their event. Nothing is read back from Google.
 *
 * <p>The user connects once on Google's consent screen. Only the refresh token is kept, encrypted; each sync
 * asks Google for a fresh access token, so a consent withdrawn at Google shows at the next sync, and the
 * connection is then marked BROKEN until the user connects again.
 */
@Service
public class GoogleCalendarService {

    private static final Logger log = LoggerFactory.getLogger(GoogleCalendarService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    static final Duration STATE_LIFETIME = Duration.ofMinutes(10);

    public record Status(boolean available, boolean connected, String email, String status, Instant lastSyncAt,
                         String lastError) {}

    private final GoogleSettings settings;
    private final GoogleClient google;
    private final GoogleConnectionRepository connections;
    private final GoogleEventRepository events;
    private final TaskRepository tasks;
    private final UserService userService;
    private final TokenCipher cipher;
    private final TransactionTemplate tx;
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    @Value("${app.base-url:http://localhost:5179}")
    private String appUrl;

    public GoogleCalendarService(GoogleSettings settings, GoogleClient google, GoogleConnectionRepository connections,
                                 GoogleEventRepository events, TaskRepository tasks, UserService userService,
                                 TokenCipher cipher, TransactionTemplate tx) {
        this.settings = settings;
        this.google = google;
        this.connections = connections;
        this.events = events;
        this.tasks = tasks;
        this.userService = userService;
        this.cipher = cipher;
        this.tx = tx;
    }

    public Status status(String userId) {
        GoogleConnection c = connections.findById(userId).orElse(null);
        if (c == null) return new Status(settings.available(), false, null, null, null, null);
        return new Status(settings.available(), true, c.getGoogleEmail(), c.getStatus().name(), c.getLastSyncAt(), c.getLastError());
    }

    /** Google's consent screen, with a state that ties the answer to this user for ten minutes. */
    public String connectUrl(String userId) {
        if (!settings.available()) throw new BadRequestException("Google Calendar is not set up on this server");
        return UriComponentsBuilder.fromUriString(settings.authUrl())
                .queryParam("client_id", settings.clientId())
                .queryParam("redirect_uri", settings.redirectUri())
                .queryParam("response_type", "code")
                .queryParam("scope", "openid email " + GoogleSettings.CALENDAR_SCOPE)
                .queryParam("access_type", "offline")
                // Always ask, so Google always sends a refresh token, also to someone connecting again
                .queryParam("prompt", "consent")
                .queryParam("include_granted_scopes", "true")
                .queryParam("state", state(userId))
                .encode().build().toUriString();
    }

    /**
     * Google's answer. The state must be this user's, signed and recent: otherwise someone could send a victim
     * a link that puts the attacker's tasks in the victim's calendar. Returns connected, cancelled or error.
     */
    public String callback(String userId, String code, String state, String error) {
        if (!settings.available() || userId == null || !validState(state, userId)) return "error";
        if (error != null) return "cancelled";
        if (code == null || code.isBlank()) return "error";
        GoogleClient.Tokens tokens;
        try {
            tokens = google.exchangeCode(code);
        } catch (RuntimeException ex) {
            log.warn("Google sign-in for user {} failed: {}", userId, ex.getMessage());
            return "error";
        }
        userService.ensureExists(userId);
        tx.executeWithoutResult(s -> {
            GoogleConnection c = connections.findById(userId).orElseGet(GoogleConnection::new);
            boolean sameAccount = c.getUserId() != null && Objects.equals(c.getGoogleEmail(), tokens.email());
            if (!sameAccount) {
                // Another Google account: its calendar is made afresh
                c.setCalendarId(null);
                events.deleteByUser(userId);
            }
            c.setUserId(userId);
            c.setGoogleEmail(tokens.email());
            c.setRefreshTokenEnc(cipher.encrypt(tokens.refreshToken()));
            c.setStatus(GoogleConnection.Status.ACTIVE);
            c.setLastError(null);
            connections.save(c);
        });
        return "connected";
    }

    /**
     * Deletes Task Reminder's calendar at Google, withdraws the consent, and forgets the connection. If the saved
     * token cannot be read, nothing can be done at Google, but the connection is still forgotten.
     */
    public void disconnect(String userId) {
        GoogleConnection c = connections.findById(userId).orElse(null);
        if (c == null) return;
        synchronized (lock(userId)) {
            String refresh = refreshToken(c);
            if (refresh != null) {
                try {
                    if (c.getCalendarId() != null) google.deleteCalendar(google.accessToken(refresh), c.getCalendarId());
                } catch (RuntimeException ex) {
                    log.info("Could not delete the Google calendar of user {}: {}", userId, ex.getMessage());
                }
                google.revoke(refresh);
            }
            tx.executeWithoutResult(s -> {
                events.deleteByUser(userId);
                connections.deleteById(userId);
            });
        }
    }

    /** Brings the user's Task Reminder calendar in line with their tasks. One run per user at a time. */
    public void sync(String userId) {
        if (!settings.available()) return;
        synchronized (lock(userId)) {
            GoogleConnection c = connections.findById(userId).orElse(null);
            if (c == null || c.getStatus() != GoogleConnection.Status.ACTIVE || userService.isClosing(userId)) return;
            String refresh = refreshToken(c);
            if (refresh == null) {
                // Trying again cannot help: only a new consent gives a token that can be read
                c.setStatus(GoogleConnection.Status.BROKEN);
                c.setLastError("The saved connection can no longer be used. Connect again");
                connections.save(c);
                return;
            }
            try {
                String access = google.accessToken(refresh);
                try {
                    push(c, access);
                } catch (GoogleClient.GoneException ex) {
                    // The user deleted the calendar in Google: make a new one and fill it
                    c.setCalendarId(null);
                    tx.executeWithoutResult(s -> events.deleteByUser(userId));
                    push(c, access);
                }
                c.setLastSyncAt(Instant.now());
                c.setLastError(null);
            } catch (GoogleClient.RefusedException ex) {
                c.setStatus(GoogleConnection.Status.BROKEN);
                c.setLastError("Google refused access. Connect again");
            } catch (RuntimeException ex) {
                log.warn("Google Calendar sync for user {} failed: {}", userId, ex.getMessage());
                c.setLastError("Could not reach Google. It will try again");
            }
            connections.save(c);
        }
    }

    /** The saved refresh token, or null if it cannot be read, as after the encryption key was replaced. */
    private String refreshToken(GoogleConnection c) {
        try {
            return cipher.decrypt(c.getRefreshTokenEnc());
        } catch (IllegalStateException ex) {
            log.warn("The saved Google token of user {} cannot be read: {}", c.getUserId(), ex.getMessage());
            return null;
        }
    }

    private void push(GoogleConnection c, String access) {
        String userId = c.getUserId();
        ZoneId zone = userService.zoneOf(userId);
        if (c.getCalendarId() == null) {
            c.setCalendarId(google.createCalendar(access, zone.getId()));
            connections.save(c);
        }
        Map<UUID, String> wanted = tx.execute(s -> {
            Map<UUID, String> out = new LinkedHashMap<>();
            for (Task t : tasks.findResponsible(userId, Task.Status.OPEN)) {
                CalendarEntry e = CalendarEntry.of(t, appUrl);
                if (e != null) out.put(t.getId(), eventJson(e, zone));
            }
            return out;
        });
        Map<UUID, GoogleEvent> existing = new HashMap<>();
        events.findByUserId(userId).forEach(e -> existing.put(e.getTaskId(), e));

        for (Map.Entry<UUID, String> w : wanted.entrySet()) {
            String hash = Secrets.sha256(w.getValue());
            GoogleEvent row = existing.remove(w.getKey());
            if (row != null && row.getContentHash().equals(hash)) continue;
            if (row != null) {
                try {
                    google.updateEvent(access, c.getCalendarId(), row.getEventId(), w.getValue());
                    row.setContentHash(hash);
                    events.save(row);
                    continue;
                } catch (GoogleClient.GoneException gone) {
                    // Deleted in Google: added again below
                }
            } else {
                row = new GoogleEvent();
                row.setUserId(userId);
                row.setTaskId(w.getKey());
            }
            row.setEventId(google.insertEvent(access, c.getCalendarId(), w.getValue()));
            row.setContentHash(hash);
            events.save(row);
        }
        for (GoogleEvent stale : existing.values()) {
            try {
                google.deleteEvent(access, c.getCalendarId(), stale.getEventId());
            } catch (GoogleClient.GoneException gone) {
                // Already gone
            }
            events.delete(stale);
        }
    }

    private String eventJson(CalendarEntry e, ZoneId zone) {
        ObjectNode event = JSON.createObjectNode();
        event.put("summary", e.title());
        if (!e.description().isEmpty()) event.put("description", e.description());
        event.putObject("start").put("dateTime", e.start().toString()).put("timeZone", zone.getId());
        event.putObject("end").put("dateTime", e.end().toString()).put("timeZone", zone.getId());
        if (e.rrule() != null) event.putArray("recurrence").add(e.rrule());
        ObjectNode reminders = event.putObject("reminders").put("useDefault", false);
        ArrayNode overrides = reminders.putArray("overrides");
        e.alertMinutes().forEach(m -> overrides.addObject().put("method", "popup").put("minutes", m));
        event.putObject("extendedProperties").putObject("private").put("taskReminderId", e.taskId().toString());
        event.putObject("source").put("title", "Task Reminder").put("url", appUrl);
        return event.toString();
    }

    private String state(String userId) {
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                (userId + "|" + Instant.now().plus(STATE_LIFETIME).getEpochSecond() + "|" + Secrets.randomToken())
                        .getBytes(StandardCharsets.UTF_8));
        return payload + "." + cipher.sign(payload);
    }

    private boolean validState(String state, String userId) {
        if (state == null) return false;
        int dot = state.indexOf('.');
        if (dot < 1 || !Secrets.same(cipher.sign(state.substring(0, dot)), state.substring(dot + 1))) return false;
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(state.substring(0, dot)), StandardCharsets.UTF_8).split("\\|");
            return parts.length == 3 && parts[0].equals(userId)
                    && Instant.ofEpochSecond(Long.parseLong(parts[1])).isAfter(Instant.now());
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private Object lock(String userId) {
        return locks.computeIfAbsent(userId, k -> new Object());
    }
}
