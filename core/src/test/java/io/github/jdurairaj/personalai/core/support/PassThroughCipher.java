package io.github.jdurairaj.personalai.core.support;

import io.github.jdurairaj.personalai.core.port.ContentCipher;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Test double: stores content as UTF-8 bytes without encryption. The application always encrypts
 * (see the {@code security} module).
 */
public final class PassThroughCipher implements ContentCipher {

    @Override
    public byte[] encrypt(UUID userId, String plaintext) {
        return plaintext.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public String decrypt(UUID userId, byte[] ciphertext, int encVersion) {
        return new String(ciphertext, StandardCharsets.UTF_8);
    }

    @Override
    public int version() {
        return PLAINTEXT;
    }
}
