// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.util.Objects;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/** Serializes {@link WebhookEventPayload} to UTF-8 JSON bytes for delivery and signing. */
@Component
public class WebhookEventPayloadSerializer {

    private final ObjectMapper objectMapper;

    public WebhookEventPayloadSerializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** UTF-8 JSON bytes for delivery; canonical path for #10 body + signing. */
    public byte[] toUtf8JsonBytes(WebhookEventPayload payload) {
        Objects.requireNonNull(payload, "payload");
        try {
            return objectMapper.writeValueAsBytes(payload);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Webhook payload is not serializable to JSON", e);
        }
    }
}