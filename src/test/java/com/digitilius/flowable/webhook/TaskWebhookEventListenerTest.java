// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:webhookTaskEvents;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(TaskWebhookEventListenerTest.TestWebhookConfig.class)
class TaskWebhookEventListenerTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="webhookTask" name="webhookTask" isExecutable="true">
                <startEvent id="start"/>
                <sequenceFlow id="f1" sourceRef="start" targetRef="work"/>
                <userTask id="work" name="Work"
                          flowable:candidateGroups="${officeId}:editor,${officeId}:reviewer"
                          flowable:candidateUsers="alice,carol"/>
                <sequenceFlow id="f2" sourceRef="work" targetRef="end"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    @TestConfiguration
    static class TestWebhookConfig {

        @Bean
        @Primary
        RecordingWebhookEventSink recordingWebhookEventSink() {
            return new RecordingWebhookEventSink();
        }
    }

    @Autowired RecordingWebhookEventSink recordingSink;
    @Autowired RepositoryService repositoryService;
    @Autowired RuntimeService runtimeService;
    @Autowired TaskService taskService;

    @BeforeEach
    void deployDefinition() {
        recordingSink.drain();
        repositoryService
                .createDeployment()
                .addString("webhookTask.bpmn20.xml", BPMN)
                .tenantId("alpha")
                .deploy();
    }

    @Test
    void userTaskLifecycleEmitsWebhookPayloads() {
        ProcessInstance instance = runtimeService
                .createProcessInstanceBuilder()
                .processDefinitionKey("webhookTask")
                .businessKey("material-42")
                .tenantId("alpha")
                .variable("officeId", "alpha")
                .start();

        Task task = taskService.createTaskQuery().taskTenantId("alpha").singleResult();
        assertThat(task).isNotNull();
        assertThat(task.getTaskDefinitionKey()).isEqualTo("work");

        assertSingleEvent(WebhookEventType.TASK_CREATED, task.getId(), instance, null);

        taskService.claim(task.getId(), "alice");
        assertSingleEvent(WebhookEventType.TASK_ASSIGNED, task.getId(), instance, "alice");

        taskService.setAssignee(task.getId(), "carol");
        assertSingleEvent(WebhookEventType.TASK_ASSIGNED, task.getId(), instance, "carol");

        taskService.setAssignee(task.getId(), null);
        assertSingleEvent(WebhookEventType.TASK_ASSIGNED, task.getId(), instance, null);

        taskService.claim(task.getId(), "carol");
        recordingSink.drain();

        taskService.complete(task.getId());
        assertSingleEvent(WebhookEventType.TASK_COMPLETED, task.getId(), instance, "carol");
    }

  private void assertSingleEvent(
            WebhookEventType expectedType,
            String taskId,
            ProcessInstance instance,
            String expectedAssignee) {
        List<WebhookEventPayload> batch = recordingSink.drain();
        assertThat(batch).hasSize(1);
        WebhookEventPayload payload = batch.getFirst();
        assertThat(payload.eventId()).isNotBlank();
        assertThat(payload.eventType()).isEqualTo(expectedType);
        assertThat(payload.taskId()).isEqualTo(taskId);
        assertThat(payload.processDefinitionKey()).isEqualTo("webhookTask");
        assertThat(payload.processInstanceId()).isEqualTo(instance.getId());
        assertThat(payload.businessKey()).isEqualTo("material-42");
        assertThat(payload.tenantId()).isEqualTo("alpha");
        assertThat(payload.assignee()).isEqualTo(expectedAssignee);
        assertThat(payload.candidateUsers()).containsExactly("alice", "carol");
        assertThat(payload.candidateGroups()).containsExactly("alpha:editor", "alpha:reviewer");
        assertThat(payload.taskDefinitionKey()).isEqualTo("work");
        assertThat(payload.occurredAt()).isNotNull();
        assertThat(payload.eventType().wireName()).isEqualTo(expectedType.wireName());
    }
}