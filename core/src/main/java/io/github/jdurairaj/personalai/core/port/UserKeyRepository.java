package io.github.jdurairaj.personalai.core.port;

import java.util.Optional;
import java.util.UUID;

/** Stores each user's wrapped (encrypted) data key and key-derivation parameters. */
public interface UserKeyRepository {

    Optional<WrappedKey> find(UUID userId);

    /** Saves the key only if none exists yet. @return false when a key was already present */
    boolean saveIfAbsent(UUID userId, WrappedKey key);

    /**
     * @param wrappedKey Tink keyset encrypted with the passphrase-derived key
     * @param salt       Argon2id salt
     * @param kdfParams  Argon2id parameters as JSON, e.g. {"alg":"argon2id","m":65536,"t":3,"p":1}
     */
    record WrappedKey(byte[] wrappedKey, byte[] salt, String kdfParams) {
    }
}
