package com.eternivity.taskreminder.google;

import com.eternivity.taskreminder.repository.GoogleConnectionRepository;
import com.eternivity.taskreminder.service.TasksChangedEvent;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Starts a sync in the background once a task change is saved, and every 15 minutes for everyone, which also
 * retries what failed. Changes made while a user's sync waits share that one run.
 */
@Component
@ConditionalOnProperty(name = "app.google.sync-enabled", havingValue = "true", matchIfMissing = true)
public class GoogleSyncTrigger {

    private final GoogleCalendarService service;
    private final GoogleConnectionRepository connections;
    private final GoogleSettings settings;
    private final Set<String> waiting = ConcurrentHashMap.newKeySet();
    private final ExecutorService workers = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "google-sync");
        t.setDaemon(true);
        return t;
    });

    public GoogleSyncTrigger(GoogleCalendarService service, GoogleConnectionRepository connections, GoogleSettings settings) {
        this.service = service;
        this.connections = connections;
        this.settings = settings;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onTasksChanged(TasksChangedEvent event) {
        if (!settings.available()) return;
        event.userIds().stream().filter(connections::existsById).forEach(this::soon);
    }

    /** Right after connecting, to fill the new calendar. */
    public void soon(String userId) {
        if (!waiting.add(userId)) return;
        workers.execute(() -> {
            waiting.remove(userId);
            service.sync(userId);
        });
    }

    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT15M")
    public void everyone() {
        if (!settings.available()) return;
        connections.findByStatus(GoogleConnection.Status.ACTIVE).forEach(c -> soon(c.getUserId()));
    }

    @PreDestroy
    void stop() {
        workers.shutdownNow();
    }
}
