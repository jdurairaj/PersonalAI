package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import io.github.jdurairaj.personalai.core.exception.InvalidModelOutputException;
import io.github.jdurairaj.personalai.core.model.ExtractedFact;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExtractApiTest extends IntegrationTestBase {

    private static final String CHAT = "We moved to Hillcrest last month. Sam started violin on Tuesdays. What should I cook?";

    @Test
    void returnsCleanedFactsWithoutStoringThem() throws Exception {
        factExtractor.returns(List.of(
                new ExtractedFact("  The user lives in Hillcrest ", MemoryType.FACT, 0.95),
                new ExtractedFact("Sam has violin lessons on Tuesdays", MemoryType.EVENT, 1.4),
                new ExtractedFact("the user lives in hillcrest.", MemoryType.FACT, 0.9)));

        mvc.perform(extract(CHAT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.facts", hasSize(2)))
                .andExpect(jsonPath("$.facts[0].text").value("The user lives in Hillcrest"))
                .andExpect(jsonPath("$.facts[0].type").value("fact"))
                .andExpect(jsonPath("$.facts[1].type").value("event"))
                .andExpect(jsonPath("$.facts[1].confidence").value(1.0));

        assertThat(factExtractor.texts()).containsExactly(CHAT);
        assertThat(jdbc.sql("SELECT count(*) FROM memories").query(Long.class).single()).isZero();
    }

    @Test
    void worksWhileTheVaultIsLockedBecauseNothingIsReadOrStored() throws Exception {
        vault.lock(props.localUserId());

        mvc.perform(extract(CHAT)).andExpect(status().isOk()).andExpect(jsonPath("$.facts", hasSize(0)));
    }

    @Test
    void retriesOnceThenReportsBadGateway() throws Exception {
        factExtractor.failsWith(new InvalidModelOutputException("not json", null));

        mvc.perform(extract(CHAT))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.title").value("Model output invalid"));
        assertThat(factExtractor.texts()).hasSize(2);
    }

    @Test
    void rejectsBlankOrOversizedText() throws Exception {
        mvc.perform(extract(" ")).andExpect(status().isBadRequest());
        mvc.perform(extract("x".repeat(20_001))).andExpect(status().isBadRequest());
        assertThat(factExtractor.texts()).isEmpty();
    }

    private static org.springframework.test.web.servlet.RequestBuilder extract(String text) {
        return post("/api/extract").contentType(MediaType.APPLICATION_JSON)
                .content("{\"text\": \"" + text + "\"}");
    }
}
