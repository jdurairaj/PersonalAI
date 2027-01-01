package io.github.jdurairaj.personalai.api.web;

import io.github.jdurairaj.personalai.api.config.PersonalAiProperties;
import io.github.jdurairaj.personalai.api.dto.MemoryListResponse;
import io.github.jdurairaj.personalai.api.dto.MemoryResponse;
import io.github.jdurairaj.personalai.api.dto.RecallResponse;
import io.github.jdurairaj.personalai.api.dto.RememberRequest;
import io.github.jdurairaj.personalai.core.model.Memory;
import io.github.jdurairaj.personalai.core.model.MemoryType;
import io.github.jdurairaj.personalai.core.service.MemoryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api")
public class MemoryController {

    private final MemoryService memories;
    private final PersonalAiProperties props;

    public MemoryController(MemoryService memories, PersonalAiProperties props) {
        this.memories = memories;
        this.props = props;
    }

    @PostMapping("/memories")
    public ResponseEntity<MemoryResponse> remember(@Valid @RequestBody RememberRequest request) {
        MemoryType type = request.type() == null ? null : MemoryType.fromCode(request.type());
        Memory saved = memories.remember(props.localUserId(), request.text(), type, request.tags());
        return ResponseEntity.created(URI.create("/api/memories/" + saved.id()))
                .body(MemoryResponse.from(saved));
    }

    @GetMapping("/recall")
    public RecallResponse recall(
            @RequestParam("q") @NotBlank @Size(max = 2000) String query,
            @RequestParam(value = "k", required = false) @Min(1) @Max(50) Integer k) {
        int topK = k == null ? props.memory().recallTopK() : k;
        List<MemoryResponse> results = memories.recall(props.localUserId(), query, topK).stream()
                .map(MemoryResponse::from)
                .toList();
        return new RecallResponse(query, results);
    }

    @GetMapping("/memories")
    public MemoryListResponse list(
            @RequestParam(value = "type", required = false) String type,
            @RequestParam(value = "tag", required = false) @Size(max = 100) String tag,
            @RequestParam(value = "limit", required = false) @Min(1) @Max(50) Integer limit) {
        MemoryType memoryType = type == null || type.isBlank() ? null : MemoryType.fromCode(type);
        int max = limit == null ? 20 : limit;
        return new MemoryListResponse(memories.list(props.localUserId(), memoryType, tag, max).stream()
                .map(MemoryResponse::from)
                .toList());
    }
}
