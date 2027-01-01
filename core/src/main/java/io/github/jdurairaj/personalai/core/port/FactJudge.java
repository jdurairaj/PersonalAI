package io.github.jdurairaj.personalai.core.port;

import io.github.jdurairaj.personalai.core.model.Verdict;

/** Asks a language model how one new fact relates to a numbered list of stored memories. */
public interface FactJudge {

    /**
     * @param memory number of the related memory in the prompt (1-based), 0 when there is none
     */
    record Judgement(Verdict verdict, int memory, String reason) {
    }

    /**
     * @throws io.github.jdurairaj.personalai.core.exception.InvalidModelOutputException if the reply can't be parsed
     * @throws io.github.jdurairaj.personalai.core.exception.ModelUnavailableException   if no model is configured
     */
    Judgement judge(String instructions, String prompt);
}
