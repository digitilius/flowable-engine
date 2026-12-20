// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.time.Instant;

/** Selected columns from {@code ENGINE_WEBHOOK_OUTBOX} for delivery and tests. */
public record WebhookOutboxEntry(
        String eventId,
        byte[] payloadUtf8,
        int attempts,
        WebhookOutboxStatus status,
        Instant nextAttemptAt,
        Instant createdAt,
        Instant deliveredAt,
        String lastError) {}