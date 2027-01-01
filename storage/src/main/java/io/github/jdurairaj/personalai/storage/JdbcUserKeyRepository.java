package io.github.jdurairaj.personalai.storage;

import io.github.jdurairaj.personalai.core.port.UserKeyRepository;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Reads and writes the wrapped data key columns on {@code users}. */
public class JdbcUserKeyRepository implements UserKeyRepository {

    private final JdbcClient jdbc;

    public JdbcUserKeyRepository(JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    @Override
    public Optional<WrappedKey> find(UUID userId) {
        return jdbc.sql("""
                        SELECT wrapped_dek, kdf_salt, kdf_params::text AS kdf_params
                        FROM users WHERE id = :id AND wrapped_dek IS NOT NULL
                        """)
                .param("id", userId)
                .query((rs, n) -> new WrappedKey(rs.getBytes("wrapped_dek"), rs.getBytes("kdf_salt"),
                        rs.getString("kdf_params")))
                .optional();
    }

    @Override
    public boolean saveIfAbsent(UUID userId, WrappedKey key) {
        int updated = jdbc.sql("""
                        UPDATE users
                        SET wrapped_dek = :wrapped, kdf_salt = :salt, kdf_params = CAST(:params AS jsonb)
                        WHERE id = :id AND wrapped_dek IS NULL
                        """)
                .param("id", userId)
                .param("wrapped", key.wrappedKey())
                .param("salt", key.salt())
                .param("params", key.kdfParams())
                .update();
        return updated == 1;
    }
}
