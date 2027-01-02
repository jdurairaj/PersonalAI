package io.personalai.api;

import com.jayway.jsonpath.JsonPath;
import io.personalai.api.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReviewApiTest extends IntegrationTestBase {

    @Test
    void lowConfidenceFactStaysOutOfRecallListAndAskUntilApproved() throws Exception {
        String id = remember("Alex works at Globex", 0.5);

        assertRecallIsEmpty("where does Alex work");
        mvc.perform(get("/api/memories")).andExpect(jsonPath("$.memories", hasSize(0)));
        mvc.perform(get("/api/ask").param("q", "where does Alex work"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("I don't know that yet."));
        assertThat(languageModel.userPrompts()).isEmpty();   // nothing to ground on, model not called

        mvc.perform(get("/api/review"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending", hasSize(1)))
                .andExpect(jsonPath("$.pending[0].memory.id").value(id))
                .andExpect(jsonPath("$.pending[0].memory.content").value("Alex works at Globex"))
                .andExpect(jsonPath("$.pending[0].memory.confidence").value(0.5))
                .andExpect(jsonPath("$.pending[0].memory.status").value("pending_review"))
                .andExpect(jsonPath("$.pending[0].supersedes").doesNotExist());

        mvc.perform(post("/api/review/{id}/approve", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("active"));

        mvc.perform(get("/api/recall").param("q", "where does Alex work"))
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].id").value(id));
        mvc.perform(get("/api/review")).andExpect(jsonPath("$.pending", hasSize(0)));
    }

    @Test
    void theThresholdItselfIsActive() throws Exception {
        remember("Alex works at Acme", 0.70);

        mvc.perform(get("/api/review")).andExpect(jsonPath("$.pending", hasSize(0)));
        mvc.perform(get("/api/recall").param("q", "where does Alex work"))
                .andExpect(jsonPath("$.results", hasSize(1)));
    }

    @Test
    void rejectedMemoryNeverEntersRecallAndCanOnlyBeReviewedOnce() throws Exception {
        String id = remember("Alex works at Globex", 0.4);

        mvc.perform(post("/api/review/{id}/reject", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("rejected"));

        assertRecallIsEmpty("where does Alex work");
        mvc.perform(get("/api/review")).andExpect(jsonPath("$.pending", hasSize(0)));
        mvc.perform(post("/api/review/{id}/approve", id)).andExpect(status().isNotFound());
        mvc.perform(post("/api/review/{id}/reject", id)).andExpect(status().isNotFound());
        assertThat(statusOf(id)).isEqualTo("rejected");
    }

    @Test
    void lowConfidenceReplacementLeavesTheOldMemoryCurrentUntilApproved() throws Exception {
        String lakeview = remember("The user lives in Lakeview", null);

        String hillcrest = created(post("/api/memories/{id}/supersede", lakeview)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"The user lives in Hillcrest\", \"confidence\": 0.6}"), "pending_review");

        // still Lakeview until the replacement is approved
        mvc.perform(get("/api/recall").param("q", "where does the user live"))
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].id").value(lakeview));
        mvc.perform(get("/api/memories/{id}/history", lakeview)).andExpect(jsonPath("$.versions", hasSize(1)));
        mvc.perform(get("/api/review"))
                .andExpect(jsonPath("$.pending", hasSize(1)))
                .andExpect(jsonPath("$.pending[0].memory.id").value(hillcrest))
                .andExpect(jsonPath("$.pending[0].memory.type").value("fact"))     // inherited
                .andExpect(jsonPath("$.pending[0].supersedes.id").value(lakeview))
                .andExpect(jsonPath("$.pending[0].supersedes.content").value("The user lives in Lakeview"));

        mvc.perform(post("/api/review/{id}/approve", hillcrest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("active"));

        mvc.perform(get("/api/recall").param("q", "where does the user live"))
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].id").value(hillcrest));
        String history = mvc.perform(get("/api/memories/{id}/history", hillcrest))
                .andExpect(jsonPath("$.versions", hasSize(2)))
                .andExpect(jsonPath("$.versions[0].id").value(lakeview))
                .andExpect(jsonPath("$.versions[0].status").value("superseded"))
                .andExpect(jsonPath("$.versions[0].supersededBy").value(hillcrest))
                .andExpect(jsonPath("$.versions[1].id").value(hillcrest))
                .andReturn().getResponse().getContentAsString();
        // Hillcrest became current when approved, exactly when Lakeview stopped being current
        String lakeviewTo = JsonPath.read(history, "$.versions[0].validTo");
        String hillcrestFrom = JsonPath.read(history, "$.versions[1].validFrom");
        assertThat(hillcrestFrom).isEqualTo(lakeviewTo);
    }

    @Test
    void replacementOfAMemoryThatIsNoLongerCurrentIsAConflict() throws Exception {
        String lakeview = remember("The user lives in Lakeview", null);
        String hillcrest = pendingReplacement(lakeview, "The user lives in Hillcrest");
        String oakridge = pendingReplacement(lakeview, "The user lives in Oakridge");

        mvc.perform(post("/api/review/{id}/approve", hillcrest)).andExpect(status().isOk());
        mvc.perform(post("/api/review/{id}/approve", oakridge))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Review conflict"));

        assertThat(statusOf(oakridge)).isEqualTo("pending_review");   // unchanged; can still be rejected
        assertThat(statusOf(hillcrest)).isEqualTo("active");
        mvc.perform(post("/api/review/{id}/reject", oakridge)).andExpect(status().isOk());
    }

    @Test
    void unknownOrActiveIdsAreNotFoundAndBadInputIsRejected() throws Exception {
        String unknown = UUID.randomUUID().toString();
        mvc.perform(post("/api/review/{id}/approve", unknown)).andExpect(status().isNotFound());
        mvc.perform(post("/api/review/{id}/reject", unknown)).andExpect(status().isNotFound());

        String active = remember("Alex works at Acme", null);
        mvc.perform(post("/api/review/{id}/approve", active))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Memory not found"));
        mvc.perform(post("/api/review/{id}/reject", active)).andExpect(status().isNotFound());
        assertThat(statusOf(active)).isEqualTo("active");

        String pending = remember("Alex works at Globex", 0.5);
        mvc.perform(post("/api/memories/{id}/supersede", pending).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"x\"}")).andExpect(status().isNotFound());   // only current memories

        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"x\", \"confidence\": 1.5}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/review").param("limit", "0")).andExpect(status().isBadRequest());
    }

    @Test
    void lockedVaultIsRejected() throws Exception {
        String pending = remember("Alex works at Globex", 0.5);
        vault.lock(props.localUserId());

        mvc.perform(get("/api/review")).andExpect(status().isLocked());
        mvc.perform(post("/api/review/{id}/approve", pending)).andExpect(status().isLocked());
        mvc.perform(post("/api/review/{id}/reject", pending)).andExpect(status().isLocked());
        assertThat(statusOf(pending)).isEqualTo("pending_review");
    }

    private String remember(String text, Double confidence) throws Exception {
        String c = confidence == null ? "" : ", \"confidence\": " + confidence;
        String expected = confidence != null && confidence < 0.70 ? "pending_review" : "active";
        return created(post("/api/memories").contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"" + text + "\", \"type\": \"fact\"" + c + "}"), expected);
    }

    private String pendingReplacement(String id, String text) throws Exception {
        return created(post("/api/memories/{id}/supersede", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"" + text + "\", \"confidence\": 0.5}"), "pending_review");
    }

    private String created(org.springframework.test.web.servlet.RequestBuilder request, String status)
            throws Exception {
        String body = mvc.perform(request)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value(status))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private void assertRecallIsEmpty(String query) throws Exception {
        mvc.perform(get("/api/recall").param("q", query))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(0)));
    }

    private String statusOf(String id) {
        return jdbc.sql("SELECT status FROM memories WHERE id = CAST(:id AS uuid)")
                .param("id", id).query(String.class).single();
    }
}
