package io.personalai.api.dto;

import io.personalai.core.service.MemoryService;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Body of {@code POST /api/memories/{id}/supersede}: the new version of a memory.
 *
 * @param type       optional; keeps the old memory's type when omitted
 * @param tags       optional; keeps the old memory's tags when omitted
 * @param confidence optional, 0 to 1; default 1. Below the review threshold the new version waits in the review
 *                   queue and the old one stays current until it is approved
 */
public record SupersedeRequest(
        @NotBlank @Size(max = MemoryService.MAX_CONTENT_LENGTH) String text,
        String type,
        @Size(max = MemoryService.MAX_TAGS) List<String> tags,
        @DecimalMin("0.0") @DecimalMax("1.0") Float confidence) {
}
