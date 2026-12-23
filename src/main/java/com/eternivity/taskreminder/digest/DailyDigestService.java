package com.eternivity.taskreminder.digest;

import com.eternivity.taskreminder.model.EmailDigest;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.User;
import com.eternivity.taskreminder.model.UserPreferences;
import com.eternivity.taskreminder.repository.EmailDigestRepository;
import com.eternivity.taskreminder.repository.TaskRepository;
import com.eternivity.taskreminder.repository.UserPreferencesRepository;
import com.eternivity.taskreminder.repository.UserRepository;
import com.eternivity.taskreminder.service.TaskService;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * The morning email listing each user's unfinished tasks.
 *
 * <p>It goes out once per user per local day, at the user's digest time (09:00 unless changed) in the user's
 * own time zone. If the server was down at that moment, it still goes out within the next three hours, and
 * not after that: a "this morning" email in the evening helps nobody. Nothing is sent when no tasks are open.
 *
 * <p>The email_digests row for the day is claimed before sending; its unique key makes a second email on the
 * same day impossible. A failed send is tried again at the next run, three times at most.
 */
@Service
public class DailyDigestService {

    private static final Logger log = LoggerFactory.getLogger(DailyDigestService.class);
    static final Duration SEND_WINDOW = Duration.ofHours(3);
    static final int MAX_ATTEMPTS = 3;

    private final ObjectProvider<JavaMailSender> mailSender;
    private final UserPreferencesRepository preferences;
    private final UserRepository users;
    private final TaskRepository tasks;
    private final EmailDigestRepository digests;
    private final TransactionTemplate tx;

    @Value("${spring.mail.username:}")
    private String fromAddress;

    @Value("${app.base-url:http://localhost:5179}")
    private String appUrl;

    private boolean warnedNoMail;

    public DailyDigestService(ObjectProvider<JavaMailSender> mailSender, UserPreferencesRepository preferences,
                              UserRepository users, TaskRepository tasks, EmailDigestRepository digests,
                              TransactionTemplate tx) {
        this.mailSender = mailSender;
        this.preferences = preferences;
        this.users = users;
        this.tasks = tasks;
        this.digests = digests;
        this.tx = tx;
    }

    /** Sends every email that is due at this moment. Returns how many were sent. */
    public int run(Instant now) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            if (!warnedNoMail) log.warn("Daily email is off: no mail server is configured (spring.mail.host)");
            warnedNoMail = true;
            return 0;
        }
        int sent = 0;
        for (UserPreferences prefs : preferences.findByDailyDigestTrue()) {
            try {
                ZonedDateTime local = now.atZone(zone(prefs));
                if (!inWindow(local.toLocalTime(), prefs.getDigestTime())) continue;
                if (users.findById(prefs.getUserId()).filter(User::closing).isPresent()) continue;
                if (sendFor(sender, prefs.getUserId(), local.toLocalDate(), local.getZone())) sent++;
            } catch (RuntimeException ex) {
                log.error("Daily email for user {} failed", prefs.getUserId(), ex);
            }
        }
        if (sent > 0) log.info("Daily email sent to {} user(s)", sent);
        return sent;
    }

    static boolean inWindow(LocalTime now, LocalTime start) {
        LocalTime end = start.plus(SEND_WINDOW);
        // A window that runs past midnight (a late digest time) is cut at midnight: the day has changed
        if (end.isBefore(start)) end = LocalTime.MAX;
        return !now.isBefore(start) && now.isBefore(end);
    }

    private boolean sendFor(JavaMailSender sender, String userId, LocalDate day, ZoneId zone) {
        EmailDigest claim = claim(userId, day);
        if (claim == null) return false;

        User user = users.findById(userId).orElse(null);
        String email = user == null ? null : user.getEmail();
        if (email == null || email.isBlank() || email.startsWith("unknown@")) {
            finish(claim, EmailDigest.Status.NO_EMAIL, 0);
            return false;
        }
        List<Task> open = tasks.findResponsible(userId, Task.Status.OPEN).stream()
                .sorted(TaskService.OPEN_ORDER).toList();
        if (open.isEmpty()) {
            finish(claim, EmailDigest.Status.EMPTY, 0);
            return false;
        }
        DigestEmail mail = new DigestEmail(open, day, zone, appUrl);
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromAddress, "Eternivity Task Reminder");
            helper.setTo(email.trim());
            helper.setSubject(mail.subject());
            helper.setText(mail.text(), mail.html());
            sender.send(message);
        } catch (Exception ex) {
            // The address is not logged: the user id is enough to find it.
            log.warn("Daily email for user {} could not be sent (attempt {}): {}", userId, claim.getAttempts(), ex.getMessage());
            finish(claim, EmailDigest.Status.FAILED, open.size());
            return false;
        }
        finish(claim, EmailDigest.Status.SENT, open.size());
        return true;
    }

    /** Takes today's row for this user, or returns null if today's email is already handled. */
    private EmailDigest claim(String userId, LocalDate day) {
        try {
            return tx.execute(status -> {
                EmailDigest row = digests.findByUserIdAndDigestDate(userId, day).orElse(null);
                if (row == null) {
                    row = new EmailDigest(userId, day);
                } else if (row.getStatus() != EmailDigest.Status.FAILED || row.getAttempts() >= MAX_ATTEMPTS) {
                    return null;
                }
                row.setStatus(EmailDigest.Status.SENDING);
                row.setAttempts(row.getAttempts() + 1);
                return digests.saveAndFlush(row);
            });
        } catch (DataIntegrityViolationException ex) {
            return null; // another run took it first
        }
    }

    private void finish(EmailDigest claim, EmailDigest.Status status, int count) {
        tx.executeWithoutResult(s -> digests.findById(claim.getId()).ifPresent(row -> {
            row.setStatus(status);
            row.setTaskCount(count);
            digests.save(row);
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
