package com.eternivity.taskreminder.digest;

import com.eternivity.taskreminder.TestDatabase;
import com.eternivity.taskreminder.model.EmailDigest;
import com.eternivity.taskreminder.model.Task;
import com.eternivity.taskreminder.model.UserPreferences;
import com.eternivity.taskreminder.repository.EmailDigestRepository;
import com.eternivity.taskreminder.repository.TaskRepository;
import com.eternivity.taskreminder.repository.UserPreferencesRepository;
import com.eternivity.taskreminder.service.UserService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The morning email, with a fake mail server and a fixed clock. Users are in Asia/Kolkata (UTC+05:30). */
@SpringBootTest
class DailyDigestTest {

    private static final String DATABASE_URL = TestDatabase.start();
    /** 09:00 in Kolkata on 24 December 2026. */
    private static final Instant NINE_IN_KOLKATA = Instant.parse("2026-12-24T03:30:00Z");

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

    @Autowired DailyDigestService digest;
    @Autowired UserService users;
    @Autowired TaskRepository tasks;
    @Autowired UserPreferencesRepository preferences;
    @Autowired EmailDigestRepository digests;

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

    private void task(String userId, String title, Instant due, Task.Status status) {
        Task t = new Task();
        t.setUserId(userId);
        t.setTitle(title);
        t.setDueAt(due);
        t.setStatus(status);
        tasks.save(t);
    }

    private static String body(MimeMessage m) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        m.writeTo(out);
        return out.toString(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void sendsOnceAtNineLocalTimeWithOpenTasksOnly() throws Exception {
        String me = user("me@example.com");
        task(me, "Pay <b>rent</b>", Instant.parse("2026-12-23T10:00:00Z"), Task.Status.OPEN);   // yesterday: overdue
        task(me, "Call the bank", Instant.parse("2026-12-24T08:00:00Z"), Task.Status.OPEN);     // today 13:30
        task(me, "Read a book", null, Task.Status.OPEN);
        task(me, "Finished thing", null, Task.Status.DONE);

        assertThat(digest.run(NINE_IN_KOLKATA.minusSeconds(60))).isZero();   // 08:59: too early
        assertThat(digest.run(NINE_IN_KOLKATA)).isEqualTo(1);
        assertThat(digest.run(NINE_IN_KOLKATA.plusSeconds(300))).isZero();   // already sent today

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail, times(1)).send(sent.capture());
        MimeMessage m = sent.getValue();
        assertThat(m.getAllRecipients()[0].toString()).isEqualTo("me@example.com");
        assertThat(m.getSubject()).isEqualTo("3 open tasks (1 overdue, 1 due today) · Thu 24 Dec");
        assertThat(m.getContent()).isInstanceOf(MimeMultipart.class);
        String raw = body(m);
        String html = raw.substring(raw.indexOf("Content-Type: text/html"));
        assertThat(html).contains("Pay &lt;b&gt;rent&lt;/b&gt;").doesNotContain("Pay <b>rent</b>");
        assertThat(raw).contains("Call the bank").contains("1:30 PM").doesNotContain("Finished thing");

        EmailDigest row = digests.findByUserIdAndDigestDate(me, LocalDate.of(2026, 12, 24)).orElseThrow();
        assertThat(row.getStatus()).isEqualTo(EmailDigest.Status.SENT);
        assertThat(row.getTaskCount()).isEqualTo(3);

        // The next morning it goes out again
        assertThat(digest.run(NINE_IN_KOLKATA.plusSeconds(86_400))).isEqualTo(1);
    }

    @Test
    void skipsUsersWithNothingOpenOrTheEmailTurnedOff() {
        String idle = user("idle@example.com");
        task(idle, "Done already", null, Task.Status.DONE);
        String quiet = user("quiet@example.com");
        task(quiet, "Something", null, Task.Status.OPEN);
        UserPreferences prefs = preferences.findById(quiet).orElseThrow();
        prefs.setDailyDigest(false);
        preferences.save(prefs);

        assertThat(digest.run(NINE_IN_KOLKATA)).isZero();
        verify(mail, never()).send(any(MimeMessage.class));
        assertThat(digests.findByUserIdAndDigestDate(idle, LocalDate.of(2026, 12, 24)).orElseThrow().getStatus())
                .isEqualTo(EmailDigest.Status.EMPTY);
    }

    @Test
    void retriesAFailedSendThreeTimesAtMost() {
        String me = user("me@example.com");
        task(me, "Something", null, Task.Status.OPEN);
        doThrow(new MailSendException("down")).when(mail).send(any(MimeMessage.class));

        for (int i = 0; i < 5; i++) digest.run(NINE_IN_KOLKATA.plusSeconds(300L * i));
        verify(mail, times(DailyDigestService.MAX_ATTEMPTS)).send(any(MimeMessage.class));
        EmailDigest row = digests.findByUserIdAndDigestDate(me, LocalDate.of(2026, 12, 24)).orElseThrow();
        assertThat(row.getStatus()).isEqualTo(EmailDigest.Status.FAILED);
        assertThat(row.getAttempts()).isEqualTo(3);
    }

    @Test
    void missedMorningIsSentWithinThreeHoursButNotLater() {
        String me = user("me@example.com");
        task(me, "Something", null, Task.Status.OPEN);
        assertThat(digest.run(NINE_IN_KOLKATA.plusSeconds(3 * 3600))).isZero();  // 12:00: too late
        assertThat(digest.run(NINE_IN_KOLKATA.plusSeconds(2 * 3600))).isEqualTo(1);  // 11:00: still sent
    }

    @Test
    void windowStopsAtMidnight() {
        assertThat(DailyDigestService.inWindow(LocalTime.of(23, 30), LocalTime.of(22, 0))).isTrue();
        assertThat(DailyDigestService.inWindow(LocalTime.of(0, 30), LocalTime.of(22, 0))).isFalse();
        assertThat(DailyDigestService.inWindow(LocalTime.of(8, 59), LocalTime.of(9, 0))).isFalse();
    }
}
