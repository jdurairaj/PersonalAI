package io.github.jdurairaj.personalai.api.dto;

import java.util.List;

/** Response of {@code GET /api/memories}: newest first. */
public record MemoryListResponse(List<MemoryResponse> memories) {
}
