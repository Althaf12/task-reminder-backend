package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.dto.PreferencesDto.PreferencesRequest;
import com.eternivity.taskreminder.dto.PreferencesDto.PreferencesView;
import com.eternivity.taskreminder.exception.BadRequestException;
import com.eternivity.taskreminder.model.User;
import com.eternivity.taskreminder.model.UserPreferences;
import com.eternivity.taskreminder.repository.UserPreferencesRepository;
import com.eternivity.taskreminder.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

@Service
public class UserService {

    private static final String UNKNOWN_EMAIL = "unknown@eternivity.com";

    private final UserRepository users;
    private final UserPreferencesRepository preferences;

    public UserService(UserRepository users, UserPreferencesRepository preferences) {
        this.users = users;
        this.preferences = preferences;
    }

    /**
     * Records the visit, creating the user on the first one. The browser's time zone, when valid,
     * replaces the stored one, so the morning email follows the user when they travel.
     */
    @Transactional
    public void seen(String userId, String email, String timeZone) {
        seen(userId, email, timeZone, null);
    }

    /** As above, also recording the name shown to the people the user shares lists with. */
    @Transactional
    public void seen(String userId, String email, String timeZone, String name) {
        LocalDateTime now = LocalDateTime.now();
        User user = users.findById(userId).orElseGet(() -> {
            User created = new User();
            created.setUserId(userId);
            created.setCreatedAt(now);
            return created;
        });
        // A tab left open must not undo the closing of the account
        if (!user.closing()) user.setStatus("ACTIVE");
        user.setEmail(email);
        user.setLastSeenAt(now);
        if (name != null && !name.isBlank()) user.setDisplayName(name.trim());
        users.save(user);

        UserPreferences prefs = preferencesOf(userId);
        if (timeZone != null && isZone(timeZone)) prefs.setTimeZone(timeZone);
        preferences.save(prefs);
    }

    /** Whether the user has asked for their account to be deleted, so nothing should go out for them. */
    @Transactional(readOnly = true)
    public boolean isClosing(String userId) {
        return users.findById(userId).filter(User::closing).isPresent();
    }

    /** For an API call that arrives before the frontend has synced the user. */
    @Transactional
    public void ensureExists(String userId) {
        if (!users.existsById(userId)) seen(userId, UNKNOWN_EMAIL, null);
    }

    @Transactional(readOnly = true)
    public PreferencesView getPreferences(String userId) {
        return view(preferences.findById(userId).orElseGet(() -> new UserPreferences(userId)));
    }

    @Transactional
    public PreferencesView updatePreferences(String userId, PreferencesRequest req) {
        ensureExists(userId);
        UserPreferences prefs = preferencesOf(userId);
        if (req.timeZone() != null) {
            if (!isZone(req.timeZone())) throw new BadRequestException("Unknown time zone: " + req.timeZone());
            prefs.setTimeZone(req.timeZone());
        }
        if (req.dailyDigest() != null) prefs.setDailyDigest(req.dailyDigest());
        if (req.digestTime() != null) prefs.setDigestTime(req.digestTime().withSecond(0).withNano(0));
        if (req.fontSize() != null) prefs.setFontSize(req.fontSize());
        if (req.reminderEmail() != null) prefs.setReminderEmail(req.reminderEmail());
        return view(preferences.save(prefs));
    }

    /** The user's time zone, for local dates such as "the 1st of the month". */
    @Transactional(readOnly = true)
    public ZoneId zoneOf(String userId) {
        String zone = preferences.findById(userId).map(UserPreferences::getTimeZone).orElse(UserPreferences.DEFAULT_ZONE);
        return isZone(zone) ? ZoneId.of(zone) : ZoneId.of(UserPreferences.DEFAULT_ZONE);
    }

    /** The name other members see: the name from the sign-in token, else the part of the email before the @. */
    @Transactional(readOnly = true)
    public Map<String, String> displayNames(Collection<String> userIds) {
        Map<String, String> names = new HashMap<>();
        users.findAllById(userIds).forEach(u -> names.put(u.getUserId(), displayName(u)));
        userIds.forEach(id -> names.putIfAbsent(id, "Someone"));
        return names;
    }

    static String displayName(User u) {
        if (u.getDisplayName() != null && !u.getDisplayName().isBlank()) return u.getDisplayName();
        String email = u.getEmail();
        if (email == null || email.startsWith("unknown@") || !email.contains("@")) return "Someone";
        return email.substring(0, email.indexOf('@'));
    }

    private UserPreferences preferencesOf(String userId) {
        return preferences.findById(userId).orElseGet(() -> new UserPreferences(userId));
    }

    private static PreferencesView view(UserPreferences p) {
        return new PreferencesView(p.getTimeZone(), p.isDailyDigest(), p.getDigestTime(), p.getFontSize(),
                p.isReminderEmail());
    }

    static boolean isZone(String zone) {
        try {
            ZoneId.of(zone);
            return zone.contains("/") || zone.equals("UTC");
        } catch (DateTimeException ex) {
            return false;
        }
    }
}
