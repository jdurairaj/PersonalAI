package io.github.jdurairaj.personalai.core.model;

import java.util.Objects;

/**
 * A single durable fact found in free text, not yet stored.
 *
 * @param text       one self-contained sentence, e.g. "Sam has violin lessons on Tuesdays"
 * @param type       what kind of memory it would become
 * @param confidence how sure the model is that the text states this, 0 to 1
 */
public record ExtractedFact(String text, MemoryType type, double confidence) {

    public ExtractedFact {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(type, "type");
    }
}
