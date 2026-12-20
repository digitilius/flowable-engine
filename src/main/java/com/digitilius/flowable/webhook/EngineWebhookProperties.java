// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Outgoing webhook to the host application: target URL, HMAC secret, retry backoff, retention and
 * background sender settings. Events are always written to the transactional outbox; a blank {@code url}
 * means HTTP delivery is skipped until configured.
 */
@Validated
@ConfigurationProperties("engine.webhook")
public record EngineWebhookProperties(
        String url,
        String secret,
        @NotNull @Valid Retry retry,
        @NotNull @Valid Retention retention,
        @NotNull @Valid Sender sender) {

    /** {@code true} when a non-blank target URL is configured. */
    public boolean hasTargetUrl() {
        return url != null && !url.isBlank();
    }

    /** Retry schedule: one pause before each attempt after the first failure. */
    public record Retry(@NotEmpty List<@NotNull Duration> delays) {

        /** Number of retries after the initial delivery attempt fails. */
        public int retryCount() {
            return delays.size();
        }
    }

    /** How long successfully delivered webhook events are kept before cleanup. */
    public record Retention(@NotNull Duration delivered) {}

    /** Background polling sender for the transactional outbox. */
    public record Sender(
            @NotNull @DefaultValue("PT1S") Duration pollInterval,
            @NotNull @DefaultValue("PT10S") Duration requestTimeout) {}
}