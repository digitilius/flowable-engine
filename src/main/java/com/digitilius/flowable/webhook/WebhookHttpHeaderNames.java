// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

/** HTTP header names for outbound webhook requests. */
public final class WebhookHttpHeaderNames {

    public static final String SIGNATURE = "X-Webhook-Signature";
    public static final String EVENT_ID = "X-Webhook-Event-Id";
    public static final String SIGNATURE_SCHEME_PREFIX = "sha256=";

    private WebhookHttpHeaderNames() {}
}