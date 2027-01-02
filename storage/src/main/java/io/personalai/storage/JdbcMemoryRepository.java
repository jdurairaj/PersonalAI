package io.personalai.storage;

import io.personalai.core.model.MemoryStatus;
import io.personalai.core.model.MemoryType;
import io.personalai.core.port.MemoryRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Postgres + pgvector implementation. Vectors are sent as pgvector text literals
 * ({@code [0.1,0.2,...]}) and cast in SQL, so no driver extension is needed.
 */
public class JdbcMemoryRepository implements MemoryRepository {

    private static final String INSERT = """
            INSERT INTO memories (user_id, type, content_enc, enc_version, embedding, search_tsv, tags,
                                  confidence, status)
            VALUES (:userId, :type, :content, :encVersion, CAST(:embedding AS vector),
                    to_tsvector('english', CAST(:searchText AS text)),
                    :tags, :confidence, :status)
            RETURNING id, created_at
            """;

    /**
     * One statement, so it is atomic: lock the old row only if it is still current, insert the new row
     * (type and tags default to the old row's), then close the old row. If the old row isn't current,
     * {@code old} is empty and nothing is inserted or updated.
     */
    private static final String INSERT_SUPERSEDING = """
            WITH old AS (
                SELECT id, type, tags FROM memories
                WHERE id = :oldId AND user_id = :userId AND status = 'active' AND valid_to IS NULL
                FOR UPDATE
            ), inserted AS (
                INSERT INTO memories (user_id, type, content_enc, enc_version, embedding, search_tsv, tags,
                                      confidence, status)
                SELECT :userId, COALESCE(CAST(:type AS text), old.type), :content, :encVersion,
                       CAST(:embedding AS vector), to_tsvector('english', CAST(:searchText AS text)),
                       COALESCE(CAST(:tags AS text[]), old.tags), :confidence, 'active'
                FROM old
                RETURNING id, created_at, type, tags
            ), closed AS (
                UPDATE memories m
                SET status = 'superseded', valid_to = now(), superseded_by = inserted.id, updated_at = now()
                FROM inserted
                WHERE m.id = :oldId
                RETURNING m.id
            )
            SELECT id, created_at, type, tags FROM inserted
            """;

    /** Like INSERT_SUPERSEDING, but the new row waits for review and the old row is left as it is. */
    private static final String INSERT_PENDING_REPLACEMENT = """
            WITH old AS (
                SELECT id, type, tags FROM memories
                WHERE id = :oldId AND user_id = :userId AND status = 'active' AND valid_to IS NULL
            )
            INSERT INTO memories (user_id, type, content_enc, enc_version, embedding, search_tsv, tags,
                                  confidence, status, supersedes)
            SELECT :userId, COALESCE(CAST(:type AS text), old.type), :content, :encVersion,
                   CAST(:embedding AS vector), to_tsvector('english', CAST(:searchText AS text)),
                   COALESCE(CAST(:tags AS text[]), old.tags), :confidence, 'pending_review', old.id
            FROM old
            RETURNING id, created_at, type, tags
            """;

    /** Pending memories with the memory each would replace (if any), oldest first. */
    private static final String LIST_PENDING = """
            SELECT p.id, p.user_id, p.type, p.content_enc, p.enc_version, p.tags, p.confidence, p.status,
                   p.created_at, 0.0 AS similarity,
                   o.id AS o_id, o.user_id AS o_user_id, o.type AS o_type, o.content_enc AS o_content_enc,
                   o.enc_version AS o_enc_version, o.tags AS o_tags, o.confidence AS o_confidence,
                   o.status AS o_status, o.created_at AS o_created_at
            FROM memories p
            LEFT JOIN memories o ON o.id = p.supersedes AND o.user_id = p.user_id
            WHERE p.user_id = :userId AND p.status = 'pending_review'
            ORDER BY p.created_at, p.id
            LIMIT :limit
            """;

