// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.net.http.HttpClient;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WebhookAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    HttpClient webhookHttpClient(EngineWebhookProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.sender().requestTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Bean
    @ConditionalOnMissingBean(WebhookEventSink.class)
    WebhookEventSink outboxWebhookEventSink(
            WebhookEventPayloadSerializer serializer,
            WebhookOutboxRepository repository,
            Clock clock) {
        return new OutboxWebhookEventSink(serializer, repository, clock);
    }
}