// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

/**
 * Receives task webhook events inside the same database transaction as the task change. A transactional
 * outbox implementation will replace the default bean later.
 */
public interface WebhookEventSink {

    void onEvent(WebhookEventPayload payload);
}