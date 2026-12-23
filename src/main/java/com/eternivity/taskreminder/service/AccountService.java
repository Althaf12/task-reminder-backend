package com.eternivity.taskreminder.service;

import com.eternivity.taskreminder.google.GoogleCalendarService;
import com.eternivity.taskreminder.model.TaskList;
import com.eternivity.taskreminder.model.User;
import com.eternivity.taskreminder.repository.TaskListRepository;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Closing an Eternivity account: no emails, calendar feed or Google updates while it is closing, then
 * everything of the user's goes. Shared lists follow the usual rules: a list they own is deleted, and on
 * other people's lists they leave.
 */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final JdbcTemplate jdbc;
    private final EntityManager entities;
    private final TaskListRepository lists;
    private final ListService listService;
    private final GoogleCalendarService google;
    private final TransactionTemplate tx;

    public AccountService(JdbcTemplate jdbc, EntityManager entities, TaskListRepository lists, ListService listService,
                          GoogleCalendarService google, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.entities = entities;
        this.lists = lists;
        this.listService = listService;
        this.google = google;
        this.tx = tx;
    }

    @Transactional
    public void pause(String userId) {
        jdbc.update("UPDATE users SET status = ? WHERE user_id = ?", User.CLOSING, userId);
    }

    @Transactional
    public void resume(String userId) {
        jdbc.update("UPDATE users SET status = 'ACTIVE' WHERE user_id = ? AND status = ?", userId, User.CLOSING);
    }

    /** Removes everything of the user's here, or nothing. The calendar at Google goes first, if Google lets us. */
    public void erase(String userId) {
        try {
            google.disconnect(userId);
        } catch (RuntimeException ex) {
            // Never a reason to keep someone's data: the access key is erased below either way
            log.warn("Could not remove the Google calendar of user {}: {}", userId, ex.getMessage());
        }
        tx.executeWithoutResult(s -> {
            for (TaskList list : lists.findForMember(userId)) {
                if (list.getOwnerId().equals(userId)) listService.delete(userId, list.getId());
                else listService.removeMember(userId, list.getId(), userId);
            }
            entities.flush();
            entities.clear();
            jdbc.update("UPDATE tasks SET completed_by = NULL WHERE completed_by = ?", userId);
            jdbc.update("DELETE FROM task_reminders WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM tasks WHERE user_id = ?", userId);
            // Preferences, email records and the Google rows go with the user (ON DELETE CASCADE)
            jdbc.update("DELETE FROM users WHERE user_id = ?", userId);
        });
        log.info("Erased everything of user {}", userId);
    }
}
