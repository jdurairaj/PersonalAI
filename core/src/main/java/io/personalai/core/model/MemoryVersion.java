package io.personalai.core.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One version in a memory's history.
 *
 * @param validFrom    when it became current (later than {@code createdAt} if it waited for review)
 * @param validTo      when it stopped being current; {@code null} for the current version
 * @param supersededBy the version that replaced it; {@code null} for the current version
 */
public record MemoryVersion(Memory memory, Instant validFrom, Instant validTo, UUID supersededBy) {

    public MemoryVersion {
        Objects.requireNonNull(memory, "memory");
        Objects.requireNonNull(validFrom, "validFrom");
    }

    public boolean current() {
        return validTo == null;
    }
}
