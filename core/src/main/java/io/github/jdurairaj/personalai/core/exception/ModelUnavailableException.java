package io.github.jdurairaj.personalai.core.exception;

/** No chat model is configured, or it can't be reached. */
public class ModelUnavailableException extends RuntimeException {

    public ModelUnavailableException(String message) {
        super(message);
    }
}
