package io.github.jdurairaj.personalai.api.web;

import io.github.jdurairaj.personalai.api.config.PersonalAiProperties;
import io.github.jdurairaj.personalai.api.dto.PassphraseRequest;
import io.github.jdurairaj.personalai.api.dto.VaultResponse;
import io.github.jdurairaj.personalai.core.model.VaultStatus;
import io.github.jdurairaj.personalai.core.service.VaultService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Passphrase lifecycle. Memories can only be read or written while the vault is unlocked.
 * <pre>
 * GET  /api/vault          status
 * POST /api/vault/setup    first time: set passphrase (min 12 chars), unlocks
 * POST /api/vault/unlock   unlock with passphrase
 * POST /api/vault/lock     lock now (the key is dropped from memory)
 * </pre>
 */
@RestController
@RequestMapping("/api/vault")
public class VaultController {

    private final VaultService vault;
    private final PersonalAiProperties props;

    public VaultController(VaultService vault, PersonalAiProperties props) {
        this.vault = vault;
        this.props = props;
    }

    @GetMapping
    public VaultResponse status() {
        return response(vault.status(props.localUserId()), null);
    }

    @PostMapping("/setup")
    @ResponseStatus(HttpStatus.CREATED)
    public VaultResponse setup(@Valid @RequestBody PassphraseRequest request) {
        int encrypted = vault.initialize(props.localUserId(), request.passphrase().toCharArray());
        return response(VaultStatus.UNLOCKED, encrypted);
    }

    @PostMapping("/unlock")
    public VaultResponse unlock(@Valid @RequestBody PassphraseRequest request) {
        int encrypted = vault.unlock(props.localUserId(), request.passphrase().toCharArray());
        return response(VaultStatus.UNLOCKED, encrypted);
    }

    @PostMapping("/lock")
    public VaultResponse lock() {
        vault.lock(props.localUserId());
        return response(vault.status(props.localUserId()), null);
    }

    private VaultResponse response(VaultStatus status, Integer encrypted) {
        return new VaultResponse(status, props.security().idleTimeout().toMinutes(), encrypted);
    }
}
