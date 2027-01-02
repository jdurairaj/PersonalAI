package io.personalai.api.dto;

import io.personalai.core.service.MemoryService;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Body of {@code POST /api/memories}.
 *
 * @param text the memory, one statement or note
 * @param type optional: {@code fact}, {@code preference}, {@code event} or {@code note} (default)
 * @param tags optional labels, normalized to lowercase
 * @param confidence optional, 0 to 1; default 1. Below the review threshold the memory waits in the review queue
 */
public record RememberRequest(
        @NotBlank @Size(max = MemoryService.MAX_CONTENT_LENGTH) String text,
        String type,
        @Size(max = MemoryService.MAX_TAGS) List<String> tags,
        @DecimalMin("0.0") @DecimalMax("1.0") Float confidence) {
}
