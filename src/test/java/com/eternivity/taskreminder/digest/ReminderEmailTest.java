package com.eternivity.taskreminder.digest;

import com.eternivity.taskreminder.TestDatabase;
import com.eternivity.taskreminder.dto.PreferencesDto.PreferencesRequest;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.TaskReminder;
import com.eternivity.taskreminder.repository.EmailDigestRepository;
import com.eternivity.taskreminder.repository.TaskReminderRepository;
import com.eternivity.taskreminder.repository.TaskRepository;
import com.eternivity.taskreminder.repository.UserPreferencesRepository;
import com.eternivity.taskreminder.service.TaskService;
import com.eternivity.taskreminder.service.UserService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Reminder emails, sent when the app has not shown the reminder. A fake mail server; users in Asia/Kolkata. */
@SpringBootTest
class ReminderEmailTest {

    private static final String DATABASE_URL = TestDatabase.start();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> DATABASE_URL);
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> "");
        registry.add("jwt.secret", () -> "test-only-secret-that-is-long-enough-for-hmac-signing!!");
        registry.add("spring.cloud.vault.enabled", () -> false);
        registry.add("app.digest.enabled", () -> false);
        registry.add("app.reminder-email.enabled", () -> false);
        registry.add("spring.mail.username", () -> "tasks@example.com");
        registry.add("app.base-url", () -> "https://tasks.example.com");
    }

    @MockitoBean
    JavaMailSender mail;

    @Autowired ReminderEmailService reminderEmails;
    @Autowired TaskService taskService;
    @Autowired UserService users;
    @Autowired TaskRepository tasks;
    @Autowired TaskReminderRepository reminders;
    @Autowired UserPreferencesRepository preferences;
    @Autowired EmailDigestRepository digests;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    @BeforeEach
    void cleanSlate() {
        digests.deleteAll();
        tasks.deleteAll();
        preferences.deleteAll();
        reset(mail);
        when(mail.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
    }

    private String user(String email) {
        String id = UUID.randomUUID().toString();
        users.seen(id, email, "Asia/Kolkata");
        return id;
    }

    /** A task with one reminder at the given time. */
    private Task task(String userId, String title, String category, Instant remindAt) {
        Task t = new Task();
        t.setUserId(userId);
        t.setTitle(title);
        t.setCategory(category);
        t.setDueAt(remindAt.plus(Duration.ofHours(1)));
        t.getReminders().add(new TaskReminder(t, remindAt));
        return tasks.save(t);
    }

    private static String body(MimeMessage m) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        m.writeTo(out);
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void aDueReminderIsEmailedOnceAfterGivingTheOpenAppTwoMinutes() throws Exception {
        String me = user("me@example.com");
        Instant at = now.minus(Duration.ofSeconds(30));
        task(me, "Pay <b>rent</b>", "Household", at);

        assertThat(reminderEmails.run(at.plus(Duration.ofSeconds(90)))).isZero();   // the app may still show it
        assertThat(reminderEmails.run(at.plus(Duration.ofMinutes(2)))).isEqualTo(1);
        assertThat(reminderEmails.run(at.plus(Duration.ofMinutes(3)))).isZero();    // sent already

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail, times(1)).send(sent.capture());
        MimeMessage m = sent.getValue();
        assertThat(m.getAllRecipients()[0].toString()).isEqualTo("me@example.com");
        assertThat(m.getSubject()).isEqualTo("Reminder: Pay <b>rent</b>");
        String raw = body(m);
        assertThat(raw.substring(raw.indexOf("Content-Type: text/html")))
                .contains("Pay &lt;b&gt;rent&lt;/b&gt;").doesNotContain("Pay <b>rent</b>").contains("Household");
    }

    @Test
    void aReminderTheAppAlreadyShowedIsNotEmailed() {
        String me = user("me@example.com");
        task(me, "Call the bank", null, now.minus(Duration.ofMinutes(1)));

        assertThat(taskService.dueReminders(me)).hasSize(1);   // the open app fetched and showed it
        assertThat(reminderEmails.run(now.plus(Duration.ofMinutes(5)))).isZero();
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @Test
    void nothingIsSentForDismissedDoneOldOrTurnedOffReminders() {
        String me = user("me@example.com");
        Task dismissed = task(me, "Dismissed", null, now.minus(Duration.ofMinutes(10)));
        taskService.dismissReminder(me, dismissed.getReminders().get(0).getId());
        Task done = task(me, "Done", null, now.minus(Duration.ofMinutes(10)));
        taskService.complete(me, done.getId());
        task(me, "Four hours ago", null, now.minus(Duration.ofHours(4)));
        task(me, "Still to come", null, now.plus(Duration.ofHours(1)));

        String quiet = user("quiet@example.com");
        users.updatePreferences(quiet, new PreferencesRequest(null, null, null, null, false));
        task(quiet, "Turned off", null, now.minus(Duration.ofMinutes(10)));

        assertThat(reminderEmails.run(now)).isZero();
        verify(mail, never()).send(any(MimeMessage.class));
    }

    @Test
    void remindersDueTogetherGoInOneEmailAndAFailedSendIsTriedThreeTimes() throws Exception {
        String me = user("me@example.com");
        task(me, "Send report", "Office", now.minus(Duration.ofMinutes(5)));
        task(me, "Fix tap", "Household", now.minus(Duration.ofMinutes(4)));
        doThrow(new MailSendException("down")).when(mail).send(any(MimeMessage.class));

        for (int i = 0; i < 5; i++) assertThat(reminderEmails.run(now.plus(Duration.ofMinutes(i)))).isZero();
        ArgumentCaptor<MimeMessage> tried = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail, times(3)).send(tried.capture());
        assertThat(tried.getValue().getSubject()).isEqualTo("2 reminders: Fix tap, Send report");
        String raw = body(tried.getValue());
        assertThat(raw.indexOf("Household")).isLessThan(raw.indexOf("Office"));
    }
}
