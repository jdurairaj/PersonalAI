package io.github.jdurairaj.personalai.api.dto;

import io.github.jdurairaj.personalai.core.service.MemoryService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Body of {@code POST /api/memories}.
 *
 * @param text the memory, one statement or note
 * @param type optional: {@code fact}, {@code preference}, {@code event} or {@code note} (default)
 * @param tags optional labels, normalized to lowercase
 */
public record RememberRequest(
        @NotBlank @Size(max = MemoryService.MAX_CONTENT_LENGTH) String text,
        String type,
        @Size(max = MemoryService.MAX_TAGS) List<String> tags) {
}
