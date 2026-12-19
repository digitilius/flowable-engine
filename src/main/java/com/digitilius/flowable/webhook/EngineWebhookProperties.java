// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Outgoing webhook to the host application: target URL, HMAC secret, retry backoff and retention of
 * delivered events. Delivery logic is implemented in later issues; with no URL configured the engine
 * starts normally and nothing is sent.
 */
@Validated
@ConfigurationProperties("engine.webhook")
public record EngineWebhookProperties(
        String url, String secret, @NotNull @Valid Retry retry, @NotNull @Valid Retention retention) {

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

    /** How long successfully delivered webhook events are kept before cleanup (see issue #10). */
    public record Retention(@NotNull Duration delivered) {}
}