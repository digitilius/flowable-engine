// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import com.digitilius.flowable.webhook.support.WebhookStubHttpServer;
import com.digitilius.flowable.webhook.support.WebhookStubHttpServer.RecordedRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
            "spring.datasource.url=jdbc:h2:mem:webhookDelivery;DB_CLOSE_DELAY=-1",
            "engine.webhook.sender.poll-interval=PT1H",
            "engine.webhook.retry.delays=1ms,1ms,1ms,1ms,1ms"
        })
@ActiveProfiles("test")
class WebhookDeliveryIntegrationTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="delivery" name="delivery" isExecutable="true">
                <startEvent id="start"/>
                <sequenceFlow id="f1" sourceRef="start" targetRef="work"/>
                <userTask id="work" flowable:candidateGroups="${officeId}:editor"/>
                <sequenceFlow id="f2" sourceRef="work" targetRef="end"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    private static final String SECRET = "delivery-test-secret";
    private static WebhookStubHttpServer stub;
    private static final AtomicReference<String> webhookUrl = new AtomicReference<>();

    @Autowired RepositoryService repositoryService;
    @Autowired RuntimeService runtimeService;
    @Autowired WebhookOutboxRepository outboxRepository;
    @Autowired WebhookAttemptJournalRepository journalRepository;
    @Autowired WebhookDeliverySender deliverySender;
    @Autowired WebhookHmacSha256Signer signer;

    @BeforeAll
    static void startStub() {
        stub = new WebhookStubHttpServer();
        stub.start();
        webhookUrl.set(stub.baseUrl().toString());
    }

    @AfterAll
    static void stopStub() {
        if (stub != null) {
            stub.close();
        }
    }

    @DynamicPropertySource
    static void webhookProperties(DynamicPropertyRegistry registry) {
        registry.add("engine.webhook.url", webhookUrl::get);
        registry.add("engine.webhook.secret", () -> SECRET);
    }

    @BeforeEach
    void deployAndReset() {
        webhookUrl.set(stub.baseUrl().toString());
        stub.drainRecorded();
        repositoryService
                .createDeployment()
                .addString("delivery.bpmn20.xml", BPMN)
                .tenantId("alpha")
                .deploy();
    }

    @Test
    void deliversWithSignatureAndEventIdHeader() {
        stub.setFixedStatus(200);
        String eventId = seedPendingEvent();
        deliverySender.deliverDue();
        assertThat(outboxRepository.findByEventId(eventId))
                .get()
                .extracting(WebhookOutboxEntry::status)
                .isEqualTo(WebhookOutboxStatus.DELIVERED);
        RecordedRequest request = stub.snapshotRecorded().getFirst();
        assertThat(eventIdFromJson(request.body())).isEqualTo(eventId);
        assertThat(request.headers().get(WebhookHttpHeaderNames.EVENT_ID.toLowerCase()))
                .isEqualTo(eventId);
        assertThat(request.headers().get(WebhookHttpHeaderNames.SIGNATURE.toLowerCase()))
                .isEqualTo(signer.sign(request.body(), SECRET));
    }

    @Test
    void retriesWithSameBodyAndEventId() throws InterruptedException {
        stub.setSequentialStatuses(500, 200);
        String eventId = seedPendingEvent();
        deliverySender.deliverDue();
        Thread.sleep(5);
        deliverUntil(eventId, WebhookOutboxStatus.DELIVERED);
        assertThat(outboxRepository.findByEventId(eventId))
                .get()
                .extracting(WebhookOutboxEntry::status)
                .isEqualTo(WebhookOutboxStatus.DELIVERED);
        List<RecordedRequest> requests = stub.snapshotRecorded();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0).body()).isEqualTo(requests.get(1).body());
        assertThat(requests.get(0).headers().get(WebhookHttpHeaderNames.EVENT_ID.toLowerCase()))
                .isEqualTo(eventId);
        assertThat(journalRepository.findByEventId(eventId)).hasSize(2);
    }

    @Test
    void exhaustsAfterSixFailedAttempts() throws InterruptedException {
        stub.setFixedStatus(500);
        String eventId = seedPendingEvent();
        exhaustEvent(eventId);
        assertThat(outboxRepository.findByEventId(eventId))
                .get()
                .extracting(WebhookOutboxEntry::status, WebhookOutboxEntry::attempts)
                .containsExactly(WebhookOutboxStatus.EXHAUSTED, 6);
        assertThat(journalRepository.findByEventId(eventId)).hasSize(6);
    }

    private String seedPendingEvent() {
        runtimeService
                .createProcessInstanceBuilder()
                .processDefinitionKey("delivery")
                .tenantId("alpha")
                .variable("officeId", "alpha")
                .start();
        return outboxRepository
                .findDuePending(Instant.now().plus(Duration.ofDays(1)), 1)
                .getFirst()
                .eventId();
    }

    private void exhaustEvent(String eventId) throws InterruptedException {
        for (int i = 0; i < 20; i++) {
            deliverySender.deliverDue();
            if (outboxRepository
                            .findByEventId(eventId)
                            .orElseThrow()
                            .status()
                    == WebhookOutboxStatus.EXHAUSTED) {
                return;
            }
            Thread.sleep(5);
        }
    }

    private void deliverUntil(String eventId, WebhookOutboxStatus expected) throws InterruptedException {
        for (int i = 0; i < 20; i++) {
            deliverySender.deliverDue();
            if (outboxRepository.findByEventId(eventId).orElseThrow().status() == expected) {
                return;
            }
            Thread.sleep(5);
        }
    }

    private static String eventIdFromJson(byte[] body) {
        Matcher matcher =
                Pattern.compile("\"eventId\"\\s*:\\s*\"([^\"]+)\"").matcher(new String(body, StandardCharsets.UTF_8));
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}