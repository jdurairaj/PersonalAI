package io.github.jdurairaj.personalai.models;

import io.github.jdurairaj.personalai.core.exception.InvalidModelOutputException;
import io.github.jdurairaj.personalai.core.model.Verdict;
import io.github.jdurairaj.personalai.core.port.FactJudge;
import org.springframework.ai.chat.model.ChatModel;

/** Compares a fact with existing memories using a Spring AI {@link ChatModel}; schema-constrained JSON. */
public class SpringAiFactJudge implements FactJudge {

    /** Reply shape. {@code memory} is the number of the related memory, 0 when there is none. */
    record Reply(Verdict verdict, int memory, String reason) {
    }

    private final StructuredChat<Reply> chat;

    public SpringAiFactJudge(ChatModel model, String modelName) {
        this.chat = new StructuredChat<>(model, modelName, Reply.class, 200);
    }

    @Override
    public Judgement judge(String instructions, String prompt) {
        Reply reply = chat.call(instructions, prompt);
        if (reply == null || reply.verdict() == null) {
            throw new InvalidModelOutputException("The model returned no verdict", null);
        }
        return new Judgement(reply.verdict(), reply.memory(), reply.reason() == null ? "" : reply.reason().strip());
    }
}
