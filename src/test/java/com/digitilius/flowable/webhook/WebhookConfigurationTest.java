// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class WebhookConfigurationTest {

    @Autowired
    EngineWebhookProperties properties;

    @Test
    void startsWithoutWebhookUrl() {
        assertThat(properties.url()).isBlank();
        assertThat(properties.hasTargetUrl()).isFalse();
    }

    @Test
    void defaultRetryScheduleMatchesBrief() {
        assertThat(properties.retry().retryCount()).isEqualTo(5);
        assertThat(properties.retry().delays())
                .containsExactly(
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(30),
                        Duration.ofMinutes(2),
                        Duration.ofMinutes(10));
    }

    @Test
    void defaultDeliveredRetentionIsSevenDays() {
        assertThat(properties.retention().delivered()).isEqualTo(Duration.ofDays(7));
    }

    @Test
    void defaultSenderPollAndTimeout() {
        assertThat(properties.sender().pollInterval()).isEqualTo(Duration.ofSeconds(1));
        assertThat(properties.sender().requestTimeout()).isEqualTo(Duration.ofSeconds(10));
    }

    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    @ActiveProfiles("test")
    @TestPropertySource(
            properties = {
                "engine.webhook.url=https://host.example/api/webhooks/flowable",
                "engine.webhook.secret=dev-only-placeholder",
                "engine.webhook.retry.delays=10s,20s",
                "engine.webhook.retention.delivered=PT12H",
                "engine.webhook.sender.poll-interval=PT2S",
                "engine.webhook.sender.request-timeout=PT15S"
            })
    static class WithOverrides {

        @Autowired
        EngineWebhookProperties properties;

        @Test
        void bindsUrlSecretRetryAndRetention() {
            assertThat(properties.hasTargetUrl()).isTrue();
            assertThat(properties.url()).isEqualTo("https://host.example/api/webhooks/flowable");
            assertThat(properties.secret()).isEqualTo("dev-only-placeholder");
            assertThat(properties.retry().delays())
                    .isEqualTo(List.of(Duration.ofSeconds(10), Duration.ofSeconds(20)));
            assertThat(properties.retention().delivered()).isEqualTo(Duration.ofHours(12));
            assertThat(properties.sender().pollInterval()).isEqualTo(Duration.ofSeconds(2));
            assertThat(properties.sender().requestTimeout()).isEqualTo(Duration.ofSeconds(15));
        }
    }

    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
    @ActiveProfiles("test")
    @TestPropertySource(properties = "ENGINE_WEBHOOK_RETENTION_DELIVERED=P3D")
    static class RetentionFromEnvironmentStyleProperty {

        @Autowired
        EngineWebhookProperties properties;

        @Test
        void bindsIso8601DurationFromConfiguration() {
            assertThat(properties.retention().delivered()).isEqualTo(Duration.ofDays(3));
        }
    }
}