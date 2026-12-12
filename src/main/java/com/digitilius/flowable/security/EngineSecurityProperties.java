// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.security;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Two service REST accounts: the host application and the administrator.
 * Passwords come from environment secrets; there are no defaults, and the service does not start without them.
 */
@Validated
@ConfigurationProperties("engine.security")
public record EngineSecurityProperties(Account app, Account admin) {

    public record Account(@NotBlank String username, @NotBlank String password) {
    }
}
