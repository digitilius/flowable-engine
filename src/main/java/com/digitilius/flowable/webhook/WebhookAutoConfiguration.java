// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebhookAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(WebhookEventSink.class)
    WebhookEventSink loggingWebhookEventSink() {
        return new LoggingWebhookEventSink();
    }
}