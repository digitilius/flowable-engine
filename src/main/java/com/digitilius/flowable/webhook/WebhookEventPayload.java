// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/**
 * Immutable webhook body for a user-task lifecycle event. Serialized to JSON for delivery in a later step.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebhookEventPayload(
        String eventId,
        WebhookEventType eventType,
        String taskId,
        String processDefinitionKey,
        String processInstanceId,
        String businessKey,
        String tenantId,
        @JsonInclude(JsonInclude.Include.ALWAYS) String assignee,
        List<String> candidateUsers,
        List<String> candidateGroups,
        String taskDefinitionKey,
        Instant occurredAt) {}