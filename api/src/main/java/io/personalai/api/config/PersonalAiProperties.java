package io.personalai.api.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * All {@code personalai.*} settings. The agent name is deliberately external so every user can call
 * their assistant whatever they like: {@code PERSONALAI_AGENT_NAME=Jarvis}.
 */
@Validated
@ConfigurationProperties("personalai")
public record PersonalAiProperties(
        @Valid @NotNull @DefaultValue Agent agent,
        @Valid @NotNull @DefaultValue Embedding embedding,
        @Valid @NotNull @DefaultValue Memory memory,
        @Valid @NotNull @DefaultValue Security security,
        @Valid @NotNull @DefaultValue Mcp mcp,
        @NotNull @DefaultValue("00000000-0000-0000-0000-000000000001") UUID localUserId) {

    public record Agent(
            @NotBlank @DefaultValue("Iyal") String name,
            @DefaultValue List<String> wakeWords,
            @NotBlank @DefaultValue("concise, warm, precise") String persona,
            @NotBlank @DefaultValue("Hi, I'm {name}. What should I remember?") String greeting) {

        public String renderedGreeting() {
            return greeting.replace("{name}", name);
        }
    }

    public record Embedding(
            @Min(1) @Max(16000) @DefaultValue("768") int dimensions) {
    }

    public record Memory(
            @Min(1) @Max(50) @DefaultValue("8") int recallTopK,
            @PositiveOrZero @DefaultValue("1.0") double vectorWeight,
            @PositiveOrZero @DefaultValue("1.0") double keywordWeight,
            @PositiveOrZero @DefaultValue("0.01") double recencyWeight,
            @Positive @DefaultValue("180") double recencyHalfLifeDays,
            @DecimalMin("0.0") @DecimalMax("1.0") @DefaultValue("0.5") double classifyMinSimilarity,
            @DecimalMin("0.0") @DecimalMax("1.0") @DefaultValue("0.70") double reviewThreshold) {
    }

    public enum SecurityMode { STANDARD, STRICT }

    /**
     * @param idleTimeout how long the key stays in memory without use before the vault locks itself
     * @param kdf         Argon2id cost for new passphrases (existing users keep the parameters they were created with)
     */
    public record Security(
            @NotNull @DefaultValue("STANDARD") SecurityMode mode,
            @NotNull @DefaultValue("30m") Duration idleTimeout,
            @Valid @NotNull @DefaultValue Kdf kdf) {
    }

    public record Kdf(
            @Min(8) @DefaultValue("65536") int memoryKb,
            @Min(1) @DefaultValue("3") int iterations,
            @Min(1) @DefaultValue("1") int parallelism) {
    }

    /**
     * Opt-in MCP server for Claude Desktop, Cursor and other AI apps. Off by default: memories
     * recalled through MCP become part of that app's conversation (see docs/DESIGN.md §6.1).
     */
    public record Mcp(
            @DefaultValue("false") boolean enabled) {
    }
}
