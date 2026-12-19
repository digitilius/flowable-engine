// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import com.fasterxml.jackson.annotation.JsonValue;

/** Wire names for outgoing webhook task events (host contract). */
public enum WebhookEventType {
    TASK_CREATED("task.created"),
    TASK_ASSIGNED("task.assigned"),
    TASK_COMPLETED("task.completed");

    private final String wireName;

    WebhookEventType(String wireName) {
        this.wireName = wireName;
    }

    @JsonValue
    public String wireName() {
        return wireName;
    }
}