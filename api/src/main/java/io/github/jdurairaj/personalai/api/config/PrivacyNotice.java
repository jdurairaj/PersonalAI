package io.github.jdurairaj.personalai.api.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Logs at startup which privacy mode is active and what, if anything, can leave the machine. */
@Component
public class PrivacyNotice {

    private static final Logger log = LoggerFactory.getLogger(PrivacyNotice.class);

    private final PersonalAiProperties props;
    private final Environment env;

    public PrivacyNotice(PersonalAiProperties props, Environment env) {
        this.props = props;
        this.env = env;
    }

    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        if (props.mcp().enabled()) {
            String endpoint = env.getProperty("spring.ai.mcp.server.streamable-http.mcp-endpoint", "/mcp");
            log.warn("PRIVACY: MCP server is ON at {} (opt-in). Memories recalled by a connected AI app become "
                    + "part of that app's conversation and may be processed in its cloud.", endpoint);
        } else {
            log.info("PRIVACY: fully local mode. MCP is off; no memory content leaves this machine.");
        }
    }
}
