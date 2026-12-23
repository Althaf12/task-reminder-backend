package com.eternivity.taskreminder.digest;

import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.TaskReminder;
import com.eternivity.taskreminder.model.User;
import com.eternivity.taskreminder.model.UserPreferences;
import com.eternivity.taskreminder.repository.TaskReminderRepository;
import com.eternivity.taskreminder.repository.UserPreferencesRepository;
import com.eternivity.taskreminder.repository.UserRepository;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Emails reminders the app has not shown, so a reminder still arrives while Task Reminder is closed.
 *
 * <p>While the app is open it fetches due reminders every minute and marks them delivered (notified_at).
 * A reminder is therefore emailed only from two minutes after its time, once an open app would have taken
 * it. Reminders more than three hours late are not emailed: the app shows them when next opened, and a
 * restart does not send a pile of stale emails. A user's reminders due together go in one email.
 *
 * <p>Reminders are marked delivered before sending, so a second run never sends them again. A failed send
 * unmarks them for the next run, three attempts at most.
 */
@Service
public class ReminderEmailService {

    private static final Logger log = LoggerFactory.getLogger(ReminderEmailService.class);
    static final Duration GRACE = Duration.ofMinutes(2);
    static final Duration WINDOW = Duration.ofHours(3);
    static final int MAX_ATTEMPTS = 3;

    private final ObjectProvider<JavaMailSender> mailSender;
    private final TaskReminderRepository reminders;
    private final UserPreferencesRepository preferences;
    private final UserRepository users;
    private final TransactionTemplate tx;

    @Value("${spring.mail.username:}")
    private String fromAddress;

    @Value("${app.base-url:http://localhost:5179}")
    private String appUrl;

    private boolean warnedNoMail;

    public ReminderEmailService(ObjectProvider<JavaMailSender> mailSender, TaskReminderRepository reminders,
                                UserPreferencesRepository preferences, UserRepository users, TransactionTemplate tx) {
        this.mailSender = mailSender;
        this.reminders = reminders;
        this.preferences = preferences;
        this.users = users;
        this.tx = tx;
    }

    /** Sends the reminder emails due at this moment. Returns how many emails were sent. */
    public int run(Instant now) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            if (!warnedNoMail) log.warn("Reminder emails are off: no mail server is configured (spring.mail.host)");
            warnedNoMail = true;
            return 0;
        }
        Map<String, List<UUID>> byUser = new LinkedHashMap<>();
        for (TaskReminder r : reminders.findUnsent(now.minus(WINDOW), now.minus(GRACE))) {
            byUser.computeIfAbsent(r.getUserId(), u -> new ArrayList<>()).add(r.getId());
        }
        int sent = 0;
        for (Map.Entry<String, List<UUID>> entry : byUser.entrySet()) {
            try {
                if (sendFor(sender, entry.getKey(), entry.getValue(), now)) sent++;
            } catch (RuntimeException ex) {
                log.error("Reminder email for user {} failed", entry.getKey(), ex);
            }
        }
        if (sent > 0) log.info("Reminder emails sent to {} user(s)", sent);
        return sent;
    }

    private boolean sendFor(JavaMailSender sender, String userId, List<UUID> ids, Instant now) {
        UserPreferences prefs = preferences.findById(userId).orElseGet(() -> new UserPreferences(userId));
        if (!prefs.isReminderEmail()) return false;
        User user = users.findById(userId).orElse(null);
        String email = user == null || user.closing() ? null : user.getEmail();
        if (email == null || email.isBlank() || email.startsWith("unknown@")) return false;

        List<ReminderEmail.Item> items = new ArrayList<>();
        List<UUID> claimed = claim(ids, now, items);
        if (claimed.isEmpty()) return false;

        ReminderEmail mail = new ReminderEmail(items, now, zone(prefs), appUrl);
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromAddress, "Eternivity Task Reminder");
            helper.setTo(email.trim());
            helper.setSubject(mail.subject());
            helper.setText(mail.text(), mail.html());
            sender.send(message);
            return true;
        } catch (Exception ex) {
            // The address is not logged: the user id is enough to find it.
            log.warn("Reminder email for user {} could not be sent: {}", userId, ex.getMessage());
            release(claimed);
            return false;
        }
    }

    /** Marks the reminders that are still unsent as delivered, and describes them in items. */
    private List<UUID> claim(List<UUID> ids, Instant now, List<ReminderEmail.Item> items) {
        return tx.execute(status -> {
            List<UUID> claimed = new ArrayList<>();
            for (TaskReminder r : reminders.findAllById(ids)) {
                Task task = r.getTask();
                if (r.getNotifiedAt() != null || r.getDismissedAt() != null || task.getStatus() != Task.Status.OPEN
                        || r.getEmailAttempts() >= MAX_ATTEMPTS) continue;
                r.setNotifiedAt(now);
                r.setEmailAttempts(r.getEmailAttempts() + 1);
                claimed.add(r.getId());
                items.add(new ReminderEmail.Item(task.getTitle(), task.getCategory(), task.getDueAt()));
            }
            return claimed;
        });
    }

    /** After a failed send: reminders with attempts left are tried again at the next run. */
    private void release(List<UUID> claimed) {
        tx.executeWithoutResult(status -> reminders.findAllById(claimed).forEach(r -> {
            if (r.getEmailAttempts() < MAX_ATTEMPTS) r.setNotifiedAt(null);
        }));
    }

    private static ZoneId zone(UserPreferences prefs) {
        try {
            return ZoneId.of(prefs.getTimeZone());
        } catch (DateTimeException ex) {
            return ZoneId.of(UserPreferences.DEFAULT_ZONE);
        }
    }
}
