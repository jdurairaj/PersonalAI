package io.github.jdurairaj.personalai.core.exception;

/** No passphrase set yet. Set one to start storing memories. */
public class VaultNotInitializedException extends RuntimeException {

    public VaultNotInitializedException() {
        super("No passphrase set yet. Set one to start storing memories.");
    }
}
