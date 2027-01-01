package io.github.jdurairaj.personalai.core.port;

import io.github.jdurairaj.personalai.core.model.VaultStatus;

import java.util.UUID;

/**
 * Holds each user's data-encryption key. The key is stored wrapped by a key derived from the user's
 * passphrase and only lives in memory between {@link #unlock} and {@link #lock} (or idle timeout).
 * See docs/DESIGN.md §9.
 */
public interface KeyVault {

    VaultStatus status(UUID userId);

    /** First-time setup: generate the user's key and protect it with {@code passphrase}. Leaves the vault unlocked. */
    void initialize(UUID userId, char[] passphrase);

    /** @throws io.github.jdurairaj.personalai.core.exception.InvalidPassphraseException when the passphrase is wrong */
    void unlock(UUID userId, char[] passphrase);

    void lock(UUID userId);
}
