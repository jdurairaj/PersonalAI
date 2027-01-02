package io.personalai.api;

import com.jayway.jsonpath.JsonPath;
import io.personalai.api.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SupersedeApiTest extends IntegrationTestBase {

    @Test
    void supersededMemoryLeavesRecallListAndAskButStaysInHistory() throws Exception {
        String lakeview = remember("The user lives in Lakeview", "fact", "home");

        String hillcrest = supersede(lakeview, "{\"text\": \"The user lives in Hillcrest\"}");

        // recall and list only see the current version
        mvc.perform(get("/api/recall").param("q", "where does the user live").param("k", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results", hasSize(1)))
                .andExpect(jsonPath("$.results[0].id").value(hillcrest))
                .andExpect(jsonPath("$.results[0].type").value("fact"))      // inherited
                .andExpect(jsonPath("$.results[0].tags[0]").value("home"));  // inherited
        mvc.perform(get("/api/memories"))
                .andExpect(jsonPath("$.memories", hasSize(1)))
                .andExpect(jsonPath("$.memories[0].content").value("The user lives in Hillcrest"));

        // ask only gives the model the current version
        languageModel.reply("The user lives in Hillcrest [1].");
        mvc.perform(get("/api/ask").param("q", "where does the user live")).andExpect(status().isOk());
        assertThat(languageModel.userPrompts().getLast()).contains("Hillcrest").doesNotContain("Lakeview");

        // history from either id: oldest first, the old one closed and linked to the new one
        for (String id : List.of(lakeview, hillcrest)) {
            mvc.perform(get("/api/memories/{id}/history", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.versions", hasSize(2)))
                    .andExpect(jsonPath("$.versions[0].id").value(lakeview))
                    .andExpect(jsonPath("$.versions[0].content").value("The user lives in Lakeview"))
                    .andExpect(jsonPath("$.versions[0].status").value("superseded"))
                    .andExpect(jsonPath("$.versions[0].validTo", notNullValue()))
                    .andExpect(jsonPath("$.versions[0].supersededBy").value(hillcrest))
                    .andExpect(jsonPath("$.versions[1].id").value(hillcrest))
                    .andExpect(jsonPath("$.versions[1].status").value("active"))
                    .andExpect(jsonPath("$.versions[1].validTo").doesNotExist());
        }
    }

    @Test
    void historyFollowsAChainOfThree() throws Exception {
        String a = remember("Sam has violin on Tuesdays", "event", null);
        String b = supersede(a, "{\"text\": \"Sam has violin on Tuesdays and Thursdays\"}");
        String c = supersede(b, "{\"text\": \"Sam has violin on Thursdays\", \"tags\": [\"music\"]}");

        mvc.perform(get("/api/memories/{id}/history", b))
                .andExpect(jsonPath("$.versions", hasSize(3)))
                .andExpect(jsonPath("$.versions[0].id").value(a))
                .andExpect(jsonPath("$.versions[1].id").value(b))
                .andExpect(jsonPath("$.versions[2].id").value(c))
                .andExpect(jsonPath("$.versions[2].tags[0]").value("music"));
    }

    @Test
    void aMemoryCanOnlyBeSupersededOnce() throws Exception {
        String lakeview = remember("The user lives in Lakeview", "fact", null);
        supersede(lakeview, "{\"text\": \"The user lives in Hillcrest\"}");

        mvc.perform(post("/api/memories/{id}/supersede", lakeview).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\": \"The user lives in Oakridge\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Memory not found"));
        assertThat(count()).isEqualTo(2);   // nothing inserted by the failed call
    }

    @Test
    void unknownIdsAreNotFoundAndBadInputIsRejected() throws Exception {
        String unknown = UUID.randomUUID().toString();
        mvc.perform(post("/api/memories/{id}/supersede", unknown).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"x\"}")).andExpect(status().isNotFound());
        mvc.perform(get("/api/memories/{id}/history", unknown)).andExpect(status().isNotFound());

        String id = remember("The user lives in Lakeview", "fact", null);
        mvc.perform(post("/api/memories/{id}/supersede", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \" \"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/memories/{id}/supersede", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"x\", \"confidence\": 2}")).andExpect(status().isBadRequest());
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void newVersionIsEncryptedAndLockedVaultIsRejected() throws Exception {
        String id = remember("The user lives in Lakeview", "fact", null);
        String next = supersede(id, "{\"text\": \"The user lives in Hillcrest\"}");
        assertThat(jdbc.sql("SELECT enc_version FROM memories WHERE id = CAST(:id AS uuid)")
                .param("id", next).query(Integer.class).single()).isEqualTo(1);

        vault.lock(props.localUserId());
        mvc.perform(post("/api/memories/{id}/supersede", next).contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"The user lives in Oakridge\"}")).andExpect(status().isLocked());
        mvc.perform(get("/api/memories/{id}/history", next)).andExpect(status().isLocked());
    }

    private String remember(String text, String type, String tag) throws Exception {
        String tags = tag == null ? "" : ", \"tags\": [\"" + tag + "\"]";
        String body = mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\": \"" + text + "\", \"type\": \"" + type + "\"" + tags + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private String supersede(String id, String json) throws Exception {
        String body = mvc.perform(post("/api/memories/{id}/supersede", id).contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private long count() {
        return jdbc.sql("SELECT count(*) FROM memories").query(Long.class).single();
    }
}
