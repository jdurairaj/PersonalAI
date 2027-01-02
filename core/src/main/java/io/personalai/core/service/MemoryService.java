package io.personalai.core.service;

import io.personalai.core.exception.MemoryNotFoundException;
import io.personalai.core.model.Memory;
import io.personalai.core.model.MemoryStatus;
import io.personalai.core.model.MemoryType;
import io.personalai.core.model.MemoryVersion;
import io.personalai.core.model.RecalledMemory;
import io.personalai.core.port.ContentCipher;
import io.personalai.core.port.Embedder;
import io.personalai.core.port.MemoryRepository.Candidate;
import io.personalai.core.port.MemoryRepository;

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

    /**
     * Replaces a current memory with a new version. The old one stays in the history but no longer
     * appears in recall, list or answers.
     *
     * @param type       {@code null} keeps the old memory's type
     * @param tags       {@code null} keeps the old memory's tags
     * @param confidence 0 to 1
     * @throws MemoryNotFoundException if {@code oldId} is not a current memory of this user
     */
    public Memory supersede(UUID userId, UUID oldId, String text, MemoryType type, List<String> tags,
                            float confidence) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(oldId, "oldId");
        String content = normalizeContent(text);
        List<String> cleanTags = tags == null ? null : normalizeTags(tags);
        if (Float.isNaN(confidence) || confidence < 0 || confidence > 1) {
            throw new IllegalArgumentException("confidence must be between 0 and 1");
        }
        byte[] encrypted = cipher.encrypt(userId, content);
        float[] vector = embedder.embed(content);
        requireDimensions(vector);

        MemoryRepository.Replacement r = repository.insertSuperseding(new MemoryRepository.NewMemoryRow(
                        userId, type, encrypted, cipher.version(), content, vector, cleanTags, confidence,
                        MemoryStatus.ACTIVE), oldId)
                .orElseThrow(() -> new MemoryNotFoundException(oldId, "current"));
        return new Memory(r.id(), userId, r.type(), content, r.tags(), confidence, MemoryStatus.ACTIVE,
                r.createdAt());
    }

    /**
     * All versions of the memory {@code id} belongs to, oldest first.
     *
     * @throws MemoryNotFoundException if this user has no memory with that id
     */
    public List<MemoryVersion> history(UUID userId, UUID id) {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(id, "id");
        cipher.checkAvailable(userId);
        List<MemoryRepository.Version> versions = repository.history(userId, id);
        if (versions.isEmpty()) {
            throw new MemoryNotFoundException(id, "such");
        }
        return versions.stream()
                .map(v -> new MemoryVersion(toMemory(v.candidate()), v.validTo(), v.supersededBy()))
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
