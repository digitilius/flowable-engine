// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** HMAC-SHA256 signing for outbound webhook bodies. */
@Component
public class WebhookHmacSha256Signer {

    private static final String HMAC_SHA256 = "HmacSHA256";

    private final EngineWebhookProperties properties;

    public WebhookHmacSha256Signer(EngineWebhookProperties properties) {
        this.properties = properties;
    }

    /** Signs {@code body} with the configured secret; returns {@code sha256=<hex>}. */
    public String sign(byte[] body) {
        return sign(body, properties.secret());
    }

    /** Signs with an explicit secret (unit tests / RFC vector); same blank-secret rules. */
    public String sign(byte[] body, String secret) {
        Objects.requireNonNull(body, "body");
        requireSigningSecret(secret);
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            byte[] digest = mac.doFinal(body);
            return WebhookHttpHeaderNames.SIGNATURE_SCHEME_PREFIX + HexFormat.of().formatHex(digest);
        } catch (java.security.InvalidKeyException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available for webhook signing", e);
        }
    }

    private static void requireSigningSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "Cannot sign webhook payloads: configure a non-blank engine.webhook.secret");
        }
    }
}