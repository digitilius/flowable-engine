// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEventListener;
import org.flowable.common.engine.api.delegate.event.FlowableEventType;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEventType;
import org.flowable.spring.SpringProcessEngineConfiguration;
import org.flowable.spring.boot.ProcessEngineConfigurationConfigurer;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.stereotype.Component;

/**
 * Registers a global task webhook listener without creating a bean dependency cycle during engine startup.
 */
@Component
public class WebhookProcessEngineConfigurer
        implements ProcessEngineConfigurationConfigurer, ApplicationContextAware {

    private ApplicationContext applicationContext;

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }

    @Override
    public void configure(SpringProcessEngineConfiguration configuration) {
        FlowableEventListener listener = new FlowableEventListener() {
            @Override
            public void onEvent(FlowableEvent event) {
                applicationContext.getBean(TaskWebhookEventDispatcher.class).onFlowableEvent(event);
            }

            @Override
            public boolean isFailOnException() {
                return false;
            }

            @Override
            public boolean isFireOnTransactionLifecycleEvent() {
                return false;
            }

            @Override
            public String getOnTransaction() {
                return null;
            }

            @Override
            public Collection<? extends FlowableEventType> getTypes() {
                return List.of(
                        FlowableEngineEventType.TASK_CREATED,
                        FlowableEngineEventType.TASK_ASSIGNED,
                        FlowableEngineEventType.TASK_COMPLETED);
            }
        };
        var listeners = configuration.getEventListeners();
        if (listeners == null) {
            configuration.setEventListeners(new ArrayList<>(List.of(listener)));
        } else {
            listeners.add(listener);
        }
    }
}