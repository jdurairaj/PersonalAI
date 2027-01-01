package io.github.jdurairaj.personalai.api.dto;

import io.github.jdurairaj.personalai.core.model.Answer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Response of {@code GET /api/ask}.
 *
 * @param answer  the answer, citing memories as {@code [1]}, {@code [2]}…
 * @param sources the cited memories; {@code ref} matches the number in the answer
 */
public record AskResponse(String question, String answer, List<Source> sources) {

    public record Source(int ref, UUID id, String content, Instant createdAt) {
    }

    public static AskResponse from(String question, Answer a) {
        return new AskResponse(question, a.text(), a.sources().stream()
                .map(s -> new Source(s.ref(), s.memory().id(), s.memory().content(), s.memory().createdAt()))
                .toList());
    }
}
