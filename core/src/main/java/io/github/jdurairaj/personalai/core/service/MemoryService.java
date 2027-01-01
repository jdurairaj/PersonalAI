package io.github.jdurairaj.personalai.core.service;

import io.github.jdurairaj.personalai.core.model.Memory;
import io.github.jdurairaj.personalai.core.model.MemoryStatus;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.model.RecalledMemory;
import io.github.jdurairaj.personalai.core.port.ContentCipher;
import io.github.jdurairaj.personalai.core.port.Embedder;
import io.github.jdurairaj.personalai.core.port.MemoryRepository.Candidate;
import io.github.jdurairaj.personalai.core.port.MemoryRepository;

import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Remember, recall and list. Recall is hybrid: vector similarity and full-text matches are fused
 * by {@link HybridRanker}. Extraction, dedupe and contradiction handling arrive in M3.
 */
public class MemoryService {

    public static final int MAX_CONTENT_LENGTH = 8_000;
    public static final int MAX_TAGS = 20;
    public static final int MAX_RECALL = 50;
    /** Candidates fetched from each search before fusion. */
    static final int CANDIDATES_PER_SEARCH = 30;

    private final MemoryRepository repository;
    private final Embedder embedder;
    private final ContentCipher cipher;
    private final HybridRanker ranker;
    private final Clock clock;

    public MemoryService(MemoryRepository repository, Embedder embedder, ContentCipher cipher) {
        this(repository, embedder, cipher, HybridRanker.defaults(), Clock.systemUTC());
    }

    public MemoryService(MemoryRepository repository, Embedder embedder, ContentCipher cipher,
                         HybridRanker ranker, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.embedder = Objects.requireNonNull(embedder, "embedder");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.ranker = Objects.requireNonNull(ranker, "ranker");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Memory remember(UUID userId, String text, MemoryType type, List<String> tags) {
        Objects.requireNonNull(userId, "userId");
        String content = normalizeContent(text);
        MemoryType memoryType = type == null ? MemoryType.NOTE : type;
        List<String> cleanTags = normalizeTags(tags);

        // Encrypt first: a locked vault fails fast, before calling the embedding model.
        byte[] encrypted = cipher.encrypt(userId, content);
        float[] vector = embedder.embed(content);
        requireDimensions(vector);

        MemoryRepository.Stored stored = repository.insert(new MemoryRepository.NewMemoryRow(
                userId, memoryType, encrypted, cipher.version(), content, vector, cleanTags,
                1.0f, MemoryStatus.ACTIVE));

        return new Memory(stored.id(), userId, memoryType, content, cleanTags, 1.0f,
                MemoryStatus.ACTIVE, stored.createdAt());
    }

    public List<RecalledMemory> recall(UUID userId, String query, int k) {
        Objects.requireNonNull(userId, "userId");
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        cipher.checkAvailable(userId);
        int limit = Math.clamp(k, 1, MAX_RECALL);
        String q = query.strip();

        float[] vector = embedder.embed(q);
        requireDimensions(vector);

        int candidates = Math.max(limit, CANDIDATES_PER_SEARCH);
        List<Candidate> vectorHits = repository.nearest(userId, vector, candidates);
        List<Candidate> keywordHits = repository.keywordMatches(userId, q, vector, candidates);

        return ranker.rank(vectorHits, keywordHits, limit, clock.instant()).stream()
                .map(r -> new RecalledMemory(toMemory(r.candidate()), r.score(), r.candidate().similarity()))
                .toList();
    }

    /** Fails fast with a vault error when this user's memories can't be read right now. */
    public void requireUnlocked(UUID userId) {
        cipher.checkAvailable(Objects.requireNonNull(userId, "userId"));
    }

    public List<Memory> list(UUID userId, MemoryType type, String tag, int limit) {
        Objects.requireNonNull(userId, "userId");
        cipher.checkAvailable(userId);
        String cleanTag = tag == null || tag.isBlank() ? null : tag.strip().toLowerCase(Locale.ROOT);
        return repository.listRecent(userId, type, cleanTag, Math.clamp(limit, 1, MAX_RECALL)).stream()
                .map(this::toMemory)
                .toList();
    }

    public long countActive(UUID userId) {
        return repository.countActive(userId);
    }

    private Memory toMemory(Candidate c) {
        return new Memory(c.id(), c.userId(), c.type(),
                cipher.decrypt(c.userId(), c.contentEncrypted(), c.encVersion()),
                c.tags(), c.confidence(), c.status(), c.createdAt());
    }

    private static String normalizeContent(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("text must not be blank");
        }
        String content = text.strip();
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("text is longer than " + MAX_CONTENT_LENGTH + " characters");
        }
        return content;
    }

    static List<String> normalizeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> clean = new LinkedHashSet<>();
        for (String tag : tags) {
            if (tag == null) {
                continue;
            }
            String t = tag.strip().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) {
                clean.add(t);
            }
        }
        if (clean.size() > MAX_TAGS) {
            throw new IllegalArgumentException("at most " + MAX_TAGS + " tags are allowed");
        }
        return List.copyOf(clean);
    }

    private void requireDimensions(float[] vector) {
        if (vector == null || vector.length != embedder.dimensions()) {
            throw new IllegalStateException("embedding has " + (vector == null ? 0 : vector.length)
                    + " dimensions but " + embedder.dimensions() + " are configured; check"
                    + " personalai.embedding.dimensions against your embedding model");
        }
    }
}
