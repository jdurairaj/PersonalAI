package io.github.jdurairaj.personalai.core.exception;

/** Memories are locked. Unlock with your passphrase first. */
public class VaultLockedException extends RuntimeException {

    public VaultLockedException() {
        super("Memories are locked. Unlock with your passphrase first.");
    }
}
