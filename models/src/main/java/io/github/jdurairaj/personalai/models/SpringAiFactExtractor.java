package io.github.jdurairaj.personalai.models;

import io.github.jdurairaj.personalai.core.exception.InvalidModelOutputException;
import io.github.jdurairaj.personalai.core.model.ExtractedFact;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.port.FactExtractor;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;

import java.util.List;
import java.util.Objects;

/**
 * Extracts facts with a Spring AI {@link ChatModel}. With Ollama the reply is constrained to a JSON schema
 * at decode time, so it is always valid JSON of the right shape. Other models get the schema as
 * instructions instead.
 */
public class SpringAiFactExtractor implements FactExtractor {

    /** Reply shape. Lowercase enum constants become the allowed values in the JSON schema. */
    record Reply(List<Fact> facts) {
    }

    record Fact(String text, Kind type, double confidence) {
    }

    enum Kind { fact, preference, event, note }

    private final ChatModel model;
    private final String modelName;
    private final BeanOutputConverter<Reply> converter = new BeanOutputConverter<>(Reply.class);

    /**
     * @param modelName the configured chat model. Per-request options replace the configured defaults,
     *                  so the model and "no reasoning" must be set again on each extraction request.
     */
    public SpringAiFactExtractor(ChatModel model, String modelName) {
        this.model = Objects.requireNonNull(model, "model");
        this.modelName = modelName;
    }

    @Override
    public List<ExtractedFact> extract(String instructions, String text) {
        String reply = call(instructions, "Text:\n" + text);
        Reply parsed;
        try {
            parsed = converter.convert(reply);
        } catch (RuntimeException e) {
            throw new InvalidModelOutputException("The model's reply was not valid fact JSON", e);
        }
        if (parsed == null || parsed.facts() == null) {
            return List.of();
        }
        return parsed.facts().stream()
                .filter(f -> f != null && f.text() != null && f.type() != null)
                .map(f -> new ExtractedFact(f.text(), MemoryType.fromCode(f.type().name()), f.confidence()))
                .toList();
    }

    private OllamaChatOptions ollamaOptions() {
        var builder = OllamaChatOptions.builder()
                .format(converter.getJsonSchemaMap())
                .temperature(0.0)
                .disableThinking();
        if (modelName != null && !modelName.isBlank()) {
            builder.model(modelName);
        }
        return builder.build();
    }

    private String call(String instructions, String userPrompt) {
        Prompt prompt;
        if (model instanceof OllamaChatModel) {
            prompt = new Prompt(List.of(new SystemMessage(instructions), new UserMessage(userPrompt)),
                    ollamaOptions());
        } else {
            prompt = new Prompt(List.of(new SystemMessage(instructions + "\n" + converter.getFormat()),
                    new UserMessage(userPrompt)));
        }
        var response = model.call(prompt);
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return "";
        }
        String out = response.getResult().getOutput().getText();
        return out == null ? "" : out;
    }
}
