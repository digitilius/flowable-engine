// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import org.flowable.common.engine.api.delegate.event.FlowableEntityEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.common.engine.api.delegate.event.FlowableEventType;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Component;

/** Builds webhook payloads from Flowable task events and passes them to the sink. */
@Component
public class TaskWebhookEventDispatcher {

    private final WebhookEventSink sink;
    private final WebhookEventPayloadFactory payloadFactory;

    public TaskWebhookEventDispatcher(WebhookEventSink sink, WebhookEventPayloadFactory payloadFactory) {
        this.sink = sink;
        this.payloadFactory = payloadFactory;
    }

    public void onFlowableEvent(FlowableEvent event) {
        if (!(event instanceof FlowableEntityEvent entityEvent)) {
            return;
        }
        WebhookEventType webhookType = toWebhookType(event.getType());
        if (webhookType == null) {
            return;
        }
        Object entity = entityEvent.getEntity();
        if (!(entity instanceof Task task)) {
            return;
        }
        // Only BPMN user tasks are webhook events; CMMN human tasks and standalone tasks have no process instance.
        if (task.getProcessInstanceId() == null || task.getProcessDefinitionId() == null) {
            return;
        }
        sink.onEvent(payloadFactory.build(webhookType, task));
    }

    private static WebhookEventType toWebhookType(FlowableEventType type) {
        if (FlowableEngineEventType.TASK_CREATED.equals(type)) {
            return WebhookEventType.TASK_CREATED;
        }
        if (FlowableEngineEventType.TASK_ASSIGNED.equals(type)) {
            return WebhookEventType.TASK_ASSIGNED;
        }
        if (FlowableEngineEventType.TASK_COMPLETED.equals(type)) {
            return WebhookEventType.TASK_COMPLETED;
        }
        return null;
    }
}