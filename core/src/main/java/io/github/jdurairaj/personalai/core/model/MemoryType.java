package io.github.jdurairaj.personalai.core.model;

import java.util.Locale;

/** What kind of thing a memory records. */
public enum MemoryType {
    FACT,
    PREFERENCE,
    EVENT,
    NOTE;

    /** Database and API value, e.g. {@code "fact"}. */
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static MemoryType fromCode(String code) {
        return valueOf(code.trim().toUpperCase(Locale.ROOT));
    }
}
