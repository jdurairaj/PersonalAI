package io.github.jdurairaj.personalai.core.model;

import java.util.Objects;

/**
 * A fact with its verdict against stored memories.
 *
 * @param related the stored memory it duplicates, updates or contradicts; {@code null} for {@link Verdict#NEW}
 * @param reason  one short sentence from the model, or why no model call was needed
 */
public record ClassifiedFact(ExtractedFact fact, Verdict verdict, Memory related, String reason) {

    public ClassifiedFact {
        Objects.requireNonNull(fact, "fact");
        Objects.requireNonNull(verdict, "verdict");
        if ((verdict == Verdict.NEW) != (related == null)) {
            throw new IllegalArgumentException("a related memory is required for every verdict except NEW");
        }
    }
}
