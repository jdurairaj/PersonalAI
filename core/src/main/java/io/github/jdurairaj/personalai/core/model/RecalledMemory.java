package io.github.jdurairaj.personalai.core.model;

/**
 * A memory returned from recall.
 *
 * @param score      hybrid relevance in [0, 1] that the results are ordered by; 1.0 = first in both the
 *                   vector and keyword results and brand new
 * @param similarity cosine similarity between the query and the memory embedding (1.0 = identical)
 */
public record RecalledMemory(Memory memory, double score, double similarity) {
}
