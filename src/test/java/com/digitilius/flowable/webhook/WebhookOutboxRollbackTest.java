// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:webhookOutboxRollback;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class WebhookOutboxRollbackTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="outboxRollback" name="outboxRollback" isExecutable="true">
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
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired WebhookOutboxRepository outboxRepository;

    @BeforeEach
    void deploy() {
        repositoryService
                .createDeployment()
                .addString("outboxRollback.bpmn20.xml", BPMN)
                .tenantId("alpha")
                .deploy();
    }

    @Test
    void outboxInsertRollsBackWithTaskCreation() {
        transactionTemplate.executeWithoutResult(status -> {
            runtimeService
                    .createProcessInstanceBuilder()
                    .processDefinitionKey("outboxRollback")
                    .tenantId("alpha")
                    .variable("officeId", "alpha")
                    .start();
            status.setRollbackOnly();
        });
        assertThat(outboxRepository.countByStatus(WebhookOutboxStatus.PENDING)).isZero();
    }
}