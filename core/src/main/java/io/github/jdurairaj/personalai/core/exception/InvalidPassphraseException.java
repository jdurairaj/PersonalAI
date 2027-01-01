package io.github.jdurairaj.personalai.core.exception;

/** Wrong passphrase. */
public class InvalidPassphraseException extends RuntimeException {

    public InvalidPassphraseException() {
        super("Wrong passphrase.");
    }
}
