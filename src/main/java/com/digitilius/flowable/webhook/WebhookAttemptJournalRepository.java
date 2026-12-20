// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class WebhookAttemptJournalRepository {

    private static final int ERROR_MAX_LEN = 2048;

    private final JdbcClient jdbc;

    public WebhookAttemptJournalRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(
            String eventId,
            int attemptNo,
            Instant attemptedAt,
            Integer httpStatus,
            String error,
            long durationMs) {
        jdbc.sql(
                        """
                        INSERT INTO ENGINE_WEBHOOK_ATTEMPT_JOURNAL
                          (event_id, attempt_no, attempted_at, http_status, error, duration_ms)
                        VALUES
                          (:eventId, :attemptNo, :attemptedAt, :httpStatus, :error, :durationMs)
                        """)
                .param("eventId", eventId)
                .param("attemptNo", attemptNo)
                .param("attemptedAt", toUtcOffset(attemptedAt))
                .param("httpStatus", httpStatus)
                .param("error", truncate(error, ERROR_MAX_LEN))
                .param("durationMs", durationMs)
                .update();
    }

    public void deleteByEventIds(Collection<String> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return;
        }
        jdbc.sql("DELETE FROM ENGINE_WEBHOOK_ATTEMPT_JOURNAL WHERE event_id IN (:eventIds)")
                .param("eventIds", eventIds)
                .update();
    }

    public List<JournalRow> findByEventId(String eventId) {
        return jdbc.sql(
                        """
                        SELECT attempt_no, attempted_at, http_status, error, duration_ms
                        FROM ENGINE_WEBHOOK_ATTEMPT_JOURNAL
                        WHERE event_id = :eventId
                        ORDER BY attempt_no
                        """)
                .param("eventId", eventId)
                .query((rs, rowNum) -> new JournalRow(
                        rs.getInt("attempt_no"),
                        rs.getObject("attempted_at", OffsetDateTime.class).toInstant(),
                        (Integer) rs.getObject("http_status"),
                        rs.getString("error"),
                        rs.getLong("duration_ms")))
                .list();
    }

    public record JournalRow(int attemptNo, Instant attemptedAt, Integer httpStatus, String error, long durationMs) {}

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