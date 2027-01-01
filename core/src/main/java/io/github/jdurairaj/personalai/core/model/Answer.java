package io.github.jdurairaj.personalai.core.model;

import java.util.List;

/**
 * An answer written from the user's memories.
 *
 * @param text    the answer, with citations such as {@code [1]}
 * @param sources the memories the answer cites, by reference number; empty when nothing was found
 */
public record Answer(String text, List<Source> sources) {

    public Answer {
        sources = List.copyOf(sources);
    }

    /** A cited memory: {@code ref} is the number used in the answer text. */
    public record Source(int ref, Memory memory) {
    }
}
