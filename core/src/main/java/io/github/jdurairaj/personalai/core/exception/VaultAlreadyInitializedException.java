package io.github.jdurairaj.personalai.core.exception;

/** A passphrase is already set. */
public class VaultAlreadyInitializedException extends RuntimeException {

    public VaultAlreadyInitializedException() {
        super("A passphrase is already set.");
    }
}
