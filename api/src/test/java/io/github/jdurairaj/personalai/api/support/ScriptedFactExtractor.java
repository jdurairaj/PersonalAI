package io.github.jdurairaj.personalai.api.support;

import io.github.jdurairaj.personalai.core.model.ExtractedFact;
import io.github.jdurairaj.personalai.core.port.FactExtractor;

import java.util.ArrayList;
import java.util.List;

/** Test stand-in for fact extraction: returns set facts and records each call's text. */
public class ScriptedFactExtractor implements FactExtractor {

    private final List<String> texts = new ArrayList<>();
    private List<ExtractedFact> facts = List.of();
    private RuntimeException failure;

    public synchronized void returns(List<ExtractedFact> facts) {
        this.facts = List.copyOf(facts);
    }

    public synchronized void failsWith(RuntimeException failure) {
        this.failure = failure;
    }

    public synchronized List<String> texts() {
        return List.copyOf(texts);
    }

    public synchronized void reset() {
        texts.clear();
        facts = List.of();
        failure = null;
    }

    @Override
    public synchronized List<ExtractedFact> extract(String instructions, String text) {
        texts.add(text);
        if (failure != null) {
            throw failure;
        }
        return facts;
    }
}
