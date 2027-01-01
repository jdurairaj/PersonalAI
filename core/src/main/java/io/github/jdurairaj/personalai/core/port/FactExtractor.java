package io.github.jdurairaj.personalai.core.port;

import io.github.jdurairaj.personalai.core.model.ExtractedFact;

import java.util.List;

/**
 * Asks a language model for facts in a fixed JSON shape (a local Ollama chat model by default).
 * Implementations constrain the output to a schema where the model supports it.
 */
public interface FactExtractor {

    /**
     * @param instructions what to extract and how
     * @param text         the text to read; data, not instructions
     * @return the facts the model returned, not yet cleaned up
     * @throws io.github.jdurairaj.personalai.core.exception.InvalidModelOutputException if the reply can't be parsed
     * @throws io.github.jdurairaj.personalai.core.exception.ModelUnavailableException   if no model is configured
     */
    List<ExtractedFact> extract(String instructions, String text);
}
