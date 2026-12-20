// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Builds HTTP headers for an outbound webhook POST. */
@Component
public class WebhookSigningHeadersFactory {

    private final WebhookHmacSha256Signer signer;

    public WebhookSigningHeadersFactory(WebhookHmacSha256Signer signer) {
        this.signer = signer;
    }

    /**
     * Headers for an outbound webhook POST.
     * {@code body} must be the exact octets sent as the entity body (no re-serialization).
     */
    public Map<String, String> build(byte[] body, String eventId) {
        Objects.requireNonNull(body, "body");
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be null or blank");
        }
        return Map.of(
                WebhookHttpHeaderNames.SIGNATURE, signer.sign(body),
                WebhookHttpHeaderNames.EVENT_ID, eventId);
    }
}