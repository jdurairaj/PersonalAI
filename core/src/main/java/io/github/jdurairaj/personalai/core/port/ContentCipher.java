package io.github.jdurairaj.personalai.core.port;

import java.util.UUID;

/**
 * Encrypts memory content before it is stored and decrypts it after it is read.
 * Each stored row records the {@code enc_version} that wrote it, so older rows stay readable
 * after the scheme changes.
 */
public interface ContentCipher {

    /** No encryption: UTF-8 bytes (M1 rows). */
    int PLAINTEXT = 0;
    /** Tink AEAD AES-256-GCM with the user's data key (M2+). */
    int TINK_AES_GCM = 1;

    byte[] encrypt(UUID userId, String plaintext);

    String decrypt(UUID userId, byte[] ciphertext, int encVersion);

    /** The {@code enc_version} that {@link #encrypt} produces. */
    int version();

    /**
     * Fails if content for this user cannot be read or written right now (for example, a locked vault).
     * Called before searches so a locked store never returns results, even empty ones.
     */
    default void checkAvailable(UUID userId) {
    }
}
