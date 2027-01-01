package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Strict security mode never writes plaintext into the full-text index. */
@TestPropertySource(properties = "personalai.security.mode=strict")
class StrictModeTest extends IntegrationTestBase {

    @Test
    void doesNotIndexPlaintext() throws Exception {
        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON).content("""
                        {"text": "Bank PIN hint: favourite cricketer"}"""))
                .andExpect(status().isCreated());

        Long nulls = jdbc.sql("SELECT count(*) FROM memories WHERE search_tsv IS NULL").query(Long.class).single();
        assertThat(nulls).isEqualTo(1L);
    }
}
