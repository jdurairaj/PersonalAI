package io.github.jdurairaj.personalai.api.dto;

import java.util.List;

/** Response of {@code GET /api/recall}: closest memories first. */
public record RecallResponse(String query, List<MemoryResponse> results) {
}
