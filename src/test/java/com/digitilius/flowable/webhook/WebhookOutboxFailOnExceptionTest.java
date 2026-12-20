// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:webhookFailOnException;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class WebhookOutboxFailOnExceptionTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="failSink" name="failSink" isExecutable="true">
                <startEvent id="start"/>
                <sequenceFlow id="f1" sourceRef="start" targetRef="work"/>
                <userTask id="work" flowable:candidateGroups="${officeId}:editor"/>
                <sequenceFlow id="f2" sourceRef="work" targetRef="end"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    @MockitoSpyBean WebhookOutboxRepository outboxRepository;

    @Autowired RepositoryService repositoryService;
    @Autowired RuntimeService runtimeService;
    @Autowired TaskService taskService;

    @BeforeEach
    void deployAndStubInsert() {
        doThrow(new RuntimeException("outbox insert failed"))
                .when(outboxRepository)
                .insertPending(any(), any(), any());
        repositoryService
                .createDeployment()
                .addString("failSink.bpmn20.xml", BPMN)
                .tenantId("alpha")
                .deploy();
    }

    @Test
    void sinkFailureRollsBackTaskCreation() {
        assertThatThrownBy(() -> runtimeService
                        .createProcessInstanceBuilder()
                        .processDefinitionKey("failSink")
                        .tenantId("alpha")
                        .variable("officeId", "alpha")
                        .start())
                .isNotNull();
        assertThat(taskService.createTaskQuery().count()).isZero();
        assertThat(outboxRepository.countByStatus(WebhookOutboxStatus.PENDING)).isZero();
    }
}