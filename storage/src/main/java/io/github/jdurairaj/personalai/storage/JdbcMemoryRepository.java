package io.github.jdurairaj.personalai.storage;

import io.github.jdurairaj.personalai.core.model.MemoryStatus;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.port.MemoryRepository;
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
            readTags(rs),
            rs.getFloat("confidence"),
            MemoryStatus.fromCode(rs.getString("status")),
            toInstant(rs.getTimestamp("created_at")),
            rs.getDouble("similarity"));

    private static List<String> readTags(ResultSet rs) throws SQLException {
        Array array = rs.getArray("tags");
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
