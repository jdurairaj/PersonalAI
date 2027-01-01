package io.github.jdurairaj.personalai.api.dto;

import io.github.jdurairaj.personalai.api.config.PersonalAiProperties;

import java.util.List;

/** Response of {@code GET /api/agent}: the configured assistant persona. */
public record AgentResponse(String name, List<String> wakeWords, String persona, String greeting) {

    public static AgentResponse from(PersonalAiProperties.Agent agent) {
        return new AgentResponse(agent.name(), agent.wakeWords(), agent.persona(), agent.renderedGreeting());
    }
}
