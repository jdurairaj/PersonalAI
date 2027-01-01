package io.github.jdurairaj.personalai.core.model;

/** State of a user's encryption key. */
public enum VaultStatus {
    /** No passphrase has been set yet. */
    NOT_INITIALIZED,
    /** Key exists but is not in memory; memories cannot be read or written. */
    LOCKED,
    /** Key is in memory; reads and writes work until lock or idle timeout. */
    UNLOCKED
}
