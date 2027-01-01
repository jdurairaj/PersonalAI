package io.github.jdurairaj.personalai.core.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A single, atomic memory as seen by the application (content already decrypted).
 */
public record Memory(
        UUID id,
        UUID userId,
        MemoryType type,
        String content,
        List<String> tags,
        float confidence,
        MemoryStatus status,
        Instant createdAt) {

    public Memory {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
