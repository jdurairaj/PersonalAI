package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.support.HashingEmbeddingModel;
import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class VaultApiTest extends IntegrationTestBase {

    @Test
    void fullLifecycle() throws Exception {
        resetVault();
        mvc.perform(get("/api/vault"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_INITIALIZED"))
                .andExpect(jsonPath("$.idleTimeoutMinutes").value(30));

        // before setup nothing can be stored
        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON).content("""
                        {"text": "hello"}"""))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/vault/setup").contentType(MediaType.APPLICATION_JSON)
                        .content(passphrase(PASSPHRASE)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("UNLOCKED"))
                .andExpect(jsonPath("$.encryptedExisting").value(0));

        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON).content("""
                        {"text": "Locker code is 4417"}"""))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/vault/lock"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LOCKED"));

        mvc.perform(get("/api/recall").param("q", "locker code"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.title").value("Vault locked"));
        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON).content("""
                        {"text": "another"}"""))
                .andExpect(status().isLocked());

        mvc.perform(post("/api/vault/unlock").contentType(MediaType.APPLICATION_JSON)
                        .content(passphrase("wrong passphrase here")))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/vault/unlock").contentType(MediaType.APPLICATION_JSON)
                        .content(passphrase(PASSPHRASE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNLOCKED"));

        mvc.perform(get("/api/recall").param("q", "locker code"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].content").value("Locker code is 4417"));
    }

    @Test
    void rejectsShortPassphraseAndSecondSetup() throws Exception {
        resetVault();
        mvc.perform(post("/api/vault/setup").contentType(MediaType.APPLICATION_JSON).content(passphrase("short")))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/vault/setup").contentType(MediaType.APPLICATION_JSON).content(passphrase(PASSPHRASE)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/vault/setup").contentType(MediaType.APPLICATION_JSON).content(passphrase(PASSPHRASE)))
                .andExpect(status().isConflict());
    }

    /** Memories saved by M1 were plaintext (enc_version 0). Setting a passphrase encrypts them. */
    @Test
    void setupEncryptsMemoriesFromBeforeEncryption() throws Exception {
        resetVault();
        String vector = toLiteral(new HashingEmbeddingModel(DIMENSIONS).embed("old memory from M1"));
        jdbc.sql("""
                        INSERT INTO memories (user_id, type, content_enc, enc_version, embedding, search_tsv)
                        VALUES (:u, 'note', :c, 0, CAST(:v AS vector), to_tsvector('english', 'old memory from M1'))
                        """)
                .param("u", props.localUserId())
                .param("c", "old memory from M1".getBytes(StandardCharsets.UTF_8))
                .param("v", vector)
                .update();

        mvc.perform(post("/api/vault/setup").contentType(MediaType.APPLICATION_JSON).content(passphrase(PASSPHRASE)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.encryptedExisting").value(1));

        Integer version = jdbc.sql("SELECT enc_version FROM memories").query(Integer.class).single();
        byte[] stored = jdbc.sql("SELECT content_enc FROM memories").query(byte[].class).single();
        assertThat(version).isEqualTo(1);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("old memory");

        mvc.perform(get("/api/recall").param("q", "old memory from M1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].content").value("old memory from M1"));
    }

    @Test
    void passphraseIsNeverStored() throws Exception {
        String row = jdbc.sql("SELECT row_to_json(u)::text FROM users u WHERE id = :id")
                .param("id", props.localUserId()).query(String.class).single();
        assertThat(row).doesNotContain(PASSPHRASE).contains("argon2id");
    }

    private static String passphrase(String value) {
        return "{\"passphrase\": \"" + value + "\"}";
    }

    private static String toLiteral(float[] v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) {
            sb.append(i == 0 ? "" : ",").append(v[i]);
        }
        return sb.append(']').toString();
    }
}
