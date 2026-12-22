package com.eternivity.taskreminder.digest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Checks every minute for reminders to email. Run one backend instance; claiming still stops doubles. */
@Component
@ConditionalOnProperty(name = "app.reminder-email.enabled", havingValue = "true", matchIfMissing = true)
public class ReminderEmailScheduler {

    private final ReminderEmailService service;

    public ReminderEmailScheduler(ReminderEmailService service) {
        this.service = service;
    }

    @Scheduled(cron = "30 * * * * *")
    public void run() {
        service.run(Instant.now());
    }
}
