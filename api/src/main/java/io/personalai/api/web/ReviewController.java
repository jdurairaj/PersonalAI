package io.personalai.api.web;

import io.personalai.api.config.PersonalAiProperties;
import io.personalai.api.dto.MemoryResponse;
import io.personalai.api.dto.ReviewResponse;
import io.personalai.core.service.MemoryService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The review queue: low-confidence memories wait here, out of recall, until approved or rejected. */
@RestController
@RequestMapping("/api/review")
public class ReviewController {

    private final MemoryService memories;
    private final PersonalAiProperties props;

    public ReviewController(MemoryService memories, PersonalAiProperties props) {
        this.memories = memories;
        this.props = props;
    }

    @GetMapping
    public ReviewResponse pending(@RequestParam(value = "limit", required = false) @Min(1) @Max(50) Integer limit) {
        return ReviewResponse.from(memories.pendingReview(props.localUserId(), limit == null ? 20 : limit));
    }

    /** Makes the memory active; a pending replacement supersedes the memory it replaces. */
    @PostMapping("/{id}/approve")
    public MemoryResponse approve(@PathVariable("id") UUID id) {
        return MemoryResponse.from(memories.approve(props.localUserId(), id));
    }

    @PostMapping("/{id}/reject")
    public MemoryResponse reject(@PathVariable("id") UUID id) {
        return MemoryResponse.from(memories.reject(props.localUserId(), id));
    }
}
