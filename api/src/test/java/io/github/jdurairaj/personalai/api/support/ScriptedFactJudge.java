package io.github.jdurairaj.personalai.api.support;

import io.github.jdurairaj.personalai.core.port.FactJudge;

import java.util.ArrayList;
import java.util.List;

/** Test stand-in for the fact judge: returns a set judgement and records every prompt. */
public class ScriptedFactJudge implements FactJudge {

    private final List<String> prompts = new ArrayList<>();
    private Judgement judgement;
    private RuntimeException failure;

    public synchronized void returns(Judgement judgement) {
        this.judgement = judgement;
    }

    public synchronized void failsWith(RuntimeException failure) {
        this.failure = failure;
    }

    public synchronized List<String> prompts() {
        return List.copyOf(prompts);
    }

    public synchronized void reset() {
        prompts.clear();
        judgement = null;
        failure = null;
    }

    @Override
    public synchronized Judgement judge(String instructions, String prompt) {
        prompts.add(prompt);
        if (failure != null) {
            throw failure;
        }
        if (judgement == null) {
            throw new IllegalStateException("ScriptedFactJudge called without a scripted judgement");
        }
        return judgement;
    }
}
