package io.personalai.core.model;

import java.util.Objects;

/**
 * A memory waiting for review.
 *
 * @param supersedes the current memory it would replace once approved, or {@code null} for a new fact
 */
public record PendingMemory(Memory memory, Memory supersedes) {

    public PendingMemory {
        Objects.requireNonNull(memory, "memory");
    }
}
