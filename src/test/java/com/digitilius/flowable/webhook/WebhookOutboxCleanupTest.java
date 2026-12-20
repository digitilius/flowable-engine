// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:webhookOutboxCleanup;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(WebhookOutboxCleanupTest.FixedClockConfig.class)
class WebhookOutboxCleanupTest {

    private static final Instant NOW = Instant.parse("2026-06-15T12:00:00Z");

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired WebhookOutboxRepository outboxRepository;
    @Autowired WebhookAttemptJournalRepository journalRepository;
    @Autowired WebhookOutboxCleanup cleanup;
    @Autowired EngineWebhookProperties properties;

    @Test
    void purgesOnlyOldDeliveredRowsAndJournal() {
        String oldId = UUID.randomUUID().toString();
        String freshId = UUID.randomUUID().toString();
        String pendingId = UUID.randomUUID().toString();
        String exhaustedId = UUID.randomUUID().toString();

        Instant oldDelivered = NOW.minus(properties.retention().delivered()).minusSeconds(60);
        Instant freshDelivered = NOW.minusSeconds(60);

        insertDelivered(oldId, oldDelivered);
        insertDelivered(freshId, freshDelivered);
        insertPending(pendingId);
        insertExhausted(exhaustedId);

        journalRepository.insert(oldId, 1, oldDelivered, 200, null, 5);
        journalRepository.insert(freshId, 1, freshDelivered, 200, null, 5);
        journalRepository.insert(exhaustedId, 1, NOW, 500, "fail", 5);

        int deleted = cleanup.purgeDelivered();
        assertThat(deleted).isEqualTo(1);
        assertThat(outboxRepository.findByEventId(oldId)).isEmpty();
        assertThat(outboxRepository.findByEventId(freshId)).isPresent();
        assertThat(outboxRepository.findByEventId(pendingId)).isPresent();
        assertThat(outboxRepository.findByEventId(exhaustedId)).isPresent();
        assertThat(journalRepository.findByEventId(oldId)).isEmpty();
        assertThat(journalRepository.findByEventId(freshId)).hasSize(1);
    }

    private void insertDelivered(String eventId, Instant deliveredAt) {
        insertRow(eventId, WebhookOutboxStatus.DELIVERED, 1, deliveredAt, deliveredAt);
    }

    private void insertPending(String eventId) {
        insertRow(eventId, WebhookOutboxStatus.PENDING, 0, NOW, null);
    }

    private void insertExhausted(String eventId) {
        insertRow(eventId, WebhookOutboxStatus.EXHAUSTED, 6, NOW, null);
    }

    private void insertRow(
            String eventId,
            WebhookOutboxStatus status,
            int attempts,
            Instant nextAttemptAt,
            Instant deliveredAt) {
        WebhookEventPayload payload = new WebhookEventPayload(
                eventId,
                WebhookEventType.TASK_CREATED,
                "task-1",
                "proc",
                "pi-1",
                "bk",
                "tenant",
                null,
                List.of(),
                List.of(),
                "work",
                NOW);
        outboxRepository.insertPending(payload, ("{\"eventId\":\"" + eventId + "\"}").getBytes(), NOW);
        if (status == WebhookOutboxStatus.DELIVERED) {
            outboxRepository.markDelivered(eventId, deliveredAt);
        } else if (status == WebhookOutboxStatus.EXHAUSTED) {
            outboxRepository.recordFailedAttempt(eventId, attempts, nextAttemptAt, "err", status);
        }
    }
}