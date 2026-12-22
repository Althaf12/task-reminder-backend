package com.eternivity.taskreminder.service;

import java.util.Set;

/** Tasks these users are responsible for may have changed; their Google Calendar is brought up to date. */
public record TasksChangedEvent(Set<String> userIds) {
    public TasksChangedEvent {
        userIds = Set.copyOf(userIds);
    }
}
