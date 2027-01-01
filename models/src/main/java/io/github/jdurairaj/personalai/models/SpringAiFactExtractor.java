package io.github.jdurairaj.personalai.models;

import io.github.jdurairaj.personalai.core.model.ExtractedFact;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.port.FactExtractor;
import org.springframework.ai.chat.model.ChatModel;

import java.util.List;

/** Extracts facts with a Spring AI {@link ChatModel}; the reply is schema-constrained JSON. */
public class SpringAiFactExtractor implements FactExtractor {

    /** Reply shape. Lowercase enum constants become the allowed values in the JSON schema. */
    record Reply(List<Fact> facts) {
    }

    record Fact(String text, Kind type, double confidence) {
    }

    enum Kind { fact, preference, event, note }

    private final StructuredChat<Reply> chat;

    public SpringAiFactExtractor(ChatModel model, String modelName) {
        this.chat = new StructuredChat<>(model, modelName, Reply.class, 2048);
    }

    @Override
    public List<ExtractedFact> extract(String instructions, String text) {
        Reply reply = chat.call(instructions, "Text:\n" + text);
        if (reply == null || reply.facts() == null) {
            return List.of();
        }
        return reply.facts().stream()
                .filter(f -> f != null && f.text() != null && f.type() != null)
                .map(f -> new ExtractedFact(f.text(), MemoryType.fromCode(f.type().name()), f.confidence()))
                .toList();
    }
}
