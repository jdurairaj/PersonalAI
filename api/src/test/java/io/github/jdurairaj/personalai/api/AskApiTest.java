package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import io.github.jdurairaj.personalai.core.service.AskService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AskApiTest extends IntegrationTestBase {

    @Test
    void answersFromMemoriesAndReturnsCitedSources() throws Exception {
        remember("Sam goes to Maple Grove Middle School");
        remember("Camping trip to the mountains in June");
        languageModel.reply("Sam goes to Maple Grove Middle School [1].");

        mvc.perform(get("/api/ask").param("q", "Where does Sam go to school?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.question").value("Where does Sam go to school?"))
                .andExpect(jsonPath("$.answer").value("Sam goes to Maple Grove Middle School [1]."))
                .andExpect(jsonPath("$.sources", hasSize(1)))
                .andExpect(jsonPath("$.sources[0].ref").value(1))
                .andExpect(jsonPath("$.sources[0].content", startsWith("Sam goes to")));

        // the model saw decrypted, numbered memories and the question, nothing else
        assertThat(languageModel.userPrompts()).singleElement().satisfies(prompt -> {
            assertThat(prompt).contains("[1] (").contains("Sam goes to Maple Grove Middle School");
            assertThat(prompt).endsWith("Question: Where does Sam go to school?");
        });
    }

    @Test
    void emptyStoreAnswersWithoutCallingTheModel() throws Exception {
        mvc.perform(get("/api/ask").param("q", "Where does Sam go to school?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value(AskService.NO_ANSWER))
                .andExpect(jsonPath("$.sources", hasSize(0)));

        assertThat(languageModel.userPrompts()).isEmpty();
    }

    @Test
    void ignoresCitationsThatDontMatchAMemoryAndStripsReasoning() throws Exception {
        remember("Sam goes to Maple Grove Middle School");
        languageModel.reply("<think>the first memory answers it</think>\nMaple Grove Middle School [1][7].");

        mvc.perform(get("/api/ask").param("q", "Sam's school?").param("k", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("Maple Grove Middle School [1][7]."))
                .andExpect(jsonPath("$.sources", hasSize(1)))
                .andExpect(jsonPath("$.sources[0].ref").value(1));
    }

    @Test
    void lockedVaultIsRejected() throws Exception {
        vault.lock(props.localUserId());

        mvc.perform(get("/api/ask").param("q", "anything"))
                .andExpect(status().isLocked());
        assertThat(languageModel.userPrompts()).isEmpty();
    }

    @Test
    void rejectsBlankQuestionAndBadK() throws Exception {
        mvc.perform(get("/api/ask").param("q", " ")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/ask").param("q", "hi").param("k", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/ask").param("q", "hi").param("k", "21")).andExpect(status().isBadRequest());
    }

    private void remember(String text) throws Exception {
        mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\": \"" + text + "\", \"type\": \"fact\"}"))
                .andExpect(status().isCreated());
    }
}
