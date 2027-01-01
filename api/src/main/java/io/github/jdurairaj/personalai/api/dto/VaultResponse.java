package io.github.jdurairaj.personalai.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.jdurairaj.personalai.core.model.VaultStatus;

/**
 * @param status              {@code NOT_INITIALIZED}, {@code LOCKED} or {@code UNLOCKED}
 * @param idleTimeoutMinutes  the vault locks itself after this long without use
 * @param encryptedExisting   memories from before encryption that were just encrypted (setup/unlock only)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record VaultResponse(VaultStatus status, long idleTimeoutMinutes, Integer encryptedExisting) {
}
