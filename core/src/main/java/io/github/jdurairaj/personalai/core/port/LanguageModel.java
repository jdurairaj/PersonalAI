package io.github.jdurairaj.personalai.core.port;

/**
 * A text-generating model (a local Ollama chat model by default). Used to answer questions from
 * recalled memories and, later, to extract facts.
 */
public interface LanguageModel {

    /**
     * @param systemPrompt instructions for the model
     * @param userPrompt   the task, including any data
     * @return the model's reply as plain text
     * @throws io.github.jdurairaj.personalai.core.exception.ModelUnavailableException if no model is configured
     */
    String generate(String systemPrompt, String userPrompt);
}
