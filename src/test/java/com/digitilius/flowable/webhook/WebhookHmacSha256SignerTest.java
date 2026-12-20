// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class WebhookHmacSha256SignerTest {

    private static final byte[] RFC4231_DATA = "what do ya want for nothing?".getBytes(StandardCharsets.UTF_8);
    private static final String RFC4231_EXPECTED =
            "sha256=5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843";

    @Test
    void rfc4231TestCase2() {
        WebhookHmacSha256Signer signer = signerWithSecret("unused");
        assertThat(signer.sign(RFC4231_DATA, "Jefe")).isEqualTo(RFC4231_EXPECTED);
    }

    @Test
    void blankExplicitSecretFailsClosed() {
        WebhookHmacSha256Signer signer = signerWithSecret("configured");
        assertThatThrownBy(() -> signer.sign(RFC4231_DATA, ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("engine.webhook.secret");
    }

    @Test
    void configuredBlankSecretFailsClosed() {
        WebhookHmacSha256Signer signer = signerWithSecret("");
        assertThatThrownBy(() -> signer.sign(RFC4231_DATA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("engine.webhook.secret");
    }

    private static WebhookHmacSha256Signer signerWithSecret(String secret) {
        EngineWebhookProperties properties = new EngineWebhookProperties(
                "",
                secret,
                new EngineWebhookProperties.Retry(List.of(Duration.ofSeconds(1))),
                new EngineWebhookProperties.Retention(Duration.ofDays(7)),
                new EngineWebhookProperties.Sender(Duration.ofSeconds(1), Duration.ofSeconds(10)));
        return new WebhookHmacSha256Signer(properties);
    }
}