package com.eternivity.taskreminder.digest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Checks every five minutes whose morning it is. Users live in different time zones, so a single
 * 09:00 cron would be wrong for most of them. Run one backend instance; the database still stops doubles.
 */
@Component
@ConditionalOnProperty(name = "app.digest.enabled", havingValue = "true", matchIfMissing = true)
public class DailyDigestScheduler {

    private final DailyDigestService service;

    public DailyDigestScheduler(DailyDigestService service) {
        this.service = service;
    }

    @Scheduled(cron = "0 */5 * * * *")
    public void run() {
        service.run(Instant.now());
    }
}
