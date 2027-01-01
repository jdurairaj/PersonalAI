package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The agent name is an external property: changing it renames the assistant everywhere. */
@TestPropertySource(properties = {
        "personalai.agent.name=Jarvis",
        "personalai.agent.wake-words=hey jarvis,jarvis"
})
class AgentConfigTest extends IntegrationTestBase {

    @Test
    void exposesConfiguredAgentName() throws Exception {
        mvc.perform(get("/api/agent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Jarvis"))
                .andExpect(jsonPath("$.greeting").value("Hi, I'm Jarvis. What should I remember?"))
                .andExpect(jsonPath("$.wakeWords[0]").value("hey jarvis"))
                .andExpect(jsonPath("$.wakeWords[1]").value("jarvis"));
    }
}
