package io.personalai.core.exception;

import java.util.UUID;

/** A pending replacement can't be approved because the memory it would replace is no longer current. */
public class ReviewConflictException extends RuntimeException {

    public ReviewConflictException(UUID id) {
        super("Memory " + id + " would replace a memory that is no longer current. Reject it, or supersede"
                + " the current memory instead.");
    }
}
