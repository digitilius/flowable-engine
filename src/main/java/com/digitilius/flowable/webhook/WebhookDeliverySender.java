// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/** Delivers pending outbox rows to the configured webhook URL with retries. */
@Component
public class WebhookDeliverySender {

    private static final int BATCH_SIZE = 10;
    private static final int ERROR_MAX_LEN = 2048;

    private final EngineWebhookProperties properties;
    private final WebhookOutboxRepository outboxRepository;
    private final WebhookAttemptJournalRepository journalRepository;
    private final WebhookSigningHeadersFactory signingHeadersFactory;
    private final HttpClient httpClient;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public WebhookDeliverySender(
            EngineWebhookProperties properties,
            WebhookOutboxRepository outboxRepository,
            WebhookAttemptJournalRepository journalRepository,
            WebhookSigningHeadersFactory signingHeadersFactory,
            HttpClient webhookHttpClient,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.outboxRepository = outboxRepository;
        this.journalRepository = journalRepository;
        this.signingHeadersFactory = signingHeadersFactory;
        this.httpClient = webhookHttpClient;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Scheduled(
            initialDelayString = "${engine.webhook.sender.poll-interval:PT1S}",
            fixedDelayString = "${engine.webhook.sender.poll-interval:PT1S}")
    public synchronized void deliverDue() {
        if (!properties.hasTargetUrl()) {
            return;
        }
        Instant now = clock.instant();
        List<WebhookOutboxEntry> entries = outboxRepository.findDuePending(now, BATCH_SIZE);
        for (WebhookOutboxEntry entry : entries) {
            deliverOne(entry);
        }
    }

    private void deliverOne(WebhookOutboxEntry entry) {
        int attemptNo = entry.attempts() + 1;
        byte[] body = entry.payloadUtf8();
        Instant start = clock.instant();
        Integer httpStatus = null;
        String error = null;
        boolean success = false;
        try {
            if (!StringUtils.hasText(properties.secret())) {
                throw new IllegalStateException("configure engine.webhook.secret");
            }
            Map<String, String> headers = signingHeadersFactory.build(body, entry.eventId());
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(URI.create(properties.url().strip()))
                    .timeout(properties.sender().requestTimeout())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .header("Content-Type", "application/json");
            headers.forEach(requestBuilder::header);
            HttpResponse<Void> response =
                    httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.discarding());
            httpStatus = response.statusCode();
            if (httpStatus >= 200 && httpStatus < 300) {
                success = true;
            } else {
                error = "HTTP " + httpStatus;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = truncate(messageOf(e));
        } catch (IOException e) {
            error = truncate(messageOf(e));
        } catch (RuntimeException e) {
            error = truncate(messageOf(e));
        }
        Instant end = clock.instant();
        long durationMs = Duration.between(start, end).toMillis();
        // The journal row and the outbox update commit together: after a crash between them the same attempt
        // number is simply tried again instead of colliding with a half-written journal row.
        final boolean delivered = success;
        final Integer status = httpStatus;
        final String errorText = error;
        transactionTemplate.executeWithoutResult(tx -> {
            journalRepository.insert(entry.eventId(), attemptNo, end, status, errorText, durationMs);
            if (delivered) {
                outboxRepository.markDelivered(entry.eventId(), end);
                return;
            }
            List<Duration> delays = properties.retry().delays();
            if (attemptNo <= delays.size()) {
                Instant next = end.plus(delays.get(attemptNo - 1));
                outboxRepository.recordFailedAttempt(
                        entry.eventId(), attemptNo, next, errorText, WebhookOutboxStatus.PENDING);
            } else {
                outboxRepository.recordFailedAttempt(
                        entry.eventId(), attemptNo, end, errorText, WebhookOutboxStatus.EXHAUSTED);
            }
        });
    }

    private static String messageOf(Throwable t) {
        String message = t.getMessage();
        return message != null ? message : t.getClass().getSimpleName();
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        if (value.length() <= ERROR_MAX_LEN) {
            return value;
        }
        return value.substring(0, ERROR_MAX_LEN);
    }
}