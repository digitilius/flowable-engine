// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class WebhookOutboxRepository {

    private static final int ERROR_MAX_LEN = 2048;

    private final JdbcClient jdbc;

    public WebhookOutboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insertPending(WebhookEventPayload payload, byte[] payloadJsonUtf8, Instant now) {
        jdbc.sql(
                        """
                        INSERT INTO ENGINE_WEBHOOK_OUTBOX
                          (event_id, event_type, task_id, tenant_id, payload, status, attempts,
                           next_attempt_at, created_at)
                        VALUES
                          (:eventId, :eventType, :taskId, :tenantId, :payload, :status, 0,
                           :nextAttemptAt, :createdAt)
                        """)
                .param("eventId", payload.eventId())
                .param("eventType", payload.eventType().wireName())
                .param("taskId", payload.taskId())
                .param("tenantId", payload.tenantId())
                .param("payload", new String(payloadJsonUtf8, StandardCharsets.UTF_8))
                .param("status", WebhookOutboxStatus.PENDING.dbValue())
                .param("nextAttemptAt", toUtcOffset(now))
                .param("createdAt", toUtcOffset(now))
                .update();
    }

    public List<WebhookOutboxEntry> findDuePending(Instant now, int limit) {
        return jdbc.sql(
                        """
                        SELECT event_id, payload, attempts, status, next_attempt_at, created_at,
                               delivered_at, last_error
                        FROM ENGINE_WEBHOOK_OUTBOX
                        WHERE status = :status AND next_attempt_at <= :now
                        ORDER BY created_at ASC
                        LIMIT :limit
                        """)
                .param("status", WebhookOutboxStatus.PENDING.dbValue())
                .param("now", toUtcOffset(now))
                .param("limit", limit)
                .query(this::mapEntry)
                .list();
    }

    public void markDelivered(String eventId, Instant deliveredAt) {
        jdbc.sql(
                        """
                        UPDATE ENGINE_WEBHOOK_OUTBOX
                        SET status = :status, delivered_at = :deliveredAt
                        WHERE event_id = :eventId
                        """)
                .param("status", WebhookOutboxStatus.DELIVERED.dbValue())
                .param("deliveredAt", toUtcOffset(deliveredAt))
                .param("eventId", eventId)
                .update();
    }

    public void recordFailedAttempt(
            String eventId,
            int newAttempts,
            Instant nextAttemptAt,
            String lastError,
            WebhookOutboxStatus newStatus) {
        if (newStatus == WebhookOutboxStatus.PENDING) {
            jdbc.sql(
                            """
                            UPDATE ENGINE_WEBHOOK_OUTBOX
                            SET attempts = :attempts, next_attempt_at = :nextAttemptAt,
                                last_error = :lastError, status = :status
                            WHERE event_id = :eventId
                            """)
                    .param("attempts", newAttempts)
                    .param("nextAttemptAt", toUtcOffset(nextAttemptAt))
                    .param("lastError", truncate(lastError, ERROR_MAX_LEN))
                    .param("status", newStatus.dbValue())
                    .param("eventId", eventId)
                    .update();
        } else {
            jdbc.sql(
                            """
                            UPDATE ENGINE_WEBHOOK_OUTBOX
                            SET attempts = :attempts, last_error = :lastError, status = :status
                            WHERE event_id = :eventId
                            """)
                    .param("attempts", newAttempts)
                    .param("lastError", truncate(lastError, ERROR_MAX_LEN))
                    .param("status", newStatus.dbValue())
                    .param("eventId", eventId)
                    .update();
        }
    }

    public List<String> findDeliveredEventIdsOlderThan(Instant cutoff) {
        return jdbc.sql(
                        """
                        SELECT event_id FROM ENGINE_WEBHOOK_OUTBOX
                        WHERE status = :status AND delivered_at < :cutoff
                        """)
                .param("status", WebhookOutboxStatus.DELIVERED.dbValue())
                .param("cutoff", toUtcOffset(cutoff))
                .query((rs, rowNum) -> rs.getString("event_id"))
                .list();
    }

    public int deleteByEventIds(Collection<String> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return 0;
        }
        return jdbc.sql("DELETE FROM ENGINE_WEBHOOK_OUTBOX WHERE event_id IN (:eventIds)")
                .param("eventIds", eventIds)
                .update();
    }

    public Optional<WebhookOutboxEntry> findByEventId(String eventId) {
        return jdbc.sql(
                        """
                        SELECT event_id, payload, attempts, status, next_attempt_at, created_at,
                               delivered_at, last_error
                        FROM ENGINE_WEBHOOK_OUTBOX
                        WHERE event_id = :eventId
                        """)
                .param("eventId", eventId)
                .query(this::mapEntry)
                .optional();
    }

    public int countByStatus(WebhookOutboxStatus status) {
        Integer count = jdbc.sql(
                        "SELECT COUNT(*) FROM ENGINE_WEBHOOK_OUTBOX WHERE status = :status")
                .param("status", status.dbValue())
                .query(Integer.class)
                .single();
        return count != null ? count : 0;
    }

    private WebhookOutboxEntry mapEntry(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        String payload = rs.getString("payload");
        byte[] payloadUtf8 = payload != null ? payload.getBytes(StandardCharsets.UTF_8) : new byte[0];
        OffsetDateTime deliveredAt = rs.getObject("delivered_at", OffsetDateTime.class);
        return new WebhookOutboxEntry(
                rs.getString("event_id"),
                payloadUtf8,
                rs.getInt("attempts"),
                WebhookOutboxStatus.fromDbValue(rs.getString("status")),
                rs.getObject("next_attempt_at", OffsetDateTime.class).toInstant(),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                deliveredAt != null ? deliveredAt.toInstant() : null,
                rs.getString("last_error"));
    }

    private static OffsetDateTime toUtcOffset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        if (value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}