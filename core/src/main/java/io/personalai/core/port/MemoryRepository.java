package io.personalai.core.port;

import io.personalai.core.model.MemoryStatus;
import io.personalai.core.model.MemoryType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

    /**
     * Atomically inserts {@code row} and closes {@code supersedesId}: the old memory gets
     * {@code status = superseded}, {@code valid_to = now} and {@code superseded_by = new id}.
     * A {@code null} type or tags in {@code row} are taken from the old memory.
     *
     * @return the new memory, or empty (and nothing written) when {@code supersedesId} is not a
     *         current memory of this user
     */
    Optional<Replacement> insertSuperseding(NewMemoryRow row, UUID supersedesId);

    /** Every version linked to {@code memoryId} through {@code superseded_by}, oldest first; empty if unknown. */
    List<Version> history(UUID userId, UUID memoryId);

    record Replacement(UUID id, Instant createdAt, MemoryType type, List<String> tags) {
    }

    /** @param validTo {@code null} while current */
    record Version(Candidate candidate, Instant validTo, UUID supersededBy) {
    }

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
