// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.net.URI;
import java.time.Duration;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Validates webhook configuration after binding. Jakarta Bean Validation covers retry delays and retention;
 * this checks an optional target URL when present.
 */
@Component
public class EngineWebhookPropertiesValidator {

    private final EngineWebhookProperties properties;

    public EngineWebhookPropertiesValidator(EngineWebhookProperties properties) {
        this.properties = properties;
        validate();
    }

    private void validate() {
        requirePositive(properties.sender().pollInterval(), "engine.webhook.sender.poll-interval");
        requirePositive(properties.sender().requestTimeout(), "engine.webhook.sender.request-timeout");
        requirePositive(properties.retention().delivered(), "engine.webhook.retention.delivered");
        for (int i = 0; i < properties.retry().delays().size(); i++) {
            requirePositive(properties.retry().delays().get(i), "engine.webhook.retry.delays[" + i + "]");
        }
        if (!StringUtils.hasText(properties.url())) {
            return;
        }
        URI uri;
        try {
            uri = URI.create(properties.url().strip());
        } catch (IllegalArgumentException e) {
            throw invalidUrl("must be a valid HTTP or HTTPS URL");
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
            throw invalidUrl("must use the http or https scheme");
        }
        if (!StringUtils.hasText(uri.getHost())) {
            throw invalidUrl("must include a host");
        }
    }

    private IllegalStateException invalidUrl(String detail) {
        return new IllegalStateException(
                "Invalid engine.webhook.url (" + detail + "): " + properties.url());
    }

    private static void requirePositive(Duration duration, String name) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalStateException(name + " must be a positive duration");
        }
    }
}