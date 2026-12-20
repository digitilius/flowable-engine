// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WebhookSigningHeadersFactoryTest {

    private static final byte[] BODY = "{\"eventId\":\"evt-1\"}".getBytes(StandardCharsets.UTF_8);
    private static final String EVENT_ID = "evt-1";

    @Test
    void buildReturnsSignatureAndEventIdHeaders() {
        WebhookHmacSha256Signer signer = signerWithSecret("shared-secret");
        WebhookSigningHeadersFactory factory = new WebhookSigningHeadersFactory(signer);

        Map<String, String> headers = factory.build(BODY, EVENT_ID);

        assertThat(headers)
                .containsOnlyKeys(WebhookHttpHeaderNames.SIGNATURE, WebhookHttpHeaderNames.EVENT_ID);
        assertThat(headers.get(WebhookHttpHeaderNames.EVENT_ID)).isEqualTo(EVENT_ID);
        assertThat(headers.get(WebhookHttpHeaderNames.SIGNATURE)).isEqualTo(signer.sign(BODY));
    }

    private static WebhookHmacSha256Signer signerWithSecret(String secret) {
        EngineWebhookProperties properties = new EngineWebhookProperties(
                "",
                secret,
                new EngineWebhookProperties.Retry(List.of(Duration.ofSeconds(1))),
                new EngineWebhookProperties.Retention(Duration.ofDays(7)),
                new EngineWebhookProperties.Sender(Duration.ofSeconds(1), Duration.ofSeconds(10)));
        return new WebhookHmacSha256Signer(properties);
    }
}