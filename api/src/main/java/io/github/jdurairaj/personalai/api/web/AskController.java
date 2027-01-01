package io.github.jdurairaj.personalai.api.web;

import io.github.jdurairaj.personalai.api.config.PersonalAiProperties;
import io.github.jdurairaj.personalai.api.dto.AskResponse;
import io.github.jdurairaj.personalai.core.service.AskService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Natural-language answers from the user's memories, written by the local chat model. */
@RestController
@RequestMapping("/api")
public class AskController {

    private final AskService ask;
    private final PersonalAiProperties props;

    public AskController(AskService ask, PersonalAiProperties props) {
        this.ask = ask;
        this.props = props;
    }

    @GetMapping("/ask")
    public AskResponse ask(@RequestParam("q") String q,
                           @RequestParam(name = "k", defaultValue = "" + AskService.DEFAULT_K) int k) {
        if (k < 1 || k > AskService.MAX_K) {
            throw new IllegalArgumentException("k must be between 1 and " + AskService.MAX_K);
        }
        return AskResponse.from(q.strip(), ask.ask(props.localUserId(), q, k));
    }
}
