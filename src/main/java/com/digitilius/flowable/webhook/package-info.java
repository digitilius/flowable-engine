// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0

/**
 * Webhooks to the host application (issue #2): configuration ({@link EngineWebhookProperties}),
 * a global task {@link org.flowable.common.engine.api.delegate.event.FlowableEventListener}, payload types,
 * a {@link WebhookEventSink} for transactional persistence (outbox in a later step), HMAC-SHA256
 * signatures, and at-least-once delivery.
 */
package com.digitilius.flowable.webhook;
