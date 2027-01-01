package io.github.jdurairaj.personalai.api.mcp;

import io.github.jdurairaj.personalai.api.config.PersonalAiProperties;
import io.github.jdurairaj.personalai.api.dto.MemoryResponse;
import io.github.jdurairaj.personalai.core.exception.VaultLockedException;
import io.github.jdurairaj.personalai.core.exception.VaultNotInitializedException;
import io.github.jdurairaj.personalai.core.model.Memory;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.service.MemoryService;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/**
 * MCP tools for AI apps such as Claude Desktop. Only registered when {@code personalai.mcp.enabled=true}.
 * Tool errors are returned as plain messages the calling model can relay to the user.
 */
@Component
@ConditionalOnProperty(prefix = "personalai.mcp", name = "enabled", havingValue = "true")
public class MemoryTools {

    private final MemoryService memories;
    private final PersonalAiProperties props;

    public MemoryTools(MemoryService memories, PersonalAiProperties props) {
        this.memories = memories;
        this.props = props;
    }

    @McpTool(name = "remember",
            description = "Save a fact, preference, event or note about the user to their personal memory. "
                    + "Use one short, self-contained statement per call, written in third person "
                    + "(e.g. 'The user prefers window seats on long flights').")
    public ToolResult remember(
            @McpToolParam(description = "The memory to save, one statement") String text,
            @McpToolParam(description = "One of: fact, preference, event, note. Defaults to note.", required = false)
            String type,
            @McpToolParam(description = "Comma-separated tags, e.g. 'family,school'", required = false) String tags) {
        return guarded(() -> {
            MemoryType t = type == null || type.isBlank() ? null : MemoryType.fromCode(type);
            List<String> tagList = tags == null || tags.isBlank() ? List.of() : Arrays.asList(tags.split(","));
            Memory saved = memories.remember(props.localUserId(), text, t, tagList);
            return ToolResult.ok("Saved.", List.of(MemoryResponse.from(saved)));
        });
    }

    @McpTool(name = "recall",
            description = "Search the user's personal memory for facts relevant to a question. "
                    + "Returns the most relevant memories first, each with a relevance score from 0 to 1. "
                    + "Answer only from what is returned; say so if nothing relevant is found.")
    public ToolResult recall(
            @McpToolParam(description = "What to look for, in natural language") String query,
            @McpToolParam(description = "Maximum results, 1-20. Defaults to 8.", required = false) Integer k) {
        return guarded(() -> {
            int limit = k == null ? props.memory().recallTopK() : Math.clamp(k, 1, 20);
            List<MemoryResponse> results = memories.recall(props.localUserId(), query, limit).stream()
                    .map(MemoryResponse::from)
                    .toList();
            return ToolResult.ok(results.isEmpty() ? "No matching memories." : results.size() + " memories found.",
                    results);
        });
    }

    @McpTool(name = "list",
            description = "List the user's most recent memories, optionally filtered by type or tag.")
    public ToolResult list(
            @McpToolParam(description = "One of: fact, preference, event, note", required = false) String type,
            @McpToolParam(description = "Tag to filter by", required = false) String tag,
            @McpToolParam(description = "Maximum results, 1-50. Defaults to 20.", required = false) Integer limit) {
        return guarded(() -> {
            MemoryType t = type == null || type.isBlank() ? null : MemoryType.fromCode(type);
            List<MemoryResponse> results = memories.list(props.localUserId(), t, tag, limit == null ? 20 : limit)
                    .stream().map(MemoryResponse::from).toList();
            return ToolResult.ok(results.size() + " memories.", results);
        });
    }

    private static ToolResult guarded(Supplier<ToolResult> action) {
        try {
            return action.get();
        } catch (VaultLockedException e) {
            return ToolResult.error("PersonalAI is locked. Ask the user to unlock it "
                    + "(POST /api/vault/unlock) and try again.");
        } catch (VaultNotInitializedException e) {
            return ToolResult.error("PersonalAI has no passphrase yet. Ask the user to set one "
                    + "(POST /api/vault/setup) and try again.");
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /** Structured tool output. */
    public record ToolResult(boolean ok, String message, List<MemoryResponse> memories) {

        static ToolResult ok(String message, List<MemoryResponse> memories) {
            return new ToolResult(true, message, memories);
        }

        static ToolResult error(String message) {
            return new ToolResult(false, message, List.of());
        }
    }
}
