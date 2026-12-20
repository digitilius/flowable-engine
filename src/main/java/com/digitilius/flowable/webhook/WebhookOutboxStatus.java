// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

/** Delivery state of a row in {@code ENGINE_WEBHOOK_OUTBOX}. */
public enum WebhookOutboxStatus {
    PENDING,
    DELIVERED,
    EXHAUSTED;

    /** Stable value stored in the database. */
    public String dbValue() {
        return name();
    }

    public static WebhookOutboxStatus fromDbValue(String value) {
        return valueOf(value);
    }
}