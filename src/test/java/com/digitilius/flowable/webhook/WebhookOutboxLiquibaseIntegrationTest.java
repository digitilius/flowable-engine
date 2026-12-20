// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:webhookLiquibase;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class WebhookOutboxLiquibaseIntegrationTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void createsEngineWebhookAndLiquibaseTables() {
        assertThat(tableExists("ENGINE_WEBHOOK_OUTBOX")).isTrue();
        assertThat(tableExists("ENGINE_WEBHOOK_ATTEMPT_JOURNAL")).isTrue();
        assertThat(tableExists("ENGINE_DATABASECHANGELOG")).isTrue();
    }

    private boolean tableExists(String tableName) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE upper(table_name) = ?",
                Integer.class,
                tableName);
        return count != null && count > 0;
    }
}