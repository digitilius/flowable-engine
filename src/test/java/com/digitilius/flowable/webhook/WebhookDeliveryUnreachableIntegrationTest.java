// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(
        properties = {
            "spring.datasource.url=jdbc:h2:mem:webhookDeliveryIo;DB_CLOSE_DELAY=-1",
            "engine.webhook.sender.poll-interval=PT1H",
            "engine.webhook.retry.delays=1ms,1ms,1ms,1ms,1ms"
        })
@ActiveProfiles("test")
@TestPropertySource(
        properties = {
            "engine.webhook.url=http://127.0.0.1:1/",
            "engine.webhook.secret=delivery-test-secret"
        })
class WebhookDeliveryUnreachableIntegrationTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="deliveryIo" name="deliveryIo" isExecutable="true">
                <startEvent id="start"/>
                <sequenceFlow id="f1" sourceRef="start" targetRef="work"/>
                <userTask id="work" flowable:candidateGroups="${officeId}:editor"/>
                <sequenceFlow id="f2" sourceRef="work" targetRef="end"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    @Autowired RepositoryService repositoryService;
    @Autowired RuntimeService runtimeService;
    @Autowired WebhookOutboxRepository outboxRepository;
    @Autowired WebhookAttemptJournalRepository journalRepository;
    @Autowired WebhookDeliverySender deliverySender;

    @BeforeEach
    void deploy() {
        repositoryService
                .createDeployment()
                .addString("deliveryIo.bpmn20.xml", BPMN)
                .tenantId("alpha")
                .deploy();
    }

    @Test
    void ioFailuresEventuallyExhaust() throws InterruptedException {
        runtimeService
                .createProcessInstanceBuilder()
                .processDefinitionKey("deliveryIo")
                .tenantId("alpha")
                .variable("officeId", "alpha")
                .start();
        String eventId = outboxRepository
                .findDuePending(Instant.now().plus(Duration.ofDays(1)), 1)
                .getFirst()
                .eventId();
        for (int i = 0; i < 20; i++) {
            deliverySender.deliverDue();
            if (outboxRepository
                            .findByEventId(eventId)
                            .orElseThrow()
                            .status()
                    == WebhookOutboxStatus.EXHAUSTED) {
                break;
            }
            Thread.sleep(5);
        }
        assertThat(outboxRepository.findByEventId(eventId))
                .get()
                .extracting(WebhookOutboxEntry::status)
                .isEqualTo(WebhookOutboxStatus.EXHAUSTED);
        assertThat(journalRepository.findByEventId(eventId)).hasSize(6);
    }
}