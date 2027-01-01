package io.github.jdurairaj.personalai.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.jdurairaj.personalai.core.model.Memory;
import io.github.jdurairaj.personalai.core.model.RecalledMemory;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A memory as returned by the API.
 *
 * @param score      hybrid relevance in [0, 1]; results are ordered by it. Omitted when not from a recall
 * @param similarity cosine similarity to the query (1.0 = identical). Omitted when not from a recall
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MemoryResponse(
        UUID id,
        String type,
        String content,
        List<String> tags,
        float confidence,
        String status,
        Instant createdAt,
        Double score,
        Double similarity) {

    public static MemoryResponse from(Memory m) {
        return from(m, null, null);
    }

    public static MemoryResponse from(RecalledMemory r) {
        return from(r.memory(), r.score(), r.similarity());
    }

    private static MemoryResponse from(Memory m, Double score, Double similarity) {
        return new MemoryResponse(m.id(), m.type().code(), m.content(), m.tags(), m.confidence(),
                m.status().code(), m.createdAt(), score, similarity);
    }
}
