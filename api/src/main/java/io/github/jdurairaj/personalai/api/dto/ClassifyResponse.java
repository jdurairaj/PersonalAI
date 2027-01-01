package io.github.jdurairaj.personalai.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.jdurairaj.personalai.core.model.ClassifiedFact;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Response of {@code POST /api/classify}: each fact found in the text with its verdict. Nothing is stored. */
public record ClassifyResponse(List<Item> facts) {

    /** @param related the stored memory it duplicates, updates or contradicts; omitted for {@code NEW} */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(ExtractResponse.Fact fact, String verdict, Related related, String reason) {
    }

    public record Related(UUID id, String content, Instant createdAt) {
    }

    public static ClassifyResponse from(List<ClassifiedFact> classified) {
        return new ClassifyResponse(classified.stream().map(c -> new Item(
                new ExtractResponse.Fact(c.fact().text(), c.fact().type().code(), c.fact().confidence()),
                c.verdict().name(),
                c.related() == null ? null
                        : new Related(c.related().id(), c.related().content(), c.related().createdAt()),
                c.reason())).toList());
    }
}
