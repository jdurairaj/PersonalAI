package io.github.jdurairaj.personalai.models;

import io.github.jdurairaj.personalai.core.exception.InvalidModelOutputException;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.retry.TransientAiException;

import java.util.List;
import java.util.Objects;

/**
 * One chat call whose reply must be JSON of type {@code T}. With Ollama the reply is constrained to the
 * JSON schema of {@code T} at decode time; other models get the schema as instructions.
 *
 * <p>Per-request Ollama options replace the configured defaults, so the model name and "no reasoning"
 * are set again on every request.
 *
 * <p>Greedy decoding (temperature 0) with a schema can make small models loop on the same tokens.
 * A low but non-zero temperature, a repeat penalty and an output cap prevent that; a loop Ollama
 * still aborts is reported as unusable output, so the caller's single retry applies.
 */
final class StructuredChat<T> {

    private final ChatModel model;
    private final String modelName;
    private final BeanOutputConverter<T> converter;
    private final int maxTokens;

    /** @param maxTokens upper bound on the reply length, so a runaway reply stops early */
    StructuredChat(ChatModel model, String modelName, Class<T> type, int maxTokens) {
        this.model = Objects.requireNonNull(model, "model");
        this.modelName = modelName;
        this.converter = new BeanOutputConverter<>(type);
        this.maxTokens = maxTokens;
    }

    /** @return the parsed reply, or {@code null} if the model returned nothing */
    T call(String instructions, String userPrompt) {
        Prompt prompt = model instanceof OllamaChatModel
                ? new Prompt(List.of(new SystemMessage(instructions), new UserMessage(userPrompt)), ollamaOptions())
                : new Prompt(List.of(new SystemMessage(instructions + "\n" + converter.getFormat()),
                        new UserMessage(userPrompt)));
        ChatResponse response;
        try {
            response = model.call(prompt);
        } catch (TransientAiException e) {
            if (String.valueOf(e.getMessage()).contains("repeat limit")) {
                throw new InvalidModelOutputException("The model repeated itself and was stopped", e);
            }
            throw e;
        }
        String text = response == null || response.getResult() == null || response.getResult().getOutput() == null
                ? null : response.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return converter.convert(text);
        } catch (RuntimeException e) {
            throw new InvalidModelOutputException("The model's reply didn't match the expected JSON", e);
        }
    }

    private OllamaChatOptions ollamaOptions() {
        var builder = OllamaChatOptions.builder()
                .format(converter.getJsonSchemaMap())
                .temperature(0.2)
                .repeatPenalty(1.1)
                .numPredict(maxTokens)
                .disableThinking();
        if (modelName != null && !modelName.isBlank()) {
            builder.model(modelName);
        }
        return builder.build();
    }
}
