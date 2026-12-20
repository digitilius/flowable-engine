// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.support;

import tools.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** JDK stub host for {@code StubHostEndToEndTest}: {@code /webhook}, HMAC, tenant logs, retry modes. */
public final class StubHostHttpServer implements AutoCloseable {

    private static final String WEBHOOK_PATH = "/webhook";
    private static final String HMAC_SHA256 = "HmacSHA256";
    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final String secret;
    private final ConcurrentHashMap<String, EventState> events = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<RecordedWebhook> byTenant = new CopyOnWriteArrayList<>();
    private final AtomicInteger rejectedRequests = new AtomicInteger();
    private final AtomicInteger serviceUnavailableRemaining = new AtomicInteger();
    private final AtomicBoolean lostAckNext = new AtomicBoolean();

    public StubHostHttpServer(String hmacSecret) {
        this.secret = hmacSecret;
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext(WEBHOOK_PATH, this::handleWebhook);
    }

    public void start() {
        server.start();
    }

    public URI webhookUrl() {
        int port = server.getAddress().getPort();
        return URI.create("http://127.0.0.1:" + port + WEBHOOK_PATH);
    }

    public void reset() {
        events.clear();
        byTenant.clear();
        serviceUnavailableRemaining.set(0);
        lostAckNext.set(false);
    }

    public void setServiceUnavailableForNext(int count) {
        if (count < 0 || count > 3) {
            throw new IllegalArgumentException("count must be 0..3");
        }
        serviceUnavailableRemaining.set(count);
    }

    public void setNextLostAck() {
        lostAckNext.set(true);
    }

    public int rejectedRequestCount() {
        return rejectedRequests.get();
    }

    public List<RecordedWebhook> processedForTenant(String tenantId) {
        return byTenant.stream().filter(w -> tenantId.equals(w.tenantId())).toList();
    }

    public int httpRequestCountForEventId(String eventId) {
        EventState state = events.get(eventId);
        return state == null ? 0 : state.httpHits;
    }

    public int duplicateCount(String eventId) {
        EventState state = events.get(eventId);
        return state == null ? 0 : state.duplicateDeliveries;
    }

    public List<byte[]> rawBodiesForEventId(String eventId) {
        EventState state = events.get(eventId);
        return state == null ? List.of() : List.copyOf(state.rawBodies);
    }

    public List<Integer> statusCodesForEventId(String eventId) {
        EventState state = events.get(eventId);
        return state == null ? List.of() : List.copyOf(state.statusCodes);
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handleWebhook(HttpExchange exchange) throws IOException {
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
            return;
        }
        byte[] body = exchange.getRequestBody().readAllBytes();
        Map<String, String> headers = exchange.getRequestHeaders().entrySet().stream()
                .collect(Collectors.toMap(
                        e -> e.getKey().toLowerCase(),
                        e -> String.join(",", e.getValue()),
                        (a, b) -> a + "," + b));
        int status = evaluate(body, headers);
        exchange.sendResponseHeaders(status, -1);
        exchange.close();
    }

    /** Returns HTTP status for this delivery attempt; updates per-event observability. */
    private int evaluate(byte[] body, Map<String, String> headers) {
        String signature = headers.get("x-webhook-signature");
        String headerEventId = headers.get("x-webhook-event-id");
        if (signature == null || headerEventId == null || signature.isBlank() || headerEventId.isBlank()) {
            rejectedRequests.incrementAndGet();
            return 401;
        }
        ParsedWebhook parsed;
        try {
            parsed = parseBody(body);
        } catch (RuntimeException e) {
            rejectedRequests.incrementAndGet();
            return 401;
        }
        if (!headerEventId.equals(parsed.eventId)) {
            rejectedRequests.incrementAndGet();
            return 401;
        }
        String expected = sign(body, secret);
        if (!constantTimeEquals(signature, expected)) {
            rejectedRequests.incrementAndGet();
            return 401;
        }
        return deliver(parsed, body, signature);
    }

    private int deliver(ParsedWebhook parsed, byte[] body, String signature) {
        EventState state = events.computeIfAbsent(parsed.eventId, id -> new EventState());
        int status;
        synchronized (state) {
            state.httpHits++;
            state.rawBodies.add(body.clone());
            if (state.acknowledged) {
                state.duplicateDeliveries++;
                status = 200;
            } else if (state.pendingLostAck) {
                state.duplicateDeliveries++;
                state.acknowledged = true;
                status = 200;
            } else if (lostAckNext.compareAndSet(true, false)) {
                appendTenant(parsed, body, signature);
                state.pendingLostAck = true;
                status = 500;
            } else if (serviceUnavailableRemaining.get() > 0) {
                serviceUnavailableRemaining.decrementAndGet();
                status = 503;
            } else {
                appendTenant(parsed, body, signature);
                state.acknowledged = true;
                status = 200;
            }
            state.statusCodes.add(status);
        }
        return status;
    }

    private void appendTenant(ParsedWebhook parsed, byte[] body, String signature) {
        byTenant.add(new RecordedWebhook(
                parsed.eventId,
                parsed.eventType,
                parsed.tenantId,
                parsed.businessKey,
                parsed.taskId,
                parsed.assignee,
                body.clone(),
                signature));
    }

    private static ParsedWebhook parseBody(byte[] body) {
        try {
            JsonNode root = JSON.readTree(body);
            String eventId = requiredText(root, "eventId");
            String eventType = requiredText(root, "eventType");
            String tenantId = optionalText(root, "tenantId");
            String businessKey = optionalText(root, "businessKey");
            String taskId = requiredText(root, "taskId");
            String assignee = root.has("assignee") && !root.get("assignee").isNull()
                    ? root.get("assignee").asText()
                    : null;
            return new ParsedWebhook(eventId, eventType, tenantId, businessKey, taskId, assignee);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String requiredText(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            throw new IllegalArgumentException("missing " + field);
        }
        return node.asText();
    }

    private static String optionalText(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.asText();
    }

    private static String sign(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            return SIGNATURE_PREFIX + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static final class EventState {
        int httpHits;
        int duplicateDeliveries;
        boolean acknowledged;
        boolean pendingLostAck;
        final List<byte[]> rawBodies = Collections.synchronizedList(new ArrayList<>());
        final List<Integer> statusCodes = Collections.synchronizedList(new ArrayList<>());
    }

    private record ParsedWebhook(
            String eventId,
            String eventType,
            String tenantId,
            String businessKey,
            String taskId,
            String assignee) {}

    public record RecordedWebhook(
            String eventId,
            String eventType,
            String tenantId,
            String businessKey,
            String taskId,
            String assignee,
            byte[] rawBody,
            String signatureHeader) {}
}