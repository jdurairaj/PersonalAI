package io.personalai.core.exception;

import java.util.UUID;

/** No memory with this id for this user, or it is no longer current. */
public class MemoryNotFoundException extends RuntimeException {

    public MemoryNotFoundException(UUID id, String detail) {
        super("No " + detail + " memory with id " + id + ".");
    }
}
