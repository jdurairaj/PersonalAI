package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import io.github.jdurairaj.personalai.core.exception.InvalidModelOutputException;
import io.github.jdurairaj.personalai.core.model.ExtractedFact;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.model.Verdict;
import io.github.jdurairaj.personalai.core.port.FactJudge.Judgement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.RequestBuilder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ClassifyApiTest extends IntegrationTestBase {

    private static final ExtractedFact HILLCREST =
            new ExtractedFact("The user lives in Hillcrest", MemoryType.FACT, 0.95);
    private static final ExtractedFact HIKING = new ExtractedFact("Alex loves hiking", MemoryType.PREFERENCE, 0.9);

    private String lakeviewId;

    @BeforeEach
    void storeLakeview() throws Exception {
        String body = mvc.perform(post("/api/memories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\": \"The user lives in Lakeview\", \"type\": \"fact\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        lakeviewId = com.jayway.jsonpath.JsonPath.read(body, "$.id");
    }

    @Test
    void comparesSimilarFactsAndSkipsTheModelForUnrelatedOnes() throws Exception {
        factExtractor.returns(List.of(HILLCREST, HIKING));
        factJudge.returns(new Judgement(Verdict.CONTRADICTION, 1, "Both give the user's current town."));

        mvc.perform(classify("We moved to Hillcrest. Alex loves hiking."))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.facts", hasSize(2)))
                .andExpect(jsonPath("$.facts[0].fact.text").value("The user lives in Hillcrest"))
                .andExpect(jsonPath("$.facts[0].verdict").value("CONTRADICTION"))
                .andExpect(jsonPath("$.facts[0].related.id").value(lakeviewId))
                .andExpect(jsonPath("$.facts[0].related.content").value("The user lives in Lakeview"))
                .andExpect(jsonPath("$.facts[0].reason").value("Both give the user's current town."))
                .andExpect(jsonPath("$.facts[1].verdict").value("NEW"))
                .andExpect(jsonPath("$.facts[1].related").doesNotExist());

        // only the similar fact went to the model, with the stored memory numbered
        assertThat(factJudge.prompts()).singleElement().satisfies(p -> {
            assertThat(p).contains("[1] (").contains("The user lives in Lakeview");
            assertThat(p).endsWith("New fact: The user lives in Hillcrest");
        });
        // preview only: nothing new was stored
        assertThat(jdbc.sql("SELECT count(*) FROM memories").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void verdictNamingNoStoredMemoryBecomesNew() throws Exception {
        factExtractor.returns(List.of(HILLCREST));
        factJudge.returns(new Judgement(Verdict.DUPLICATE, 7, "Same thing."));

        mvc.perform(classify("We moved to Hillcrest."))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.facts[0].verdict").value("NEW"))
                .andExpect(jsonPath("$.facts[0].related").doesNotExist());
    }

    @Test
    void lockedVaultFailsBeforeExtraction() throws Exception {
        vault.lock(props.localUserId());

        mvc.perform(classify("We moved to Hillcrest.")).andExpect(status().isLocked());
        assertThat(factExtractor.texts()).isEmpty();
    }

    @Test
    void retriesTheJudgeOnceThenReportsBadGateway() throws Exception {
        factExtractor.returns(List.of(HILLCREST));
        factJudge.failsWith(new InvalidModelOutputException("not json", null));

        mvc.perform(classify("We moved to Hillcrest.")).andExpect(status().isBadGateway());
        assertThat(factJudge.prompts()).hasSize(2);
    }

    private static RequestBuilder classify(String text) {
        return post("/api/classify").contentType(MediaType.APPLICATION_JSON).content("{\"text\": \"" + text + "\"}");
    }
}
