// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Collects webhook events in integration tests. */
public class RecordingWebhookEventSink implements WebhookEventSink {

    private final List<WebhookEventPayload> events = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void onEvent(WebhookEventPayload payload) {
        events.add(payload);
    }

    public List<WebhookEventPayload> drain() {
        List<WebhookEventPayload> snapshot = List.copyOf(events);
        events.clear();
        return snapshot;
    }

    public int size() {
        return events.size();
    }
}