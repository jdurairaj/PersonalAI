package io.personalai.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.personalai.core.model.PendingMemory;

import java.util.List;

/** Response of {@code GET /api/review}: memories waiting for review, oldest first. */
public record ReviewResponse(List<Item> pending) {

    /**
     * @param memory     the pending memory
     * @param supersedes the current memory it would replace once approved; omitted for a new fact
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(MemoryResponse memory, MemoryResponse supersedes) {
    }

    public static ReviewResponse from(List<PendingMemory> pending) {
        return new ReviewResponse(pending.stream()
                .map(p -> new Item(MemoryResponse.from(p.memory()),
                        p.supersedes() == null ? null : MemoryResponse.from(p.supersedes())))
                .toList());
    }
}
