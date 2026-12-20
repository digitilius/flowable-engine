// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import com.digitilius.flowable.FlowableEngineApplication;
import com.digitilius.flowable.webhook.support.WebhookStubHttpServer;
import java.nio.file.Path;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

class WebhookOutboxRestartTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="restart" name="restart" isExecutable="true">
                <startEvent id="start"/>
                <sequenceFlow id="f1" sourceRef="start" targetRef="work"/>
                <userTask id="work" flowable:candidateGroups="${officeId}:editor"/>
                <sequenceFlow id="f2" sourceRef="work" targetRef="end"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    @TempDir Path tempDir;

    private WebhookStubHttpServer stub;
    private String jdbcUrl;

    @BeforeEach
    void prepare() {
        jdbcUrl = "jdbc:h2:file:" + tempDir.resolve("webhook-restart") + ";DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE";
        stub = new WebhookStubHttpServer();
        stub.start();
        stub.setFixedStatus(200);
    }

    @AfterEach
    void stopStub() {
        if (stub != null) {
            stub.close();
        }
    }

    @Test
    void pendingOutboxRowSurvivesRestartAndDelivers() {
        String eventId;
        try (ConfigurableApplicationContext ctx = appContext(
                "engine.webhook.sender.poll-interval=PT1H",
                "engine.security.app.password=app-secret",
                "engine.security.admin.password=admin-secret")) {
            RepositoryService repositoryService = ctx.getBean(RepositoryService.class);
            RuntimeService runtimeService = ctx.getBean(RuntimeService.class);
            WebhookOutboxRepository outboxRepository = ctx.getBean(WebhookOutboxRepository.class);
            JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);

            assertThat(tableExists(jdbc, "ENGINE_WEBHOOK_OUTBOX")).isTrue();
            repositoryService
                    .createDeployment()
                    .addString("restart.bpmn20.xml", BPMN)
                    .tenantId("alpha")
                    .deploy();
            runtimeService
                    .createProcessInstanceBuilder()
                    .processDefinitionKey("restart")
                    .tenantId("alpha")
                    .variable("officeId", "alpha")
                    .start();
            eventId = outboxRepository
                    .findDuePending(java.time.Instant.now().plus(java.time.Duration.ofDays(1)), 1)
                    .getFirst()
                    .eventId();
            assertThat(outboxRepository.countByStatus(WebhookOutboxStatus.PENDING)).isEqualTo(1);
        }

        try (ConfigurableApplicationContext ctx = appContext(
                "engine.webhook.url=" + stub.baseUrl(),
                "engine.webhook.secret=restart-test-secret",
                "engine.webhook.sender.poll-interval=PT1H",
                "engine.security.app.password=app-secret",
                "engine.security.admin.password=admin-secret")) {
            JdbcTemplate jdbc = ctx.getBean(JdbcTemplate.class);
            WebhookOutboxRepository outboxRepository = ctx.getBean(WebhookOutboxRepository.class);
            WebhookDeliverySender deliverySender = ctx.getBean(WebhookDeliverySender.class);

            assertThat(tableExists(jdbc, "ENGINE_WEBHOOK_OUTBOX")).isTrue();
            assertThat(outboxRepository.findByEventId(eventId))
                    .get()
                    .extracting(WebhookOutboxEntry::status)
                    .isEqualTo(WebhookOutboxStatus.PENDING);
            deliverySender.deliverDue();
            assertThat(outboxRepository.findByEventId(eventId))
                    .get()
                    .extracting(WebhookOutboxEntry::status)
                    .isEqualTo(WebhookOutboxStatus.DELIVERED);
        }
    }

    private ConfigurableApplicationContext appContext(String... extraProperties) {
        // Command-line style arguments have the highest precedence; default properties would lose to
        // application-test.yml (which sets an in-memory datasource) and to application.yml.
        String[] args = new String[extraProperties.length + 2];
        args[0] = "--spring.datasource.url=" + jdbcUrl;
        args[1] = "--server.port=0";
        for (int i = 0; i < extraProperties.length; i++) {
            args[i + 2] = "--" + extraProperties[i];
        }
        return new SpringApplicationBuilder(FlowableEngineApplication.class).profiles("test").run(args);
    }

    private static boolean tableExists(JdbcTemplate jdbc, String tableName) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE upper(table_name) = ?",
                Integer.class,
                tableName);
        return count != null && count > 0;
    }
}