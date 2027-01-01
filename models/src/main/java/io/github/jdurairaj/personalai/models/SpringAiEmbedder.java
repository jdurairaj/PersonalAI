package io.github.jdurairaj.personalai.models;

import io.github.jdurairaj.personalai.core.port.Embedder;
import org.springframework.ai.embedding.EmbeddingModel;

import java.util.Objects;

/**
 * Adapts any Spring AI {@link EmbeddingModel} (Ollama by default) to the core {@link Embedder} port.
 */
public class SpringAiEmbedder implements Embedder {

    private final EmbeddingModel model;
    private final int dimensions;

    public SpringAiEmbedder(EmbeddingModel model, int dimensions) {
        this.model = Objects.requireNonNull(model, "model");
        if (dimensions <= 0) {
            throw new IllegalArgumentException("dimensions must be positive");
        }
        this.dimensions = dimensions;
    }

    @Override
    public float[] embed(String text) {
        return model.embed(text);
    }

    @Override
    public int dimensions() {
        return dimensions;
    }
}
