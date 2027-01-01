package io.github.jdurairaj.personalai.api.web;

import io.github.jdurairaj.personalai.api.config.PersonalAiProperties;
import io.github.jdurairaj.personalai.api.dto.AgentResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Exposes the configured agent persona, so every client shows the same name. */
@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final PersonalAiProperties props;

    public AgentController(PersonalAiProperties props) {
        this.props = props;
    }

    @GetMapping
    public AgentResponse agent() {
        return AgentResponse.from(props.agent());
    }
}
