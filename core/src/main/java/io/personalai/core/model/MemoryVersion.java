package io.personalai.core.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One version in a memory's history.
 *
 * @param validTo      when it stopped being current; {@code null} for the current version
 * @param supersededBy the version that replaced it; {@code null} for the current version
 */
public record MemoryVersion(Memory memory, Instant validTo, UUID supersededBy) {

    public MemoryVersion {
        Objects.requireNonNull(memory, "memory");
    }

    public boolean current() {
        return validTo == null;
    }
}
