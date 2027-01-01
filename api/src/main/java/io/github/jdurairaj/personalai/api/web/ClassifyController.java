package io.github.jdurairaj.personalai.api.web;

import io.github.jdurairaj.personalai.api.config.PersonalAiProperties;
import io.github.jdurairaj.personalai.api.dto.ClassifyResponse;
import io.github.jdurairaj.personalai.api.dto.ExtractRequest;
import io.github.jdurairaj.personalai.core.service.ClassificationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Extracts facts from text and compares each with stored memories. Preview only: nothing is stored. */
@RestController
@RequestMapping("/api")
public class ClassifyController {

    private final ClassificationService classification;
    private final PersonalAiProperties props;

    public ClassifyController(ClassificationService classification, PersonalAiProperties props) {
        this.classification = classification;
        this.props = props;
    }

    @PostMapping("/classify")
    public ClassifyResponse classify(@Valid @RequestBody ExtractRequest request) {
        return ClassifyResponse.from(classification.classifyText(props.localUserId(), request.text()));
    }
}
