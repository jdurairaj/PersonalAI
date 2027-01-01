package io.github.jdurairaj.personalai.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /api/vault/setup} and {@code POST /api/vault/unlock}. Never logged or stored. */
public record PassphraseRequest(@NotBlank @Size(max = 1024) String passphrase) {

    @Override
    public String toString() {
        return "PassphraseRequest[passphrase=***]";
    }
}
