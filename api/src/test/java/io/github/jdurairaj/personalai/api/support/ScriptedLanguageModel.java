package io.github.jdurairaj.personalai.api.support;

import io.github.jdurairaj.personalai.core.port.LanguageModel;

import java.util.ArrayList;
import java.util.List;

/** Test stand-in for the chat model: returns a set reply and records every prompt it receives. */
public class ScriptedLanguageModel implements LanguageModel {

    private final List<String> userPrompts = new ArrayList<>();
    private volatile String reply = "";

    public void reply(String reply) {
        this.reply = reply;
    }

    public List<String> userPrompts() {
        return List.copyOf(userPrompts);
    }

    public synchronized void reset() {
        userPrompts.clear();
        reply = "";
    }

    @Override
    public synchronized String generate(String systemPrompt, String userPrompt) {
        userPrompts.add(userPrompt);
        return reply;
    }
}
