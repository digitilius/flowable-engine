// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Removes delivered outbox rows (and their journal entries) older than the configured retention. */
@Component
public class WebhookOutboxCleanup {

    private final EngineWebhookProperties properties;
    private final WebhookOutboxRepository outboxRepository;
    private final WebhookAttemptJournalRepository journalRepository;
    private final Clock clock;

    public WebhookOutboxCleanup(
            EngineWebhookProperties properties,
            WebhookOutboxRepository outboxRepository,
            WebhookAttemptJournalRepository journalRepository,
            Clock clock) {
        this.properties = properties;
        this.outboxRepository = outboxRepository;
        this.journalRepository = journalRepository;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "PT1H", fixedDelayString = "PT1H")
    public void purgeDeliveredScheduled() {
        purgeDelivered();
    }

    /** Deletes {@link WebhookOutboxStatus#DELIVERED} rows older than retention; never touches pending or exhausted. */
    public int purgeDelivered() {
        Instant cutoff = clock.instant().minus(properties.retention().delivered());
        List<String> eventIds = outboxRepository.findDeliveredEventIdsOlderThan(cutoff);
        if (eventIds.isEmpty()) {
            return 0;
        }
        journalRepository.deleteByEventIds(eventIds);
        return outboxRepository.deleteByEventIds(eventIds);
    }
}