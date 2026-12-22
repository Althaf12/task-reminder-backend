package com.eternivity.taskreminder.exception;

/** The user can see the thing but may not do this to it (only a list's owner may). */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
