package io.github.jdurairaj.personalai.core.port;

/**
 * Turns text into a vector. Implemented by a model provider adapter (Ollama, OpenAI, ...).
 */
public interface Embedder {

    float[] embed(String text);

    /** Vector length this embedder produces. Must match the database column. */
    int dimensions();
}
