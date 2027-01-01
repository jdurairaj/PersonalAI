package io.github.jdurairaj.personalai.security;

import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Derives a 256-bit key-encryption key from a passphrase with Argon2id. Parameters are stored next
 * to the wrapped key so they can be raised later without breaking existing users.
 *
 * @param memoryKb    memory cost in KiB (default 64 MiB)
 * @param iterations  time cost
 * @param parallelism lanes
 */
public record Argon2Kdf(int memoryKb, int iterations, int parallelism) {

    public static final int KEY_BYTES = 32;
    public static final int SALT_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern ALG = Pattern.compile("\"alg\"\\s*:\\s*\"argon2id\"");

    public Argon2Kdf {
        if (memoryKb < 8 * parallelism || iterations < 1 || parallelism < 1) {
            throw new IllegalArgumentException("invalid Argon2id parameters");
        }
    }

    public static Argon2Kdf recommended() {
        return new Argon2Kdf(65_536, 3, 1);
    }

    public byte[] derive(char[] passphrase, byte[] salt) {
        Argon2Parameters params = new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withSalt(salt)
                .withMemoryAsKB(memoryKb)
                .withIterations(iterations)
                .withParallelism(parallelism)
                .build();
        Argon2BytesGenerator generator = new Argon2BytesGenerator();
        generator.init(params);
        byte[] key = new byte[KEY_BYTES];
        generator.generateBytes(passphrase, key);
        return key;
    }

    public static byte[] newSalt() {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        return salt;
    }

    public String toJson() {
        return String.format(Locale.ROOT, "{\"alg\":\"argon2id\",\"m\":%d,\"t\":%d,\"p\":%d}",
                memoryKb, iterations, parallelism);
    }

    /**
     * Parses the stored parameters. Key order is not significant: Postgres {@code jsonb} reorders keys,
     * so each field is read by name.
     */
    public static Argon2Kdf fromJson(String json) {
        String text = json == null ? "" : json;
        if (!ALG.matcher(text).find()) {
            throw new IllegalStateException("unsupported key-derivation parameters: " + json);
        }
        return new Argon2Kdf(intField(text, "m"), intField(text, "t"), intField(text, "p"));
    }

    private static int intField(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*(\\d+)").matcher(json);
        if (!m.find()) {
            throw new IllegalStateException("key-derivation parameters missing '" + name + "': " + json);
        }
        return Integer.parseInt(m.group(1));
    }
}
