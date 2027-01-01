package io.github.jdurairaj.personalai.api.dto;

import io.github.jdurairaj.personalai.core.model.ExtractedFact;

import java.util.List;

/** Response of {@code POST /api/extract}: facts found in the text. Nothing is stored. */
public record ExtractResponse(List<Fact> facts) {

    public record Fact(String text, String type, double confidence) {
    }

    public static ExtractResponse from(List<ExtractedFact> facts) {
        return new ExtractResponse(facts.stream()
                .map(f -> new Fact(f.text(), f.type().code(), f.confidence()))
                .toList());
    }
}