    /**
     * One statement, so it is atomic. {@code ok} holds the pending row when it may be approved: it
     * replaces nothing, or the memory it replaces is still current (locked so it can't change meanwhile).
     * Then the pending row becomes active and the replaced one is closed, as a supersede would.
     */
    private static final String APPROVE = """
            WITH p AS (
                SELECT id, supersedes FROM memories
                WHERE id = :id AND user_id = :userId AND status = 'pending_review'
                FOR UPDATE
            ), old AS (
                SELECT o.id FROM memories o JOIN p ON o.id = p.supersedes
                WHERE o.user_id = :userId AND o.status = 'active' AND o.valid_to IS NULL
                FOR UPDATE OF o
            ), ok AS (
                SELECT p.id FROM p WHERE p.supersedes IS NULL OR EXISTS (SELECT 1 FROM old)
            ), activated AS (
                UPDATE memories m SET status = 'active', valid_from = now(), updated_at = now()
                FROM ok WHERE m.id = ok.id
                RETURNING m.id
            ), closed AS (
                UPDATE memories m
                SET status = 'superseded', valid_to = now(), superseded_by = ok.id, updated_at = now()
                FROM old, ok WHERE m.id = old.id
                RETURNING m.id
            )
            SELECT (SELECT count(*) FROM p) AS pending, (SELECT count(*) FROM activated) AS activated
            """;

    private static final String REJECT = """
            UPDATE memories SET status = 'rejected', updated_at = now()
            WHERE id = :id AND user_id = :userId AND status = 'pending_review'
            """;

    /** Walks superseded_by backwards (older versions) and forwards (newer ones) from :id. */
    private static final String HISTORY = """
            WITH RECURSIVE older(id) AS (
                SELECT id FROM memories WHERE id = :id AND user_id = :userId
                UNION
                SELECT m.id FROM memories m JOIN older o ON m.superseded_by = o.id WHERE m.user_id = :userId
            ), newer(id) AS (
                SELECT id FROM memories WHERE id = :id AND user_id = :userId
                UNION
                SELECT m.superseded_by FROM memories m JOIN newer n ON m.id = n.id
                WHERE m.superseded_by IS NOT NULL
            )
            SELECT id, user_id, type, content_enc, enc_version, tags, confidence, status, created_at,
                   0.0 AS similarity, valid_from, valid_to, superseded_by
            FROM memories
            WHERE user_id = :userId AND id IN (SELECT id FROM older UNION SELECT id FROM newer)
            ORDER BY created_at, id
            """;

    private static final String NEAREST = """
            SELECT id, user_id, type, content_enc, enc_version, tags, confidence, status, created_at,
                   1 - (embedding <=> CAST(:query AS vector)) AS similarity
            FROM memories
            WHERE user_id = :userId AND status = 'active' AND valid_to IS NULL
            ORDER BY embedding <=> CAST(:query AS vector)
            LIMIT :limit
            """;

    /** Any-word match: the query's stemmed terms are OR-ed and ranked by cover density. */
    private static final String KEYWORD = """
            WITH q AS (
                SELECT NULLIF(replace(plainto_tsquery('english', CAST(:text AS text))::text, ' & ', ' | '), '')
                       AS expr
            )
            SELECT id, user_id, type, content_enc, enc_version, tags, confidence, status, created_at,
                   1 - (embedding <=> CAST(:query AS vector)) AS similarity
            FROM memories, q
            WHERE user_id = :userId AND status = 'active' AND valid_to IS NULL
              AND q.expr IS NOT NULL
              AND search_tsv @@ to_tsquery('english', q.expr)
            ORDER BY ts_rank_cd(search_tsv, to_tsquery('english', q.expr)) DESC, created_at DESC
            LIMIT :limit
            """;

    private static final String LIST_RECENT = """
            SELECT id, user_id, type, content_enc, enc_version, tags, confidence, status, created_at,
                   0.0 AS similarity
            FROM memories
            WHERE user_id = :userId AND status = 'active' AND valid_to IS NULL
              AND (CAST(:type AS text) IS NULL OR type = CAST(:type AS text))
              AND (CAST(:tag AS text) IS NULL OR tags @> ARRAY[CAST(:tag AS text)])
            ORDER BY created_at DESC
            LIMIT :limit
            """;

