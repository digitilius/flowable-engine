// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.security;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Две служебные учётные записи REST: приложение-хозяин и администратор.
 * Пароли берутся из секретов окружения; значений по умолчанию нет — без них сервис не стартует.
 */
@Validated
@ConfigurationProperties("engine.security")
public record EngineSecurityProperties(Account app, Account admin) {

    public record Account(@NotBlank String username, @NotBlank String password) {
    }
}
