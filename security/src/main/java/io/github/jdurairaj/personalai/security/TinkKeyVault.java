package io.github.jdurairaj.personalai.security;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.InsecureSecretKeyAccess;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.TinkProtoKeysetFormat;
import com.google.crypto.tink.aead.AeadConfig;
import com.google.crypto.tink.aead.AesGcmKey;
import com.google.crypto.tink.aead.AesGcmParameters;
import com.google.crypto.tink.aead.PredefinedAeadParameters;
import com.google.crypto.tink.util.SecretBytes;
import io.github.jdurairaj.personalai.core.exception.InvalidPassphraseException;
import io.github.jdurairaj.personalai.core.exception.VaultAlreadyInitializedException;
import io.github.jdurairaj.personalai.core.exception.VaultLockedException;
import io.github.jdurairaj.personalai.core.exception.VaultNotInitializedException;
import io.github.jdurairaj.personalai.core.model.VaultStatus;
import io.github.jdurairaj.personalai.core.port.ContentCipher;
import io.github.jdurairaj.personalai.core.port.KeyVault;
import io.github.jdurairaj.personalai.core.port.UserKeyRepository.WrappedKey;
import io.github.jdurairaj.personalai.core.port.UserKeyRepository;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Envelope encryption per user:
 * <ul>
 *   <li><b>DEK</b>: a Tink AES-256-GCM keyset, generated once per user.</li>
 *   <li><b>KEK</b>: 32 bytes from Argon2id(passphrase, salt). Never stored.</li>
 *   <li>The DEK is stored only encrypted by the KEK ({@code users.wrapped_dek}).</li>
 * </ul>
 * After unlock, the DEK primitive stays in memory until {@link #lock} or until it has been idle
 * for {@code idleTimeout}. Every ciphertext is bound to its user through associated data.
 */
public class TinkKeyVault implements KeyVault, ContentCipher {

    private static final byte[] KEYSET_AD = "personalai:dek:v1".getBytes(StandardCharsets.UTF_8);

    static {
        try {
            AeadConfig.register();
        } catch (GeneralSecurityException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final UserKeyRepository keys;
    private final Argon2Kdf newUserKdf;
    private final Duration idleTimeout;
    private final Clock clock;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public TinkKeyVault(UserKeyRepository keys, Argon2Kdf newUserKdf, Duration idleTimeout, Clock clock) {
        this.keys = Objects.requireNonNull(keys, "keys");
        this.newUserKdf = Objects.requireNonNull(newUserKdf, "newUserKdf");
        this.idleTimeout = Objects.requireNonNull(idleTimeout, "idleTimeout");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ---- KeyVault -------------------------------------------------------------------------

    @Override
    public VaultStatus status(UUID userId) {
        if (activeSession(userId) != null) {
            return VaultStatus.UNLOCKED;
        }
        return keys.find(userId).isPresent() ? VaultStatus.LOCKED : VaultStatus.NOT_INITIALIZED;
    }

    @Override
    public void initialize(UUID userId, char[] passphrase) {
        if (keys.find(userId).isPresent()) {
            throw new VaultAlreadyInitializedException();
        }
        byte[] salt = Argon2Kdf.newSalt();
        byte[] kek = newUserKdf.derive(passphrase, salt);
        try {
            KeysetHandle dek = KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM);
            byte[] wrapped = TinkProtoKeysetFormat.serializeEncryptedKeyset(dek, kekAead(kek), KEYSET_AD);
            if (!keys.saveIfAbsent(userId, new WrappedKey(wrapped, salt, newUserKdf.toJson()))) {
                throw new VaultAlreadyInitializedException();
            }
            sessions.put(userId, new Session(dek.getPrimitive(RegistryConfiguration.get(), Aead.class), clock.instant()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("could not create encryption key", e);
        } finally {
            Arrays.fill(kek, (byte) 0);
        }
    }

    @Override
    public void unlock(UUID userId, char[] passphrase) {
        WrappedKey stored = keys.find(userId).orElseThrow(VaultNotInitializedException::new);
        byte[] kek = Argon2Kdf.fromJson(stored.kdfParams()).derive(passphrase, stored.salt());
        try {
            KeysetHandle dek = TinkProtoKeysetFormat.parseEncryptedKeyset(stored.wrappedKey(), kekAead(kek), KEYSET_AD);
            sessions.put(userId, new Session(dek.getPrimitive(RegistryConfiguration.get(), Aead.class), clock.instant()));
        } catch (GeneralSecurityException e) {
            // Tag verification failed: wrong passphrase (or tampered key). Don't say which.
            throw new InvalidPassphraseException();
        } finally {
            Arrays.fill(kek, (byte) 0);
        }
    }

    @Override
    public void lock(UUID userId) {
        sessions.remove(userId);
    }

    // ---- ContentCipher --------------------------------------------------------------------

    @Override
    public byte[] encrypt(UUID userId, String plaintext) {
        try {
            return requireSession(userId).aead().encrypt(plaintext.getBytes(StandardCharsets.UTF_8), ad(userId));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("encryption failed", e);
        }
    }

    @Override
    public String decrypt(UUID userId, byte[] ciphertext, int encVersion) {
        if (encVersion == PLAINTEXT) {
            // Rows written before encryption existed (M1). Re-encrypted on first unlock.
            return new String(ciphertext, StandardCharsets.UTF_8);
        }
        if (encVersion != TINK_AES_GCM) {
            throw new IllegalStateException("unknown enc_version " + encVersion);
        }
        try {
            return new String(requireSession(userId).aead().decrypt(ciphertext, ad(userId)), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("could not decrypt memory (wrong key or corrupted data)", e);
        }
    }

    @Override
    public int version() {
        return TINK_AES_GCM;
    }

    @Override
    public void checkAvailable(UUID userId) {
        requireSession(userId);
    }

    // ---- internals ------------------------------------------------------------------------

    private Session requireSession(UUID userId) {
        Session s = activeSession(userId);
        if (s == null) {
            throw keys.find(userId).isPresent() ? new VaultLockedException() : new VaultNotInitializedException();
        }
        sessions.put(userId, new Session(s.aead(), clock.instant()));
        return s;
    }

    private Session activeSession(UUID userId) {
        Session s = sessions.get(userId);
        if (s == null) {
            return null;
        }
        if (Duration.between(s.lastUsed(), clock.instant()).compareTo(idleTimeout) > 0) {
            sessions.remove(userId, s);
            return null;
        }
        return s;
    }

    private static Aead kekAead(byte[] kek) throws GeneralSecurityException {
        AesGcmParameters params = AesGcmParameters.builder()
                .setKeySizeBytes(32)
                .setIvSizeBytes(12)
                .setTagSizeBytes(16)
                .setVariant(AesGcmParameters.Variant.NO_PREFIX)
                .build();
        AesGcmKey key = AesGcmKey.builder()
                .setParameters(params)
                .setKeyBytes(SecretBytes.copyFrom(kek, InsecureSecretKeyAccess.get()))
                .build();
        return KeysetHandle.newBuilder()
                .addEntry(KeysetHandle.importKey(key).withRandomId().makePrimary())
                .build()
                .getPrimitive(RegistryConfiguration.get(), Aead.class);
    }

    private static byte[] ad(UUID userId) {
        return ByteBuffer.allocate(16)
                .putLong(userId.getMostSignificantBits())
                .putLong(userId.getLeastSignificantBits())
                .array();
    }

    private record Session(Aead aead, Instant lastUsed) {
    }
}
