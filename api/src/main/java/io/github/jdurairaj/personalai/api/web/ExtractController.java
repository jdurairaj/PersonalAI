package io.github.jdurairaj.personalai.api.web;

import io.github.jdurairaj.personalai.api.dto.ExtractRequest;
import io.github.jdurairaj.personalai.api.dto.ExtractResponse;
import io.github.jdurairaj.personalai.core.service.ExtractionService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Finds durable facts in free text with the local chat model. Preview only: nothing is stored. */
@RestController
@RequestMapping("/api")
public class ExtractController {

    private final ExtractionService extraction;

    public ExtractController(ExtractionService extraction) {
        this.extraction = extraction;
    }

    @PostMapping("/extract")
    public ExtractResponse extract(@Valid @RequestBody ExtractRequest request) {
        return ExtractResponse.from(extraction.extract(request.text()));
    }
}
