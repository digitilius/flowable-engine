// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:webhookPayloadSerializer;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@TestPropertySource(properties = "engine.webhook.secret=serializer-test-secret")
class WebhookEventPayloadSerializerTest {

    private static final Instant OCCURRED_AT = Instant.parse("2026-12-20T11:30:45.123Z");

    @Autowired WebhookEventPayloadSerializer serializer;
    @Autowired WebhookSigningHeadersFactory headersFactory;
    @Autowired WebhookHmacSha256Signer signer;

    @Test
    void serializesPayloadToUtf8JsonWithIso8601OccurredAt() {
        WebhookEventPayload payload = samplePayload();

        byte[] body = serializer.toUtf8JsonBytes(payload);
        String json = new String(body, StandardCharsets.UTF_8);

        assertThat(body).isNotEmpty();
        assertThat(json).contains("\"eventId\":\"evt-sample-1\"");
        assertThat(json).contains("\"eventType\":\"task.created\"");
        assertThat(json).contains("\"occurredAt\":\"2026-12-20T11:30:45.123Z\"");
        assertThat(json).doesNotContain("\"occurredAt\":1");
    }

    @Test
    void includesExplicitNullAssignee() {
        WebhookEventPayload payload = new WebhookEventPayload(
                "evt-unclaimed",
                WebhookEventType.TASK_ASSIGNED,
                "task-1",
                "proc",
                "pi-1",
                "bk",
                "tenant",
                null,
                List.of(),
                List.of(),
                "work",
                OCCURRED_AT);

        String json = new String(serializer.toUtf8JsonBytes(payload), StandardCharsets.UTF_8);

        assertThat(json).contains("\"assignee\":null");
        assertThat(json).doesNotContain("\"assignee\":\"");
    }

    @Test
    void signingUsesExactSerializedBytes() {
        WebhookEventPayload payload = samplePayload();

        byte[] body = serializer.toUtf8JsonBytes(payload);
        Map<String, String> headers = headersFactory.build(body, payload.eventId());

        assertThat(headers.get(WebhookHttpHeaderNames.SIGNATURE)).isEqualTo(signer.sign(body));
    }

    private static WebhookEventPayload samplePayload() {
        return new WebhookEventPayload(
                "evt-sample-1",
                WebhookEventType.TASK_CREATED,
                "task-99",
                "orderFlow",
                "pi-42",
                "order-7",
                "tenant-a",
                "alice",
                List.of("bob"),
                List.of("tenant-a:editor"),
                "review",
                OCCURRED_AT);
    }
}