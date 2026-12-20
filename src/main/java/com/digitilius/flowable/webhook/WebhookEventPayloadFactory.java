// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.engine.TaskService;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Component;

@Component
public class WebhookEventPayloadFactory {

    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final HistoryService historyService;
    private final TaskService taskService;

    public WebhookEventPayloadFactory(
            RepositoryService repositoryService,
            RuntimeService runtimeService,
            HistoryService historyService,
            TaskService taskService) {
        this.repositoryService = repositoryService;
        this.runtimeService = runtimeService;
        this.historyService = historyService;
        this.taskService = taskService;
    }

    public WebhookEventPayload build(WebhookEventType eventType, Task task) {
        String processDefinitionKey = repositoryService
                .getProcessDefinition(task.getProcessDefinitionId())
                .getKey();
        String businessKey = resolveBusinessKey(task.getProcessInstanceId());
        List<String> candidateUsers = new ArrayList<>();
        List<String> candidateGroups = new ArrayList<>();
        for (IdentityLink link : taskService.getIdentityLinksForTask(task.getId())) {
            if (!IdentityLinkType.CANDIDATE.equals(link.getType())) {
                continue;
            }
            if (link.getUserId() != null) {
                candidateUsers.add(link.getUserId());
            }
            if (link.getGroupId() != null) {
                candidateGroups.add(link.getGroupId());
            }
        }
        candidateUsers.sort(String::compareTo);
        candidateGroups.sort(String::compareTo);
        return new WebhookEventPayload(
                UUID.randomUUID().toString(),
                eventType,
                task.getId(),
                processDefinitionKey,
                task.getProcessInstanceId(),
                businessKey,
                task.getTenantId(),
                task.getAssignee(),
                List.copyOf(candidateUsers),
                List.copyOf(candidateGroups),
                task.getTaskDefinitionKey(),
                Instant.now());
    }

    private String resolveBusinessKey(String processInstanceId) {
        ProcessInstance running = runtimeService
                .createProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        if (running != null) {
            return running.getBusinessKey();
        }
        HistoricProcessInstance historic = historyService
                .createHistoricProcessInstanceQuery()
                .processInstanceId(processInstanceId)
                .singleResult();
        return historic != null ? historic.getBusinessKey() : null;
    }
}