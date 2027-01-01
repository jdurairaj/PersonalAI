package io.github.jdurairaj.personalai.core.service;

import io.github.jdurairaj.personalai.core.model.VaultStatus;
import io.github.jdurairaj.personalai.core.port.ContentCipher;
import io.github.jdurairaj.personalai.core.port.KeyVault;
import io.github.jdurairaj.personalai.core.port.MemoryRepository.Candidate;
import io.github.jdurairaj.personalai.core.port.MemoryRepository;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Passphrase lifecycle: set up, unlock, lock. On first setup, memories stored before encryption
 * existed (M1, {@code enc_version = 0}) are re-encrypted with the new key.
 */
public class VaultService {

    public static final int MIN_PASSPHRASE_LENGTH = 12;
    private static final int MIGRATION_BATCH = 200;

    private final KeyVault vault;
    private final ContentCipher cipher;
    private final MemoryRepository memories;

    public VaultService(KeyVault vault, ContentCipher cipher, MemoryRepository memories) {
        this.vault = Objects.requireNonNull(vault, "vault");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.memories = Objects.requireNonNull(memories, "memories");
    }

    public VaultStatus status(UUID userId) {
        return vault.status(userId);
    }

    /** @return number of older plaintext memories that were encrypted */
    public int initialize(UUID userId, char[] passphrase) {
        try {
            requireStrong(passphrase);
            vault.initialize(userId, passphrase);
            return encryptLegacyRows(userId);
        } finally {
            wipe(passphrase);
        }
    }

    /** @return number of older plaintext memories that were encrypted (normally 0) */
    public int unlock(UUID userId, char[] passphrase) {
        try {
            vault.unlock(userId, passphrase);
            return encryptLegacyRows(userId);
        } finally {
            wipe(passphrase);
        }
    }

    public void lock(UUID userId) {
        vault.lock(userId);
    }

    private int encryptLegacyRows(UUID userId) {
        if (cipher.version() == ContentCipher.PLAINTEXT) {
            return 0;
        }
        int total = 0;
        List<Candidate> batch;
        do {
            batch = memories.findByEncVersion(userId, ContentCipher.PLAINTEXT, MIGRATION_BATCH);
            for (Candidate c : batch) {
                String plaintext = cipher.decrypt(userId, c.contentEncrypted(), ContentCipher.PLAINTEXT);
                memories.updateContent(c.id(), cipher.encrypt(userId, plaintext), cipher.version());
                total++;
            }
        } while (batch.size() == MIGRATION_BATCH);
        return total;
    }

    static void requireStrong(char[] passphrase) {
        if (passphrase == null || passphrase.length < MIN_PASSPHRASE_LENGTH) {
            throw new IllegalArgumentException(
                    "passphrase must be at least " + MIN_PASSPHRASE_LENGTH + " characters");
        }
    }

    private static void wipe(char[] passphrase) {
        if (passphrase != null) {
            Arrays.fill(passphrase, '\0');
        }
    }
}
