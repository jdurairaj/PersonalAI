package io.github.jdurairaj.personalai.core.port;

import io.github.jdurairaj.personalai.core.model.MemoryStatus;
import io.github.jdurairaj.personalai.core.model.MemoryType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Persistence for memories. Content arrives already encrypted; the repository never sees plaintext
 * except {@code searchText}, which feeds the full-text index in standard security mode.
 */
public interface MemoryRepository {

    Stored insert(NewMemoryRow row);

    /** Active, currently valid memories closest to {@code queryVector}, best first. */
    List<Candidate> nearest(UUID userId, float[] queryVector, int limit);

    /**
     * Active, currently valid memories matching any word of {@code query} in the full-text index,
     * best first. Empty in strict security mode (no index is written).
     */
    List<Candidate> keywordMatches(UUID userId, String query, float[] queryVector, int limit);

    /** Newest active memories, optionally filtered by type and/or tag. */
    List<Candidate> listRecent(UUID userId, MemoryType type, String tag, int limit);

    /** Rows written with the given encryption version (used to migrate M1 plaintext rows). */
    List<Candidate> findByEncVersion(UUID userId, int encVersion, int limit);

    void updateContent(UUID memoryId, byte[] contentEncrypted, int encVersion);

    long countActive(UUID userId);

    record NewMemoryRow(
            UUID userId,
            MemoryType type,
            byte[] contentEncrypted,
            int encVersion,
            String searchText,
            float[] embedding,
            List<String> tags,
            float confidence,
            MemoryStatus status) {
    }

    record Stored(UUID id, Instant createdAt) {
    }

    /** @param similarity cosine similarity to the query vector (0 when not from a search) */
    record Candidate(
            UUID id,
            UUID userId,
            MemoryType type,
            byte[] contentEncrypted,
            int encVersion,
            List<String> tags,
            float confidence,
            MemoryStatus status,
            Instant createdAt,
            double similarity) {
    }
}
