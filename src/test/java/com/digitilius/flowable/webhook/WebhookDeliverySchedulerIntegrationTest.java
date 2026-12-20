// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.digitilius.flowable.webhook.support.WebhookStubHttpServer;
import java.time.Duration;
import java.time.Instant;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:webhookScheduler;DB_CLOSE_DELAY=-1",
            "engine.webhook.sender.poll-interval=PT0.1S",
            "engine.webhook.retry.delays=1ms"
        })
@ActiveProfiles("test")
class WebhookDeliverySchedulerIntegrationTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="scheduler" name="scheduler" isExecutable="true">
                <startEvent id="start"/>
                <sequenceFlow id="f1" sourceRef="start" targetRef="work"/>
                <userTask id="work" flowable:candidateGroups="${officeId}:editor"/>
                <sequenceFlow id="f2" sourceRef="work" targetRef="end"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    private static WebhookStubHttpServer stub;

    @Autowired RepositoryService repositoryService;
    @Autowired RuntimeService runtimeService;
    @Autowired WebhookOutboxRepository outboxRepository;

    @BeforeAll
    static void startStub() {
        stub = new WebhookStubHttpServer();
        stub.setFixedStatus(200);
        stub.start();
    }

    @AfterAll
    static void stopStub() {
        if (stub != null) {
            stub.close();
        }
    }

    @DynamicPropertySource
    static void webhookProperties(DynamicPropertyRegistry registry) {
        registry.add("engine.webhook.url", () -> stub.baseUrl().toString());
        registry.add("engine.webhook.secret", () -> "scheduler-test-secret");
    }

    @BeforeEach
    void deploy() {
        repositoryService
                .createDeployment()
                .addString("scheduler.bpmn20.xml", BPMN)
                .tenantId("alpha")
                .deploy();
    }

    @Test
    void scheduledSenderDeliversWithoutManualTrigger() {
        runtimeService
                .createProcessInstanceBuilder()
                .processDefinitionKey("scheduler")
                .tenantId("alpha")
                .variable("officeId", "alpha")
                .start();
        String eventId = outboxRepository
                .findDuePending(Instant.now().plus(Duration.ofDays(1)), 1)
                .getFirst()
                .eventId();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(outboxRepository.findByEventId(eventId))
                .get()
                .extracting(WebhookOutboxEntry::status)
                .isEqualTo(WebhookOutboxStatus.DELIVERED));
        assertThat(stub.snapshotRecorded()).isNotEmpty();
    }
}