package io.personalai.api.web;

import io.personalai.core.exception.InvalidModelOutputException;
import io.personalai.core.exception.InvalidPassphraseException;
import io.personalai.core.exception.MemoryNotFoundException;
import io.personalai.core.exception.ModelUnavailableException;
import io.personalai.core.exception.ReviewConflictException;
import io.personalai.core.exception.VaultAlreadyInitializedException;
import io.personalai.core.exception.VaultLockedException;
import io.personalai.core.exception.VaultNotInitializedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

/** Maps domain and infrastructure errors to RFC 9457 problem responses. */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", e.getMessage());
    }

    /** 423: the store exists but the key is not in memory. */
    @ExceptionHandler(MemoryNotFoundException.class)
    ProblemDetail notFound(MemoryNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Memory not found", e.getMessage());
    }

    @ExceptionHandler(ReviewConflictException.class)
    ProblemDetail reviewConflict(ReviewConflictException e) {
        return problem(HttpStatus.CONFLICT, "Review conflict", e.getMessage());
    }

    @ExceptionHandler(VaultLockedException.class)
    ProblemDetail locked(VaultLockedException e) {
        return problem(HttpStatus.LOCKED, "Vault locked",
                e.getMessage() + " POST /api/vault/unlock {\"passphrase\": \"...\"}");
    }

    /** 409: no passphrase has been set yet, so nothing can be encrypted. */
    @ExceptionHandler(VaultNotInitializedException.class)
    ProblemDetail notInitialized(VaultNotInitializedException e) {
        return problem(HttpStatus.CONFLICT, "Vault not set up",
                e.getMessage() + " POST /api/vault/setup {\"passphrase\": \"at least 12 characters\"}");
    }

    @ExceptionHandler(VaultAlreadyInitializedException.class)
    ProblemDetail alreadyInitialized(VaultAlreadyInitializedException e) {
        return problem(HttpStatus.CONFLICT, "Vault already set up", e.getMessage() + " Use /api/vault/unlock.");
    }

    @ExceptionHandler(InvalidPassphraseException.class)
    ProblemDetail wrongPassphrase(InvalidPassphraseException e) {
        log.warn("Vault unlock failed: wrong passphrase");
        return problem(HttpStatus.UNAUTHORIZED, "Unlock failed", e.getMessage());
    }

    /** The model provider (Ollama by default) could not be reached. */
    @ExceptionHandler(InvalidModelOutputException.class)
    ProblemDetail invalidModelOutput(InvalidModelOutputException e) {
        log.warn("Model returned unusable output twice: {}", e.getMessage());
        return problem(HttpStatus.BAD_GATEWAY, "Model output invalid",
                "The model didn't return usable facts. Try again, or try a different model.");
    }

    @ExceptionHandler(ModelUnavailableException.class)
    ProblemDetail chatUnavailable(ModelUnavailableException e) {
        log.warn("Chat model unavailable: {}", e.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Model provider unavailable", e.getMessage());
    }

    /** Ollama answered with an error, e.g. the model isn't downloaded. Retrying won't help. */
    @ExceptionHandler(NonTransientAiException.class)
    ProblemDetail modelError(NonTransientAiException e) {
        log.warn("Model provider error: {}", e.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Model provider unavailable",
                "The model provider returned an error: " + e.getMessage()
                        + ". Check PERSONALAI_CHAT_MODEL and that the model is pulled in Ollama.");
    }

    /** Ollama failed in a way that may pass, e.g. overloaded. Spring AI already retried. */
    @ExceptionHandler(TransientAiException.class)
    ProblemDetail modelBusy(TransientAiException e) {
        log.warn("Model provider temporary error: {}", e.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Model provider unavailable",
                "The model provider failed: " + e.getMessage() + ". Try again in a moment.");
    }

    @ExceptionHandler(ResourceAccessException.class)
    ProblemDetail modelUnavailable(ResourceAccessException e) {
        log.warn("Model provider unreachable: {}", e.getMessage());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Model provider unavailable",
                "The embedding model is not reachable. Is Ollama running? Check OLLAMA_BASE_URL.");
    }

    /** Misconfiguration, e.g. embedding dimensions that don't match the database column. */
    @ExceptionHandler(IllegalStateException.class)
    ProblemDetail misconfigured(IllegalStateException e) {
        log.error("Server error", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Server error", e.getMessage());
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        return pd;
    }
}
