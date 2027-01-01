package io.github.jdurairaj.personalai.core.service;

import io.github.jdurairaj.personalai.core.model.Memory;
import io.github.jdurairaj.personalai.core.model.MemoryStatus;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.model.RecalledMemory;
import io.github.jdurairaj.personalai.core.port.Embedder;
import io.github.jdurairaj.personalai.core.port.MemoryRepository;
import io.github.jdurairaj.personalai.core.support.PassThroughCipher;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MemoryServiceTest {

    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final InMemoryRepository repository = new InMemoryRepository();
    private final MemoryService service = new MemoryService(repository, new KeywordEmbedder(3), new PassThroughCipher());

    @Test
    void remembersWithDefaultsAndNormalizedTags() {
        Memory m = service.remember(USER, "  Sam goes to Maple Grove Middle  ", null, List.of("Family", " family ", "", "School"));

        assertThat(m.content()).isEqualTo("Sam goes to Maple Grove Middle");
        assertThat(m.type()).isEqualTo(MemoryType.NOTE);
        assertThat(m.tags()).containsExactly("family", "school");
        assertThat(m.status()).isEqualTo(MemoryStatus.ACTIVE);
        assertThat(repository.rows).hasSize(1);
        assertThat(repository.rows.getFirst().searchText()).isEqualTo("Sam goes to Maple Grove Middle");
        assertThat(repository.rows.getFirst().encVersion()).isZero();
    }

    @Test
    void recallReturnsClosestFirstAndDecrypts() {
        service.remember(USER, "school school school", MemoryType.FACT, List.of());
        service.remember(USER, "trip trip trip", MemoryType.EVENT, List.of());

        List<RecalledMemory> results = service.recall(USER, "school", 5);

        assertThat(results).isNotEmpty();
        assertThat(results.getFirst().memory().content()).isEqualTo("school school school");
        assertThat(results.getFirst().score()).isGreaterThan(results.getLast().score());
        assertThat(results.getFirst().similarity()).isGreaterThan(results.getLast().similarity());
    }

    @Test
    void recallUsesKeywordHitsToo() {
        service.remember(USER, "trip trip trip", MemoryType.EVENT, List.of());
        service.remember(USER, "school school school", MemoryType.FACT, List.of());
        repository.keywordHitContains = "trip";

        List<RecalledMemory> results = service.recall(USER, "school", 5);

        // vector prefers "school"; keyword list only has "trip"; both are returned, fused
        assertThat(results).extracting(r -> r.memory().content())
                .containsExactlyInAnyOrder("school school school", "trip trip trip");
    }

    @Test
    void recallClampsK() {
        for (int i = 0; i < 3; i++) {
            service.remember(USER, "note " + i, null, null);
        }
        assertThat(service.recall(USER, "note", 0)).hasSize(1);
        assertThat(service.recall(USER, "note", 10_000)).hasSize(3);
    }

    @Test
    void listsNewestFirstWithFilters() {
        service.remember(USER, "first", MemoryType.FACT, List.of("a"));
        service.remember(USER, "second", MemoryType.NOTE, List.of("b"));

        assertThat(service.list(USER, null, null, 10)).extracting(Memory::content).containsExactly("second", "first");
        assertThat(service.list(USER, MemoryType.FACT, null, 10)).extracting(Memory::content).containsExactly("first");
        assertThat(service.list(USER, null, " B ", 10)).extracting(Memory::content).containsExactly("second");
    }

    @Test
    void rejectsBlankOrOversizedText() {
        assertThatThrownBy(() -> service.remember(USER, "   ", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.remember(USER, "x".repeat(MemoryService.MAX_CONTENT_LENGTH + 1), null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.recall(USER, " ", 3))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsTooManyTags() {
        List<String> tags = new ArrayList<>();
        for (int i = 0; i <= MemoryService.MAX_TAGS; i++) {
            tags.add("t" + i);
        }
        assertThatThrownBy(() -> service.remember(USER, "hello", null, tags))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failsClearlyOnDimensionMismatch() {
        Embedder wrong = new Embedder() {
            public float[] embed(String text) { return new float[2]; }
            public int dimensions() { return 3; }
        };
        MemoryService misconfigured = new MemoryService(repository, wrong, new PassThroughCipher());

        assertThatThrownBy(() -> misconfigured.remember(USER, "hello", null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("personalai.embedding.dimensions");
        assertThat(repository.rows).isEmpty();
    }

    /** Tiny deterministic embedder: counts of three keywords. */
    static final class KeywordEmbedder implements Embedder {
        private final int dims;
        KeywordEmbedder(int dims) { this.dims = dims; }

        @Override
        public float[] embed(String text) {
            String t = text.toLowerCase();
            float[] v = {count(t, "school"), count(t, "trip"), count(t, "note")};
            if (v[0] + v[1] + v[2] == 0) {
                v[2] = 0.1f;
            }
            return v;
        }

        private static float count(String text, String word) {
            return Arrays.stream(text.split("\\W+")).filter(word::equals).count();
        }

        @Override
        public int dimensions() { return dims; }
    }

    static final class InMemoryRepository implements MemoryRepository {
        final List<NewMemoryRow> rows = new ArrayList<>();
        final List<UUID> ids = new ArrayList<>();
        final List<Instant> created = new ArrayList<>();
        String keywordHitContains;

        @Override
        public Stored insert(NewMemoryRow row) {
            rows.add(row);
            UUID id = UUID.randomUUID();
            ids.add(id);
            Instant at = Instant.now().plusMillis(rows.size());
            created.add(at);
            return new Stored(id, at);
        }

        @Override
        public List<Candidate> nearest(UUID userId, float[] q, int limit) {
            List<Candidate> all = new ArrayList<>();
            for (int i = 0; i < rows.size(); i++) {
                all.add(candidate(i, cosine(q, rows.get(i).embedding())));
            }
            return all.stream().sorted(Comparator.comparingDouble(Candidate::similarity).reversed())
                    .limit(limit).toList();
        }

        @Override
        public List<Candidate> keywordMatches(UUID userId, String query, float[] q, int limit) {
            if (keywordHitContains == null) {
                return List.of();
            }
            List<Candidate> hits = new ArrayList<>();
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).searchText().contains(keywordHitContains)) {
                    hits.add(candidate(i, cosine(q, rows.get(i).embedding())));
                }
            }
            return hits;
        }

        @Override
        public List<Candidate> listRecent(UUID userId, MemoryType type, String tag, int limit) {
            List<Candidate> out = new ArrayList<>();
            for (int i = rows.size() - 1; i >= 0; i--) {
                NewMemoryRow r = rows.get(i);
                if ((type == null || r.type() == type) && (tag == null || r.tags().contains(tag))) {
                    out.add(candidate(i, 0));
                }
            }
            return out.stream().limit(limit).toList();
        }

        @Override
        public List<Candidate> findByEncVersion(UUID userId, int encVersion, int limit) {
            return List.of();
        }

        @Override
        public void updateContent(UUID memoryId, byte[] contentEncrypted, int encVersion) {
        }

        @Override
        public long countActive(UUID userId) {
            return rows.size();
        }

        private Candidate candidate(int i, double similarity) {
            NewMemoryRow r = rows.get(i);
            return new Candidate(ids.get(i), r.userId(), r.type(), r.contentEncrypted(), r.encVersion(), r.tags(),
                    r.confidence(), r.status(), created.get(i), similarity);
        }

        private static double cosine(float[] a, float[] b) {
            double dot = 0, na = 0, nb = 0;
            for (int i = 0; i < a.length; i++) {
                dot += a[i] * b[i];
                na += a[i] * a[i];
                nb += b[i] * b[i];
            }
            return na == 0 || nb == 0 ? 0 : dot / Math.sqrt(na * nb);
        }
    }
}