    private static final String BY_ENC_VERSION = """
            SELECT id, user_id, type, content_enc, enc_version, tags, confidence, status, created_at,
                   0.0 AS similarity
            FROM memories
            WHERE user_id = :userId AND enc_version = :encVersion
            ORDER BY created_at
            LIMIT :limit
            """;

    private static final String UPDATE_CONTENT = """
            UPDATE memories SET content_enc = :content, enc_version = :encVersion, updated_at = now()
            WHERE id = :id
            """;

    private static final String COUNT_ACTIVE = """
            SELECT count(*) FROM memories
            WHERE user_id = :userId AND status = 'active' AND valid_to IS NULL
            """;

    private final JdbcClient jdbc;
    private final boolean indexPlaintext;

    /**
     * @param indexPlaintext when false (strict security mode) no full-text index is written or searched.
     */
    public JdbcMemoryRepository(JdbcClient jdbc, boolean indexPlaintext) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.indexPlaintext = indexPlaintext;
    }

    @Override
    public Stored insert(NewMemoryRow row) {
        return jdbc.sql(INSERT)
                .param("userId", row.userId())
                .param("type", row.type().code())
                .param("content", row.contentEncrypted())
                .param("encVersion", row.encVersion())
                .param("embedding", toVectorLiteral(row.embedding()))
                .param("searchText", indexPlaintext ? row.searchText() : null)
                .param("tags", row.tags().toArray(String[]::new))
                .param("confidence", row.confidence())
                .param("status", row.status().code())
                .query((rs, n) -> new Stored(rs.getObject("id", UUID.class),
                        rs.getTimestamp("created_at").toInstant()))
                .single();
    }

    @Override
    public List<Candidate> nearest(UUID userId, float[] queryVector, int limit) {
        return jdbc.sql(NEAREST)
                .param("userId", userId)
                .param("query", toVectorLiteral(queryVector))
                .param("limit", limit)
                .query(CANDIDATE_MAPPER)
                .list();
    }

    @Override
    public List<Candidate> keywordMatches(UUID userId, String query, float[] queryVector, int limit) {
        if (!indexPlaintext) {
            return List.of();
        }
        return jdbc.sql(KEYWORD)
                .param("userId", userId)
                .param("text", query)
                .param("query", toVectorLiteral(queryVector))
                .param("limit", limit)
                .query(CANDIDATE_MAPPER)
                .list();
    }

    @Override
    public List<Candidate> listRecent(UUID userId, MemoryType type, String tag, int limit) {
        return jdbc.sql(LIST_RECENT)
                .param("userId", userId)
                .param("type", type == null ? null : type.code())
                .param("tag", tag)
                .param("limit", limit)
                .query(CANDIDATE_MAPPER)
                .list();
    }

    @Override
    public List<Candidate> findByEncVersion(UUID userId, int encVersion, int limit) {
        return jdbc.sql(BY_ENC_VERSION)
                .param("userId", userId)
                .param("encVersion", encVersion)
                .param("limit", limit)
                .query(CANDIDATE_MAPPER)
                .list();
    }

    @Override
    public void updateContent(UUID memoryId, byte[] contentEncrypted, int encVersion) {
        jdbc.sql(UPDATE_CONTENT)
                .param("id", memoryId)
                .param("content", contentEncrypted)
                .param("encVersion", encVersion)
                .update();
    }

    @Override
    public Optional<Replacement> insertSuperseding(NewMemoryRow row, UUID supersedesId) {
        return jdbc.sql(INSERT_SUPERSEDING)
                .param("oldId", supersedesId)
                .param("userId", row.userId())
                .param("type", row.type() == null ? null : row.type().code())
                .param("content", row.contentEncrypted())
                .param("encVersion", row.encVersion())
                .param("embedding", toVectorLiteral(row.embedding()))
                .param("searchText", indexPlaintext ? row.searchText() : null)
                .param("tags", row.tags() == null ? null : row.tags().toArray(String[]::new))
                .param("confidence", row.confidence())
                .query((rs, n) -> new Replacement(rs.getObject("id", UUID.class),
                        rs.getTimestamp("created_at").toInstant(),
                        MemoryType.fromCode(rs.getString("type")),
                        readTags(rs, "tags")))
                .optional();
    }

    @Override
    public Optional<Replacement> insertPendingReplacement(NewMemoryRow row, UUID supersedesId) {
        return jdbc.sql(INSERT_PENDING_REPLACEMENT)
                .param("oldId", supersedesId)
                .param("userId", row.userId())
                .param("type", row.type() == null ? null : row.type().code())
                .param("content", row.contentEncrypted())
                .param("encVersion", row.encVersion())
                .param("embedding", toVectorLiteral(row.embedding()))
                .param("searchText", indexPlaintext ? row.searchText() : null)
                .param("tags", row.tags() == null ? null : row.tags().toArray(String[]::new))
                .param("confidence", row.confidence())
                .query((rs, n) -> new Replacement(rs.getObject("id", UUID.class),
                        rs.getTimestamp("created_at").toInstant(),
                        MemoryType.fromCode(rs.getString("type")),
                        readTags(rs, "tags")))
                .optional();
    }

    @Override
    public List<Pending> listPending(UUID userId, int limit) {
        return jdbc.sql(LIST_PENDING)
                .param("userId", userId)
                .param("limit", limit)
                .query((rs, n) -> new Pending(CANDIDATE_MAPPER.mapRow(rs, n),
                        rs.getObject("o_id", UUID.class) == null ? null : new Candidate(
                                rs.getObject("o_id", UUID.class),
                                rs.getObject("o_user_id", UUID.class),
                                MemoryType.fromCode(rs.getString("o_type")),
                                rs.getBytes("o_content_enc"),
                                rs.getInt("o_enc_version"),
                                readTags(rs, "o_tags"),
                                rs.getFloat("o_confidence"),
                                MemoryStatus.fromCode(rs.getString("o_status")),
                                toInstant(rs.getTimestamp("o_created_at")),
                                0.0)))
                .list();
    }

    @Override
    public ApprovalResult approve(UUID userId, UUID memoryId) {
        return jdbc.sql(APPROVE)
                .param("userId", userId)
                .param("id", memoryId)
                .query((rs, n) -> rs.getLong("pending") == 0 ? ApprovalResult.NOT_PENDING
                        : rs.getLong("activated") == 1 ? ApprovalResult.APPROVED
                        : ApprovalResult.TARGET_NOT_CURRENT)
                .single();
    }

    @Override
    public boolean reject(UUID userId, UUID memoryId) {
        return jdbc.sql(REJECT).param("userId", userId).param("id", memoryId).update() == 1;
    }

    @Override
    public List<Version> history(UUID userId, UUID memoryId) {
        return jdbc.sql(HISTORY)
                .param("userId", userId)
                .param("id", memoryId)
                .query((rs, n) -> new Version(CANDIDATE_MAPPER.mapRow(rs, n),
                        toInstant(rs.getTimestamp("valid_from")),
                        toInstant(rs.getTimestamp("valid_to")),
                        rs.getObject("superseded_by", UUID.class)))
                .list();
    }

    @Override
    public long countActive(UUID userId) {
        return jdbc.sql(COUNT_ACTIVE).param("userId", userId).query(Long.class).single();
    }

    static String toVectorLiteral(float[] vector) {
        Objects.requireNonNull(vector, "vector");
        StringBuilder sb = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            float v = vector[i];
            if (!Float.isFinite(v)) {
                throw new IllegalArgumentException("embedding contains a non-finite value at index " + i);
            }
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v);
        }
        return sb.append(']').toString();
    }

    private static final RowMapper<Candidate> CANDIDATE_MAPPER = (rs, n) -> new Candidate(
            rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class),
            MemoryType.fromCode(rs.getString("type")),
            rs.getBytes("content_enc"),
            rs.getInt("enc_version"),
            readTags(rs, "tags"),
            rs.getFloat("confidence"),
            MemoryStatus.fromCode(rs.getString("status")),
            toInstant(rs.getTimestamp("created_at")),
            rs.getDouble("similarity"));

    private static List<String> readTags(ResultSet rs, String column) throws SQLException {
        Array array = rs.getArray(column);
        if (array == null) {
            return List.of();
        }
        try {
            return Arrays.asList((String[]) array.getArray());
        } finally {
            array.free();
        }
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
