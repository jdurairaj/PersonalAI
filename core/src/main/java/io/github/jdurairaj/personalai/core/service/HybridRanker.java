package io.github.jdurairaj.personalai.core.service;

import io.github.jdurairaj.personalai.core.port.MemoryRepository.Candidate;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Merges vector and keyword results with Reciprocal Rank Fusion (RRF), then applies a small recency
 * boost so that, between equally relevant memories, the newer one wins.
 *
 * <pre>
 * rrf(m)   = Σ over lists containing m of  weight / (K + rank)        (rank starts at 1)
 * score(m) = rrf(m) × (1 + recencyWeight × 0.5^(ageDays / halfLifeDays)) / maxScore
 * </pre>
 *
 * {@code maxScore} is the score of a brand-new memory ranked first in both lists, so scores fall in [0, 1]
 * and results are always returned in descending score order.
 */
public final class HybridRanker {

    /** Standard RRF damping constant. */
    static final int K = 60;

    private final double vectorWeight;
    private final double keywordWeight;
    private final double recencyWeight;
    private final double halfLifeDays;

    public HybridRanker(double vectorWeight, double keywordWeight, double recencyWeight, double halfLifeDays) {
        if (vectorWeight < 0 || keywordWeight < 0 || recencyWeight < 0 || halfLifeDays <= 0
                || vectorWeight + keywordWeight == 0) {
            throw new IllegalArgumentException("weights must be >= 0 (vector + keyword > 0) and halfLifeDays > 0");
        }
        this.vectorWeight = vectorWeight;
        this.keywordWeight = keywordWeight;
        this.recencyWeight = recencyWeight;
        this.halfLifeDays = halfLifeDays;
    }

    public static HybridRanker defaults() {
        return new HybridRanker(1.0, 1.0, 0.01, 180);
    }

    /** A fused result: the candidate and its normalized score in [0, 1]. */
    public record Ranked(Candidate candidate, double score) {
    }

    public List<Ranked> rank(List<Candidate> vectorHits, List<Candidate> keywordHits, int limit, Instant now) {
        Map<UUID, Double> rrf = new LinkedHashMap<>();
        Map<UUID, Candidate> byId = new LinkedHashMap<>();
        accumulate(vectorHits, vectorWeight, rrf, byId);
        accumulate(keywordHits, keywordWeight, rrf, byId);

        double max = maxScore();
        return byId.values().stream()
                .map(c -> new Ranked(c, finalScore(rrf.get(c.id()), c.createdAt(), now) / max))
                .sorted(Comparator.comparingDouble(Ranked::score).reversed())
                .limit(limit)
                .toList();
    }

    private static void accumulate(List<Candidate> hits, double weight, Map<UUID, Double> rrf, Map<UUID, Candidate> byId) {
        for (int i = 0; i < hits.size(); i++) {
            Candidate c = hits.get(i);
            rrf.merge(c.id(), weight / (K + i + 1), Double::sum);
            // keep the entry with the best similarity (vector list carries it first)
            byId.merge(c.id(), c, (a, b) -> a.similarity() >= b.similarity() ? a : b);
        }
    }

    double maxScore() {
        return (vectorWeight + keywordWeight) / (K + 1) * (1 + recencyWeight);
    }

    double finalScore(double rrf, Instant createdAt, Instant now) {
        double ageDays = Math.max(0, Duration.between(createdAt, now).toMinutes() / 1440.0);
        double recency = Math.pow(0.5, ageDays / halfLifeDays);
        return rrf * (1 + recencyWeight * recency);
    }
}
