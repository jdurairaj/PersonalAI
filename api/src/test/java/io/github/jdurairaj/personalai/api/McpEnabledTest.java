package io.github.jdurairaj.personalai.api;

import io.github.jdurairaj.personalai.api.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in MCP: with personalai.mcp.enabled=true, an MCP client (e.g. Claude Desktop) can initialize,
 * list the tools and call them over streamable HTTP at /mcp.
 */
@TestPropertySource(properties = "personalai.mcp.enabled=true")
class McpEnabledTest extends IntegrationTestBase {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Test
    void clientCanListAndCallTools() throws Exception {
        HttpResponse<String> init = rpc(null, """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{
                  "protocolVersion":"2025-06-18","capabilities":{},
                  "clientInfo":{"name":"personalai-test","version":"1.0"}}}""");
        assertThat(init.statusCode()).isEqualTo(200);
        assertThat(init.body()).contains("\"personalai\"");
        String session = init.headers().firstValue("Mcp-Session-Id").orElseThrow();

        HttpResponse<String> initialized = rpc(session, """
                {"jsonrpc":"2.0","method":"notifications/initialized"}""");
        assertThat(initialized.statusCode()).isBetween(200, 299);

        HttpResponse<String> tools = rpc(session, """
                {"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""");
        assertThat(tools.body()).contains("\"remember\"", "\"recall\"", "\"list\"");

        HttpResponse<String> saved = rpc(session, """
                {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"remember",
                  "arguments":{"text":"Sam goes to Maple Grove Middle School","type":"fact"}}}""");
        assertThat(saved.body()).contains("Saved.");
        assertThat(jdbc.sql("SELECT count(*) FROM memories").query(Long.class).single()).isEqualTo(1L);

        HttpResponse<String> recalled = rpc(session, """
                {"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"recall",
                  "arguments":{"query":"which school does Sam go to"}}}""");
        assertThat(recalled.body()).contains("Maple Grove Middle School");
    }

    @Test
    void lockedVaultIsReportedToTheClient() throws Exception {
        vault.lock(props.localUserId());
        HttpResponse<String> init = rpc(null, """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{
                  "protocolVersion":"2025-06-18","capabilities":{},
                  "clientInfo":{"name":"personalai-test","version":"1.0"}}}""");
        String session = init.headers().firstValue("Mcp-Session-Id").orElseThrow();
        rpc(session, """
                {"jsonrpc":"2.0","method":"notifications/initialized"}""");

        HttpResponse<String> recalled = rpc(session, """
                {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"recall",
                  "arguments":{"query":"anything"}}}""");
        assertThat(recalled.body()).contains("PersonalAI is locked");
    }

    private HttpResponse<String> rpc(String session, String json) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (session != null) {
            req.header("Mcp-Session-Id", session);
            req.header("MCP-Protocol-Version", "2025-06-18");
        }
        return http.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }
}
