package io.personalai.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.personalai.core.model.MemoryVersion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Response of {@code GET /api/memories/{id}/history}: every version, oldest first. */
public record HistoryResponse(List<Version> versions) {

    /**
     * @param validTo      when it stopped being current; omitted for the current version
     * @param supersededBy the id of the version that replaced it; omitted for the current version
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Version(UUID id, String type, String content, List<String> tags, String status,
                          Instant validFrom, Instant validTo, UUID supersededBy) {
    }

    public static HistoryResponse from(List<MemoryVersion> versions) {
        return new HistoryResponse(versions.stream().map(v -> new Version(
                v.memory().id(), v.memory().type().code(), v.memory().content(), v.memory().tags(),
                v.memory().status().code(), v.memory().createdAt(), v.validTo(), v.supersededBy())).toList());
    }
}
