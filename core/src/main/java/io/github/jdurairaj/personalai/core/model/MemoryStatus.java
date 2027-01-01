package io.github.jdurairaj.personalai.core.model;

import java.util.Locale;

/** Lifecycle of a memory. Only {@link #ACTIVE} memories are recalled. */
public enum MemoryStatus {
    ACTIVE,
    PENDING_REVIEW,
    SUPERSEDED,
    REJECTED;

    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static MemoryStatus fromCode(String code) {
        return valueOf(code.trim().toUpperCase(Locale.ROOT));
    }
}
