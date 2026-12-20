// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable.webhook.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/** Local HTTP server for webhook delivery integration tests. */
public final class WebhookStubHttpServer implements AutoCloseable {

    private final HttpServer server;
    private final Deque<RecordedRequest> recorded = new ArrayDeque<>();
    private final AtomicReference<HandlerMode> mode = new AtomicReference<>(HandlerMode.ok(200));

    public WebhookStubHttpServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", this::handle);
    }

    public void start() {
        server.start();
    }

    public URI baseUrl() {
        int port = server.getAddress().getPort();
        return URI.create("http://127.0.0.1:" + port + "/");
    }

    public void setFixedStatus(int statusCode) {
        mode.set(HandlerMode.ok(statusCode));
    }

  /** Responds with {@code statuses} in order, then repeats the last code. */
    public void setSequentialStatuses(int... statuses) {
        mode.set(HandlerMode.sequential(statuses));
    }

    public void setHangForever() {
        mode.set(HandlerMode.hang());
    }

    public List<RecordedRequest> drainRecorded() {
        synchronized (recorded) {
            List<RecordedRequest> copy = List.copyOf(recorded);
            recorded.clear();
            return copy;
        }
    }

    public List<RecordedRequest> snapshotRecorded() {
        synchronized (recorded) {
            return List.copyOf(recorded);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        HandlerMode current = mode.get();
        byte[] body = exchange.getRequestBody().readAllBytes();
        Map<String, String> headers = exchange.getRequestHeaders().entrySet().stream()
                .collect(Collectors.toMap(
                        e -> e.getKey().toLowerCase(),
                        e -> String.join(",", e.getValue()),
                        (a, b) -> a + "," + b));
        synchronized (recorded) {
            recorded.addLast(new RecordedRequest(body, headers));
        }
        if (current.hang) {
            try {
                Thread.sleep(Long.MAX_VALUE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        int status = current.nextStatus();
        exchange.sendResponseHeaders(status, -1);
        exchange.close();
    }

    public record RecordedRequest(byte[] body, Map<String, String> headers) {}

    private static final class HandlerMode {
        private final boolean hang;
        private final int[] statuses;
        private int index;

        private HandlerMode(boolean hang, int[] statuses) {
            this.hang = hang;
            this.statuses = statuses;
        }

        static HandlerMode ok(int status) {
            return new HandlerMode(false, new int[] {status});
        }

        static HandlerMode sequential(int... statuses) {
            if (statuses.length == 0) {
                throw new IllegalArgumentException("statuses must not be empty");
            }
            return new HandlerMode(false, statuses);
        }

        static HandlerMode hang() {
            return new HandlerMode(true, new int[] {200});
        }

        int nextStatus() {
            int status = statuses[Math.min(index, statuses.length - 1)];
            if (index < statuses.length - 1) {
                index++;
            }
            return status;
        }
    }
}