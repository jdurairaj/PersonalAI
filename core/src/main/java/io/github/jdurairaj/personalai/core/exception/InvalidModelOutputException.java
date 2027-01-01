package io.github.jdurairaj.personalai.core.exception;

/** The model replied, but not in the expected shape. */
public class InvalidModelOutputException extends RuntimeException {

    public InvalidModelOutputException(String message, Throwable cause) {
        super(message, cause);
    }
}
