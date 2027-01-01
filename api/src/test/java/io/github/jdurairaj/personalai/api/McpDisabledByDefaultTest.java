package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.mcp.MemoryTools;
import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Fully local by default: no MCP endpoint and no MCP tools unless personalai.mcp.enabled=true. */
class McpDisabledByDefaultTest extends IntegrationTestBase {

    @Autowired
    private ApplicationContext context;

    @Test
    void noMcpEndpointByDefault() throws Exception {
        mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON)
                        .header("Accept", "application/json, text/event-stream")
                        .content("""
                                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}"""))
                .andExpect(status().isNotFound());

        assertThat(context.getBeanNamesForType(MemoryTools.class)).isEmpty();
        assertThat(props.mcp().enabled()).isFalse();
    }
}
