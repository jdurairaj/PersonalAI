package io.github.jdurairaj.personalai.models;

import io.github.jdurairaj.personalai.core.port.LanguageModel;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.Objects;

/**
 * Adapts any Spring AI {@link ChatModel} (Ollama by default) to the core {@link LanguageModel} port.
 * Model options, including turning off reasoning ({@code spring.ai.ollama.chat.think=false}), come from
 * configuration.
 */
public class SpringAiLanguageModel implements LanguageModel {

    private final ChatModel model;

    public SpringAiLanguageModel(ChatModel model) {
        this.model = Objects.requireNonNull(model, "model");
    }

    @Override
    public String generate(String systemPrompt, String userPrompt) {
        var response = model.call(new Prompt(List.of(new SystemMessage(systemPrompt), new UserMessage(userPrompt))));
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return "";
        }
        String text = response.getResult().getOutput().getText();
        return text == null ? "" : text;
    }
}
