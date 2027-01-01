package io.github.jdurairaj.personalai.security;

import io.github.jdurairaj.personalai.core.exception.InvalidPassphraseException;
import io.github.jdurairaj.personalai.core.exception.VaultAlreadyInitializedException;
import io.github.jdurairaj.personalai.core.exception.VaultLockedException;
import io.github.jdurairaj.personalai.core.exception.VaultNotInitializedException;
import io.github.jdurairaj.personalai.core.model.VaultStatus;
import io.github.jdurairaj.personalai.core.port.ContentCipher;
import io.github.jdurairaj.personalai.core.port.UserKeyRepository;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TinkKeyVaultTest {

    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();
    /** Cheap parameters so tests stay fast; production uses Argon2Kdf.recommended(). */
    private static final Argon2Kdf FAST = new Argon2Kdf(1024, 1, 1);

    private final InMemoryKeys keys = new InMemoryKeys();
    private final MutableClock clock = new MutableClock();
    private final TinkKeyVault vault = new TinkKeyVault(keys, FAST, Duration.ofMinutes(30), clock);

    @Test
    void lifecycle() {
        assertThat(vault.status(ALICE)).isEqualTo(VaultStatus.NOT_INITIALIZED);

        vault.initialize(ALICE, "correct horse battery".toCharArray());
        assertThat(vault.status(ALICE)).isEqualTo(VaultStatus.UNLOCKED);
        byte[] ct = vault.encrypt(ALICE, "hello");

        vault.lock(ALICE);
        assertThat(vault.status(ALICE)).isEqualTo(VaultStatus.LOCKED);
        assertThatThrownBy(() -> vault.decrypt(ALICE, ct, ContentCipher.TINK_AES_GCM))
                .isInstanceOf(VaultLockedException.class);

        vault.unlock(ALICE, "correct horse battery".toCharArray());
        assertThat(vault.decrypt(ALICE, ct, ContentCipher.TINK_AES_GCM)).isEqualTo("hello");
    }

    @Test
    void ciphertextIsNotPlaintextAndIsRandomized() {
        vault.initialize(ALICE, "correct horse battery".toCharArray());
        byte[] a = vault.encrypt(ALICE, "my secret");
        byte[] b = vault.encrypt(ALICE, "my secret");

        assertThat(new String(a, StandardCharsets.ISO_8859_1)).doesNotContain("my secret");
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void wrongPassphraseIsRejected() {
        vault.initialize(ALICE, "correct horse battery".toCharArray());
        vault.lock(ALICE);

        assertThatThrownBy(() -> vault.unlock(ALICE, "wrong horse battery".toCharArray()))
                .isInstanceOf(InvalidPassphraseException.class);
        assertThat(vault.status(ALICE)).isEqualTo(VaultStatus.LOCKED);
    }

    @Test
    void cannotInitializeTwice() {
        vault.initialize(ALICE, "correct horse battery".toCharArray());
        assertThatThrownBy(() -> vault.initialize(ALICE, "another passphrase".toCharArray()))
                .isInstanceOf(VaultAlreadyInitializedException.class);
    }

    @Test
    void usingVaultBeforeSetupFails() {
        assertThatThrownBy(() -> vault.encrypt(ALICE, "x")).isInstanceOf(VaultNotInitializedException.class);
        assertThatThrownBy(() -> vault.unlock(ALICE, "anything at all".toCharArray()))
                .isInstanceOf(VaultNotInitializedException.class);
    }

    @Test
    void locksAfterIdleTimeoutAndUseExtendsIt() {
        vault.initialize(ALICE, "correct horse battery".toCharArray());

        clock.advance(Duration.ofMinutes(20));
        vault.encrypt(ALICE, "still unlocked");           // use resets the idle timer
        clock.advance(Duration.ofMinutes(20));
        assertThat(vault.status(ALICE)).isEqualTo(VaultStatus.UNLOCKED);

        clock.advance(Duration.ofMinutes(11));
        assertThat(vault.status(ALICE)).isEqualTo(VaultStatus.LOCKED);
        assertThatThrownBy(() -> vault.encrypt(ALICE, "x")).isInstanceOf(VaultLockedException.class);
    }

    @Test
    void ciphertextIsBoundToItsUser() {
        vault.initialize(ALICE, "correct horse battery".toCharArray());
        vault.initialize(BOB, "bob's own passphrase".toCharArray());
        byte[] alices = vault.encrypt(ALICE, "alice only");

        assertThatThrownBy(() -> vault.decrypt(BOB, alices, ContentCipher.TINK_AES_GCM))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void readsLegacyPlaintextRows() {
        assertThat(vault.decrypt(ALICE, "from M1".getBytes(StandardCharsets.UTF_8), ContentCipher.PLAINTEXT))
                .isEqualTo("from M1");
    }

    @Test
    void storesKdfParametersWithTheKey() {
        vault.initialize(ALICE, "correct horse battery".toCharArray());
        UserKeyRepository.WrappedKey stored = keys.find(ALICE).orElseThrow();

        assertThat(Argon2Kdf.fromJson(stored.kdfParams())).isEqualTo(FAST);
        assertThat(stored.salt()).hasSize(Argon2Kdf.SALT_BYTES);
    }

    /** Regression: Postgres jsonb returns {"m": 1024, "p": 1, "t": 1, "alg": "argon2id"} — reordered, with spaces. */
    @Test
    void parsesKdfParametersInAnyKeyOrder() {
        assertThat(Argon2Kdf.fromJson("{\"m\": 1024, \"p\": 1, \"t\": 1, \"alg\": \"argon2id\"}")).isEqualTo(FAST);
        assertThat(Argon2Kdf.fromJson(FAST.toJson())).isEqualTo(FAST);
        assertThatThrownBy(() -> Argon2Kdf.fromJson("{\"alg\": \"scrypt\", \"m\": 1, \"t\": 1, \"p\": 1}"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void kdfIsDeterministicPerSaltAndDiffersAcrossSalts() {
        byte[] salt1 = Argon2Kdf.newSalt();
        byte[] salt2 = Argon2Kdf.newSalt();
        char[] pass = "correct horse battery".toCharArray();

        assertThat(FAST.derive(pass, salt1)).isEqualTo(FAST.derive(pass, salt1)).hasSize(32);
        assertThat(FAST.derive(pass, salt1)).isNotEqualTo(FAST.derive(pass, salt2));
    }

    static final class InMemoryKeys implements UserKeyRepository {
        private final Map<UUID, WrappedKey> store = new HashMap<>();

        @Override
        public Optional<WrappedKey> find(UUID userId) {
            return Optional.ofNullable(store.get(userId));
        }

        @Override
        public boolean saveIfAbsent(UUID userId, WrappedKey key) {
            return store.putIfAbsent(userId, key) == null;
        }
    }

    static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2027-01-01T00:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
