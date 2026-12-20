// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import com.digitilius.flowable.webhook.support.WebhookStubHttpServer;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:webhookBlankUrl;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@TestPropertySource(
        properties = {
            "engine.webhook.sender.poll-interval=PT1H",
        })
class WebhookOutboxBlankUrlTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="blankUrl" name="blankUrl" isExecutable="true">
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
    @Autowired TaskService taskService;
    @Autowired WebhookOutboxRepository outboxRepository;
    @Autowired WebhookDeliverySender deliverySender;

    private WebhookStubHttpServer stub;

    @BeforeEach
    void deploy() {
        stub = new WebhookStubHttpServer();
        stub.start();
        repositoryService
                .createDeployment()
                .addString("blankUrl.bpmn20.xml", BPMN)
                .tenantId("alpha")
                .deploy();
    }

    @AfterEach
    void stopStub() {
        if (stub != null) {
            stub.close();
        }
    }

    @Test
    void eventsStayPendingWhenUrlIsBlank() {
        runtimeService
                .createProcessInstanceBuilder()
                .processDefinitionKey("blankUrl")
                .tenantId("alpha")
                .variable("officeId", "alpha")
                .start();
        assertThat(outboxRepository.countByStatus(WebhookOutboxStatus.PENDING)).isEqualTo(1);

        deliverySender.deliverDue();
        assertThat(outboxRepository.countByStatus(WebhookOutboxStatus.PENDING)).isEqualTo(1);
        assertThat(stub.snapshotRecorded()).isEmpty();

        Task task = taskService.createTaskQuery().taskTenantId("alpha").singleResult();
        taskService.complete(task.getId());
        assertThat(outboxRepository.countByStatus(WebhookOutboxStatus.PENDING)).isEqualTo(2);
    }
}