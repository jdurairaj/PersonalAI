package io.github.jdurairaj.personalai.core.service;

import io.github.jdurairaj.personalai.core.model.MemoryStatus;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.port.MemoryRepository.Candidate;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.offset;

class HybridRankerTest {

    private static final Instant NOW = Instant.parse("2027-01-10T00:00:00Z");
    private final HybridRanker ranker = HybridRanker.defaults();

    @Test
    void memoryInBothListsBeatsMemoryInOne() {
        Candidate a = candidate("a", 0.9, NOW);
        Candidate b = candidate("b", 0.8, NOW);

        // a is first by vector only; b is second by vector and first by keyword
        List<HybridRanker.Ranked> ranked = ranker.rank(List.of(a, b), List.of(b), 10, NOW);

        assertThat(ranked).extracting(this::label).containsExactly("b", "a");
    }

    @Test
    void keywordOnlyHitsAreIncluded() {
        Candidate a = candidate("a", 0.9, NOW);
        Candidate k = candidate("k", 0.1, NOW);

        assertThat(ranker.rank(List.of(a), List.of(k), 10, NOW)).extracting(this::label).containsExactly("a", "k");
    }

    @Test
    void newerWinsATie() {
        Candidate old = candidate("old", 0.5, NOW.minus(Duration.ofDays(365)));
        Candidate fresh = candidate("fresh", 0.5, NOW);

        // same rank in each list (old first by vector, fresh first by keyword) → recency decides
        List<HybridRanker.Ranked> ranked = ranker.rank(List.of(old, fresh), List.of(fresh, old), 10, NOW);

        assertThat(ranked).extracting(this::label).containsExactly("fresh", "old");
    }

    @Test
    void recencyBoostIsSmall() {
        double rrfFirst = 1.0 / (HybridRanker.K + 1);
        double rrfSecond = 1.0 / (HybridRanker.K + 2);

        // recency only breaks near-ties: a one-year-old first-place result still beats a brand-new second place
        assertThat(ranker.finalScore(rrfFirst, NOW.minus(Duration.ofDays(365)), NOW))
                .isGreaterThan(ranker.finalScore(rrfSecond, NOW, NOW));
    }

    @Test
    void scoresAreNormalizedAndDescending() {
        Candidate top = candidate("top", 0.9, NOW);
        Candidate mid = candidate("mid", 0.8, NOW.minus(Duration.ofDays(30)));
        Candidate low = candidate("low", 0.1, NOW);

        List<HybridRanker.Ranked> ranked = ranker.rank(List.of(top, mid), List.of(top, low), 10, NOW);

        assertThat(ranked.getFirst().score()).isCloseTo(1.0, offset(1e-9));
        assertThat(ranked).extracting(HybridRanker.Ranked::score)
                .allSatisfy(score -> assertThat(score).isBetween(0.0, 1.0))
                .isSortedAccordingTo(Comparator.reverseOrder());
    }

    @Test
    void respectsLimit() {
        List<Candidate> hits = List.of(candidate("a", 0.9, NOW), candidate("b", 0.8, NOW), candidate("c", 0.7, NOW));
        assertThat(ranker.rank(hits, List.of(), 2, NOW)).hasSize(2);
    }

    @Test
    void rejectsInvalidWeights() {
        assertThatThrownBy(() -> new HybridRanker(-1, 1, 0.1, 180)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HybridRanker(1, 1, 0.1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HybridRanker(0, 0, 0.1, 180)).isInstanceOf(IllegalArgumentException.class);
    }

    private Candidate candidate(String label, double similarity, Instant created) {
        return new Candidate(UUID.nameUUIDFromBytes(label.getBytes()), UUID.randomUUID(), MemoryType.NOTE,
                label.getBytes(), 0, List.of(), 1f, MemoryStatus.ACTIVE, created, similarity);
    }

    private String label(HybridRanker.Ranked r) {
        return new String(r.candidate().contentEncrypted());
    }
}
