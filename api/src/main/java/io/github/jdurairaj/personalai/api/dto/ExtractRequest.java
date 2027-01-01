package io.github.jdurairaj.personalai.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /api/extract}: free text such as a pasted chat or a note. */
public record ExtractRequest(@NotBlank @Size(max = 20_000) String text) {
}
