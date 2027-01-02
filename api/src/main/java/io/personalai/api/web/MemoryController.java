package io.personalai.api.web;

import io.personalai.api.config.PersonalAiProperties;
import io.personalai.api.dto.HistoryResponse;
import io.personalai.api.dto.MemoryListResponse;
import io.personalai.api.dto.MemoryResponse;
import io.personalai.api.dto.RecallResponse;
import io.personalai.api.dto.RememberRequest;
import io.personalai.api.dto.SupersedeRequest;
import io.personalai.core.model.Memory;
import io.personalai.core.model.MemoryType;
import io.personalai.core.service.MemoryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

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
        float confidence = request.confidence() == null ? 1.0f : request.confidence();
        Memory saved = memories.remember(props.localUserId(), request.text(), type, request.tags(), confidence);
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

    /** Replaces a current memory with a new version; the old one stays in its history. */
    @PostMapping("/memories/{id}/supersede")
    public ResponseEntity<MemoryResponse> supersede(@PathVariable("id") UUID id,
                                                    @Valid @RequestBody SupersedeRequest request) {
        MemoryType type = request.type() == null ? null : MemoryType.fromCode(request.type());
        float confidence = request.confidence() == null ? 1.0f : request.confidence();
        Memory saved = memories.supersede(props.localUserId(), id, request.text(), type, request.tags(), confidence);
        return ResponseEntity.created(URI.create("/api/memories/" + saved.id()))
                .body(MemoryResponse.from(saved));
    }

    /** Every version of a memory, oldest first. Any version's id works. */
    @GetMapping("/memories/{id}/history")
    public HistoryResponse history(@PathVariable("id") UUID id) {
        return HistoryResponse.from(memories.history(props.localUserId(), id));
    }
}
