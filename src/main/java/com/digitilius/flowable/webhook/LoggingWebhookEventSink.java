// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
/** Default sink until the transactional outbox is wired. */
public class LoggingWebhookEventSink implements WebhookEventSink {

    private static final Logger log = LoggerFactory.getLogger(LoggingWebhookEventSink.class);

    @Override
    public void onEvent(WebhookEventPayload payload) {
        if (log.isDebugEnabled()) {
            log.debug(
                    "Task webhook event {} ({}) taskId={}",
                    payload.eventId(),
                    payload.eventType(),
                    payload.taskId());
        }
    }
}