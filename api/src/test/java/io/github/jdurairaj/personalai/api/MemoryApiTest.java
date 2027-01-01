package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MemoryApiTest extends IntegrationTestBase {

    @Test
    void remembersAndRecallsTheRightMemoryFirst() throws Exception {
        remember("""
                {"text": "Sam's school is Maple Grove Middle School in Lakeview", "type": "fact", "tags": ["Family"]}""");
        remember("""
                {"text": "Camping trip to the mountains in June: hiking and a lake", "type": "event"}""");
        remember("""
                {"text": "I prefer window seats on long flights", "type": "preference"}""");

        mvc.perform(get("/api/recall").param("q", "which school does Sam go to").param("k", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(2)))
                .andExpect(jsonPath("$.results[0].content", startsWith("Sam's school")))
                .andExpect(jsonPath("$.results[0].type").value("fact"))
                .andExpect(jsonPath("$.results[0].tags[0]").value("family"))
                .andExpect(jsonPath("$.results[0].status").value("active"))
                .andExpect(result -> {
                    List<Number> raw = com.jayway.jsonpath.JsonPath.read(
                            result.getResponse().getContentAsString(), "$.results[*].score");
                    List<Double> scores = raw.stream().map(Number::doubleValue).toList();
                    assertThat(scores).isSortedAccordingTo(Comparator.reverseOrder());
                });
    }

    @Test
    void exactTextScoresNearOne() throws Exception {
        remember("""
                {"text": "Passport renewal is due in March"}""");

        mvc.perform(get("/api/recall").param("q", "Passport renewal is due in March"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].similarity", closeTo(1.0, 1e-4)))
                .andExpect(jsonPath("$.results[0].score", closeTo(1.0, 1e-3)))
                .andExpect(jsonPath("$.results[0].type").value("note"));
    }

    @Test
    void contentIsEncryptedAtRest() throws Exception {
        remember("""
                {"text": "Dentist appointment every six months"}""");

        byte[] stored = jdbc.sql("SELECT content_enc FROM memories").query(byte[].class).single();
        Integer version = jdbc.sql("SELECT enc_version FROM memories").query(Integer.class).single();

        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("Dentist");
        assertThat(version).isEqualTo(1);
    }

    @Test
    void storesEmbeddingAndFullTextIndex() throws Exception {
        remember("""
                {"text": "Dentist appointment every six months"}""");

        Integer dims = jdbc.sql("SELECT vector_dims(embedding) FROM memories").query(Integer.class).single();
        Boolean indexed = jdbc.sql("SELECT search_tsv @@ plainto_tsquery('english', 'dentist') FROM memories")
                .query(Boolean.class).single();

        assertThat(dims).isEqualTo(DIMENSIONS);
        assertThat(indexed).isTrue();
    }

    /**
     * The test embedding model only matches identical words, so "dentists" ≠ "dentist" for vectors and the
     * bus memory wins on shared words ("where", "does"). Full-text search stems "dentists" → "dentist" and
     * ignores stop words, so hybrid ranking puts the dentist memory first.
     */
    @Test
    void hybridSearchUsesKeywordsWhenVectorsMiss() throws Exception {
        remember("""
                {"text": "Dentist appointment every six months"}""");
        remember("""
                {"text": "where does the school bus stop"}""");

        mvc.perform(get("/api/recall").param("q", "where does dentists").param("k", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].content").value("Dentist appointment every six months"));
    }

    @Test
    void listsNewestFirstWithFilters() throws Exception {
        remember("""
                {"text": "First memory", "type": "fact", "tags": ["alpha"]}""");
        remember("""
                {"text": "Second memory", "type": "note", "tags": ["beta"]}""");

        mvc.perform(get("/api/memories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memories", hasSize(2)))
                .andExpect(jsonPath("$.memories[0].content").value("Second memory"))
                .andExpect(jsonPath("$.memories[0].score").doesNotExist())
                .andExpect(jsonPath("$.memories[0].similarity").doesNotExist());
        mvc.perform(get("/api/memories").param("type", "fact"))
                .andExpect(jsonPath("$.memories", hasSize(1)))
                .andExpect(jsonPath("$.memories[0].content").value("First memory"));
        mvc.perform(get("/api/memories").param("tag", "beta"))
                .andExpect(jsonPath("$.memories", hasSize(1)))
                .andExpect(jsonPath("$.memories[0].content").value("Second memory"));
    }

    @Test
    void rejectsInvalidRequests() throws Exception {
        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON).content("""
                        {"text": "   "}"""))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON).content("""
                        {"text": "hello", "type": "not-a-type"}"""))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/recall").param("q", "anything").param("k", "500"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void recallOnEmptyStoreReturnsNoResults() throws Exception {
        mvc.perform(get("/api/recall").param("q", "anything"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(0)));
    }

    private void remember(String json) throws Exception {
        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/api/memories/")))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.score").doesNotExist());
    }
}
