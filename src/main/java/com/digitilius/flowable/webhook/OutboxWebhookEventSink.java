// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Persists webhook events to the transactional outbox in the same database transaction as Flowable. */
public class OutboxWebhookEventSink implements WebhookEventSink {

    private static final Logger log = LoggerFactory.getLogger(OutboxWebhookEventSink.class);

    private final WebhookEventPayloadSerializer serializer;
    private final WebhookOutboxRepository repository;
    private final Clock clock;

    public OutboxWebhookEventSink(
            WebhookEventPayloadSerializer serializer, WebhookOutboxRepository repository, Clock clock) {
        this.serializer = serializer;
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    public void onEvent(WebhookEventPayload payload) {
        byte[] json = serializer.toUtf8JsonBytes(payload);
        repository.insertPending(payload, json, clock.instant());
        if (log.isDebugEnabled()) {
            log.debug(
                    "Task webhook event {} ({}) taskId={}",
                    payload.eventId(),
                    payload.eventType(),
                    payload.taskId());
        }
    }
}