package io.github.jdurairaj.personalai.core.model;

/** How a new fact relates to what is already stored. */
public enum Verdict {
    /** Nothing stored is about the same subject. */
    NEW,
    /** A stored memory already says the same thing. */
    DUPLICATE,
    /** Same subject; the new fact adds detail without making the stored one false. */
    UPDATE,
    /** Same subject; both can't be true now (a new address, a changed schedule). */
    CONTRADICTION
}
