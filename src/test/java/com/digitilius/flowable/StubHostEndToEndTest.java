// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.digitilius.flowable.support.StubHostHttpServer;
import com.digitilius.flowable.support.StubHostHttpServer.RecordedWebhook;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Full-engine E2E: boots {@link FlowableEngineApplication} on file H2, drives REST as the host,
 * receives webhooks on {@link StubHostHttpServer}. Datasource and webhook settings are passed only
 * as {@code --key=value} CLI arguments (not {@code SpringApplicationBuilder.properties()}) so
 * {@code application-test.yml} in-memory DB is not used.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StubHostEndToEndTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final Duration POLL = Duration.ofMillis(100);

    private static final String APP = "app", APP_SECRET = "app-secret", ADMIN = "admin", ADMIN_SECRET = "admin-secret";
    private static final String TENANT_A = "alpha", TENANT_B = "beta";
    private static final String BUSINESS_KEY = "e2e-material-1", FAIL_BK = "e2e-fail-1";
    private static final String WEBHOOK_SECRET = "stub-host-e2e-secret";
    private static final String WORKER_ID = "alpha-e2e-worker", FAIL_WORKER_ID = "fail-e2e-worker";
    private static final String TOPIC = "stubHostE2eWorker", TOPIC_FAIL = "hostRestFailWorker";
    private static final String MSG = "continueRequest";
    private static final String GROUP_A = "alpha:managers", GROUP_B = "beta:managers";

    private StubHostHttpServer stub;
    private String jdbcUrl;
    private ConfigurableApplicationContext ctx;
    private EngineHttp http;

    @BeforeAll
    void bootInfrastructure(@TempDir Path tempDir) {
        System.setProperty("java.awt.headless", "true");
        jdbcUrl = "jdbc:h2:file:" + tempDir.resolve("stub-host-e2e") + ";DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE";
        stub = new StubHostHttpServer(WEBHOOK_SECRET);
        stub.start();
        ctx = startEngine();
        http = new EngineHttp(enginePort());
    }

    @AfterAll
    void shutdown() {
        if (ctx != null) {
            ctx.close();
        }
        if (stub != null) {
            stub.close();
        }
    }

    @Test
    void briefAcceptanceEndToEnd() throws Exception {
        // Step 0 — boot
        assertThat(http.code("GET", "/actuator/health", null, null, null)).isEqualTo(200);

        // Step 1 — deploy & start (both tenants)
        byte[] e2eBpmn = bpmn("/bpmn/stub-host-e2e.bpmn20.xml");
        String dA = http.deploy(TENANT_A, e2eBpmn);
        String dB = http.deploy(TENANT_B, e2eBpmn);
        assertThat(http.get("/process-api/repository/deployments/" + dA)).contains("\"tenantId\":\"alpha\"");
        assertThat(http.get("/process-api/repository/deployments/" + dB)).contains("\"tenantId\":\"beta\"");
        assertThat(http.get("/process-api/repository/process-definitions?key=stubHostE2e&tenantId=alpha"))
                .contains("\"tenantId\":\"alpha\"");
        http.deploy(TENANT_A, bpmn("/bpmn/host-rest-fail-worker.bpmn20.xml"));

        String alphaInstId = http.startProcess("stubHostE2e", BUSINESS_KEY, TENANT_A);
        String betaInstId = http.startProcess("stubHostE2e", BUSINESS_KEY, TENANT_B);
        assertThat(alphaInstId).isNotBlank();
        assertThat(betaInstId).isNotBlank();
        assertThat(http.total("/process-api/runtime/process-instances?businessKey=" + BUSINESS_KEY + "&tenantId=alpha"))
                .isEqualTo(1);
        assertThat(http.total("/process-api/runtime/process-instances?businessKey=" + BUSINESS_KEY + "&tenantId=beta"))
                .isEqualTo(1);

        // Step 2 — task.created webhooks
        awaitWebhook(TENANT_A, created(BUSINESS_KEY), w -> {
            assertThat(w.tenantId()).isEqualTo(TENANT_A);
            assertThat(taskDefinitionKeyFrom(w)).isEqualTo("review");
            assertSignature(w);
        });
        awaitWebhook(TENANT_B, created(BUSINESS_KEY), w -> assertSignature(w));

        // Step 3 — task query tenant scoping
        assertThat(http.taskTotal(TENANT_A, GROUP_A)).isEqualTo(1);
        assertThat(http.taskTotal(TENANT_B, GROUP_A)).isZero();
        assertThat(http.taskTotal(TENANT_B, GROUP_B)).isEqualTo(1);
        String alphaTaskId = http.taskId(TENANT_A, GROUP_A);

        // Step 4 — alpha user task lifecycle + assignment webhooks
        assertThat(http.code(
                        "POST",
                        "/process-api/runtime/tasks/" + alphaTaskId,
                        APP,
                        APP_SECRET,
                        "{\"action\":\"claim\",\"assignee\":\"alice\"}"))
                .isEqualTo(200);
        awaitWebhook(TENANT_A, assigned(alphaTaskId, "alice"), w -> {});
        assertThat(http.code(
                        "PUT",
                        "/process-api/runtime/tasks/" + alphaTaskId,
                        APP,
                        APP_SECRET,
                        "{\"assignee\":\"carol\"}"))
                .isEqualTo(200);
        awaitWebhook(TENANT_A, assigned(alphaTaskId, "carol"), w -> {});
        assertThat(http.code(
                        "POST",
                        "/process-api/runtime/tasks/" + alphaTaskId,
                        APP,
                        APP_SECRET,
                        "{\"action\":\"claim\",\"assignee\":null}"))
                .isEqualTo(200);
        awaitWebhook(TENANT_A, assigned(alphaTaskId, null), w -> {});
        assertThat(http.get("/process-api/runtime/tasks/" + alphaTaskId)).contains("\"assignee\":null");
        assertThat(http.code(
                        "POST",
                        "/process-api/runtime/tasks/" + alphaTaskId,
                        APP,
                        APP_SECRET,
                        "{\"action\":\"complete\",\"variables\":[{\"name\":\"outcome\",\"value\":\"approved\"}]}"))
                .isEqualTo(200);
        awaitWebhook(TENANT_A, completed(alphaTaskId), w -> {});

        // Step 5 — external worker (alpha)
        String alphaJob = http.acquire(TOPIC, WORKER_ID);
        assertThat(http.get("/external-job-api/jobs/" + alphaJob)).contains("\"tenantId\":\"alpha\"");
        assertThat(http.code(
                        "POST",
                        "/external-job-api/acquire/jobs/" + alphaJob + "/complete",
                        APP,
                        APP_SECRET,
                        "{\"workerId\":\"" + WORKER_ID + "\"}"))
                .isIn(200, 204);
        await().atMost(TIMEOUT).pollInterval(POLL).untilAsserted(() -> assertThat(http.executionCount(alphaInstId, MSG))
                .isEqualTo(1));

        // Step 6 — message correlation (alpha only)
        assertThat(http.total("/process-api/runtime/process-instances?businessKey=" + BUSINESS_KEY + "&tenantId=alpha"))
                .isEqualTo(1);
        String execAlpha = http.executionId(alphaInstId, MSG);
        assertThat(http.executionCount(betaInstId, MSG)).isZero();
        assertThat(http.code(
                        "PUT",
                        "/process-api/runtime/executions/" + execAlpha,
                        APP,
                        APP_SECRET,
                        "{\"action\":\"messageEventReceived\",\"messageName\":\""
                                + MSG
                                + "\",\"variables\":[]}"))
                .isEqualTo(204);
        assertThat(http.total("/process-api/runtime/process-instances?businessKey=" + BUSINESS_KEY + "&tenantId=alpha"))
                .isZero();
        assertThat(http.total("/process-api/runtime/process-instances?businessKey=" + BUSINESS_KEY + "&tenantId=beta"))
                .isEqualTo(1);

        // Step 7 — dead-letter job (ADMIN); APP denied
        http.startProcess("hostRestFailWorker", FAIL_BK, TENANT_A);
        String failJobId = http.acquire(TOPIC_FAIL, FAIL_WORKER_ID);
        assertThat(http.code(
                        "POST",
                        "/external-job-api/acquire/jobs/" + failJobId + "/fail",
                        APP,
                        APP_SECRET,
                        "{\"workerId\":\""
                                + FAIL_WORKER_ID
                                + "\",\"errorMessage\":\"e2e planned failure\",\"retries\":0}"))
                .isIn(200, 204);
        assertThat(http.code(
                        "GET", "/process-api/management/deadletter-jobs?tenantId=alpha", APP, APP_SECRET, null))
                .isEqualTo(403);
        assertThat(http.get("/process-api/management/deadletter-jobs?tenantId=alpha", ADMIN, ADMIN_SECRET))
                .contains(failJobId);
        assertThat(http.code(
                        "POST",
                        "/process-api/management/deadletter-jobs/" + failJobId,
                        ADMIN,
                        ADMIN_SECRET,
                        "{\"action\":\"move\"}"))
                .isEqualTo(204);
        assertThat(http.code(
                        "POST",
                        "/process-api/management/deadletter-jobs/" + failJobId,
                        APP,
                        APP_SECRET,
                        "{\"action\":\"move\"}"))
                .isEqualTo(403);
        String failAgain = http.acquire(TOPIC_FAIL, FAIL_WORKER_ID);
        assertThat(http.code(
                        "POST",
                        "/external-job-api/acquire/jobs/" + failAgain + "/complete",
                        APP,
                        APP_SECRET,
                        "{\"workerId\":\"" + FAIL_WORKER_ID + "\"}"))
                .isIn(200, 204);
        await().atMost(TIMEOUT).pollInterval(POLL).untilAsserted(() -> assertThat(http.total(
                        "/process-api/runtime/process-instances?businessKey=" + FAIL_BK + "&tenantId=alpha"))
                .isZero());

        // Step 8 — restart (same H2 file)
        ctx.close();
        ctx = startEngine();
        http = new EngineHttp(enginePort());
        assertThat(http.total("/process-api/runtime/process-instances?businessKey=" + BUSINESS_KEY + "&tenantId=alpha"))
                .isZero();
        assertThat(http.total("/process-api/runtime/process-instances?businessKey=" + BUSINESS_KEY + "&tenantId=beta"))
                .isEqualTo(1);
        assertThat(http.taskTotal(TENANT_B, GROUP_B)).isEqualTo(1);
        assertThat(http.get("/process-api/repository/deployments/" + dB)).contains("\"tenantId\":\"beta\"");
        String betaTaskId = http.taskId(TENANT_B, GROUP_B);
        assertThat(http.code(
                        "POST",
                        "/process-api/runtime/tasks/" + betaTaskId,
                        APP,
                        APP_SECRET,
                        "{\"action\":\"complete\",\"variables\":[]}"))
                .isEqualTo(200);
        awaitWebhook(TENANT_B, completedOnBk(BUSINESS_KEY, betaTaskId), w -> {});
        await().atMost(TIMEOUT).pollInterval(POLL).untilAsserted(() -> {
            assertThat(http.total("/process-api/runtime/process-instances?businessKey=" + BUSINESS_KEY + "&tenantId=beta"))
                    .isEqualTo(1);
            assertThat(http.total("/external-job-api/jobs?tenantId=beta&unlocked=true")).isGreaterThanOrEqualTo(1);
        });

        // Step 9 — webhook resilience (503 + lost ack)
        stub.reset();
        int unavailable = 2;
        stub.setServiceUnavailableForNext(unavailable);
        http.startProcess("stubHostE2e", "e2e-material-2", TENANT_A);
        AtomicReference<String> material2Event = new AtomicReference<>();
        await().atMost(TIMEOUT).pollInterval(POLL).untilAsserted(() -> {
            List<RecordedWebhook> rows = stub.processedForTenant(TENANT_A).stream()
                    .filter(w -> "e2e-material-2".equals(w.businessKey()))
                    .filter(w -> "task.created".equals(w.eventType()))
                    .toList();
            assertThat(rows).hasSize(1);
            material2Event.set(rows.getFirst().eventId());
            String id = material2Event.get();
            assertThat(stub.httpRequestCountForEventId(id)).isGreaterThanOrEqualTo(unavailable + 1);
        });
        String ev2 = material2Event.get();
        List<byte[]> bodies2 = stub.rawBodiesForEventId(ev2);
        assertThat(bodies2).hasSizeGreaterThanOrEqualTo(unavailable + 1);
        assertThat(bodies2).allMatch(b -> java.util.Arrays.equals(b, bodies2.getFirst()));
        assertThat(stub.statusCodesForEventId(ev2).stream().filter(c -> c == 503).count())
                .isEqualTo(unavailable);

        stub.setNextLostAck();
        http.startProcess("stubHostE2e", "e2e-material-3", TENANT_B);
        AtomicReference<String> material3Event = new AtomicReference<>();
        await().atMost(TIMEOUT).pollInterval(POLL).untilAsserted(() -> {
            List<RecordedWebhook> rows = stub.processedForTenant(TENANT_B).stream()
                    .filter(w -> "e2e-material-3".equals(w.businessKey()))
                    .toList();
            assertThat(rows).hasSize(1);
            material3Event.set(rows.getFirst().eventId());
            assertThat(stub.duplicateCount(material3Event.get())).isGreaterThanOrEqualTo(1);
        });
        String ev3 = material3Event.get();
        assertThat(stub.statusCodesForEventId(ev3).getFirst()).isEqualTo(500);
        assertThat(stub.statusCodesForEventId(ev3)).contains(200);
        assertThat(stub.processedForTenant(TENANT_B).stream()
                        .filter(w -> ev3.equals(w.eventId()))
                        .count())
                .isEqualTo(1);

        assertThat(stub.rejectedRequestCount()).isZero();
    }

    private ConfigurableApplicationContext startEngine() {
        String[] args = {
            "--spring.datasource.url=" + jdbcUrl,
            "--server.port=0",
            "--engine.webhook.url=" + stub.webhookUrl(),
            "--engine.webhook.secret=" + WEBHOOK_SECRET,
            "--engine.webhook.retry.delays=200ms,200ms,200ms,200ms,200ms",
            "--engine.webhook.sender.poll-interval=PT0.1S",
            "--engine.security.app.password=app-secret",
            "--engine.security.admin.password=admin-secret"
        };
        return new SpringApplicationBuilder(FlowableEngineApplication.class).profiles("test").run(args);
    }

    private int enginePort() {
        return Integer.parseInt(ctx.getEnvironment().getRequiredProperty("local.server.port"));
    }

    private void awaitWebhook(String tenant, Predicate<RecordedWebhook> match, java.util.function.Consumer<RecordedWebhook> body) {
        await().atMost(TIMEOUT).pollInterval(POLL).untilAsserted(() -> {
            var found = stub.processedForTenant(tenant).stream().filter(match).findFirst();
            assertThat(found).isPresent();
            body.accept(found.get());
        });
    }

    private static Predicate<RecordedWebhook> created(String businessKey) {
        return w -> "task.created".equals(w.eventType()) && businessKey.equals(w.businessKey());
    }

    private static Predicate<RecordedWebhook> assigned(String taskId, String assignee) {
        return w -> "task.assigned".equals(w.eventType())
                && taskId.equals(w.taskId())
                && (assignee == null ? w.assignee() == null : assignee.equals(w.assignee()));
    }

    private static Predicate<RecordedWebhook> completed(String taskId) {
        return w -> "task.completed".equals(w.eventType()) && taskId.equals(w.taskId());
    }

    private static Predicate<RecordedWebhook> completedOnBk(String businessKey, String taskId) {
        return w -> "task.completed".equals(w.eventType())
                && businessKey.equals(w.businessKey())
                && taskId.equals(w.taskId());
    }

    private static void assertSignature(RecordedWebhook w) {
        assertThat(w.signatureHeader()).isEqualTo(sign(w.rawBody(), WEBHOOK_SECRET));
    }

    private static String sign(byte[] body, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] bpmn(String cp) throws IOException {
        try (InputStream in = StubHostEndToEndTest.class.getResourceAsStream(cp)) {
            assertThat(in).isNotNull();
            return in.readAllBytes();
        }
    }

    /** REST helper scoped to the running engine port (127.0.0.1). */
    private static final class EngineHttp {
        private final int port;
        private final HttpClient client = HttpClient.newHttpClient();

        EngineHttp(int port) {
            this.port = port;
        }

        String deploy(String tenant, byte[] xml) throws Exception {
            HttpResponse<String> r = multipart(tenant, xml);
            assertThat(r.statusCode()).isEqualTo(201);
            return field(r.body(), "id");
        }

        String startProcess(String key, String bk, String tenant) throws Exception {
            HttpResponse<String> r = send(
                    "POST",
                    "/process-api/runtime/process-instances",
                    APP,
                    APP_SECRET,
                    "{\"processDefinitionKey\":\""
                            + key
                            + "\",\"businessKey\":\""
                            + bk
                            + "\",\"tenantId\":\""
                            + tenant
                            + "\",\"variables\":[{\"name\":\"officeId\",\"value\":\""
                            + tenant
                            + "\"}]}");
            assertThat(r.statusCode()).isEqualTo(201);
            assertThat(r.body()).contains("\"tenantId\":\"" + tenant + "\"");
            return field(r.body(), "id");
        }

        String acquire(String topic, String worker) throws Exception {
            AtomicReference<String> response = new AtomicReference<>("[]");
            await().atMost(TIMEOUT).pollInterval(POLL).untilAsserted(() -> {
                response.set(body(
                        "POST", "/external-job-api/acquire/jobs", APP, APP_SECRET, acquireJson(topic, worker)));
                assertThat(response.get().trim()).isNotEqualTo("[]");
            });
            return field(response.get(), "id");
        }

        int executionCount(String processInstanceId, String messageName) throws Exception {
            return total("/process-api/runtime/executions?processInstanceId="
                    + processInstanceId
                    + "&messageEventSubscriptionName="
                    + messageName);
        }

        String executionId(String processInstanceId, String messageName) throws Exception {
            String path = "/process-api/runtime/executions?processInstanceId="
                    + processInstanceId
                    + "&messageEventSubscriptionName="
                    + messageName;
            assertThat(total(path)).isEqualTo(1);
            return field(get(path), "id");
        }

        int taskTotal(String tenant, String group) throws Exception {
            return total("/process-api/runtime/tasks?tenantId=" + tenant + "&candidateGroup=" + group);
        }

        String taskId(String tenant, String group) throws Exception {
            String path = "/process-api/runtime/tasks?tenantId=" + tenant + "&candidateGroup=" + group;
            assertThat(total(path)).isGreaterThanOrEqualTo(1);
            return field(get(path), "id");
        }

        int total(String path) throws Exception {
            return fieldInt(get(path), "total");
        }

        String get(String path) throws Exception {
            return get(path, APP, APP_SECRET);
        }

        String get(String path, String user, String pass) throws Exception {
            return body("GET", path, user, pass, null);
        }

        int code(String method, String path, String user, String pass, String json) throws Exception {
            return send(method, path, user, pass, json).statusCode();
        }

        String body(String method, String path, String user, String pass, String json) throws Exception {
            return send(method, path, user, pass, json).body();
        }

        HttpResponse<String> send(String method, String path, String user, String pass, String json) throws Exception {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
            if (user != null) {
                b.header("Authorization", auth(user, pass));
            }
            if (json != null) {
                b.header("Content-Type", "application/json");
            }
            HttpRequest.BodyPublisher pub =
                    json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json);
            return client.send(b.method(method, pub).build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> multipart(String tenantId, byte[] file) throws Exception {
            String boundary = "----E2e" + System.nanoTime();
            byte[] tenant = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"tenantId\"\r\n\r\n" + tenantId + "\r\n")
                    .getBytes(StandardCharsets.UTF_8);
            byte[] part = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"h.bpmn20.xml\"\r\n"
                            + "Content-Type: application/xml\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8);
            byte[] end = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
            byte[] body = new byte[tenant.length + part.length + file.length + end.length];
            System.arraycopy(tenant, 0, body, 0, tenant.length);
            System.arraycopy(part, 0, body, tenant.length, part.length);
            System.arraycopy(file, 0, body, tenant.length + part.length, file.length);
            System.arraycopy(end, 0, body, tenant.length + part.length + file.length, end.length);
            HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/process-api/repository/deployments"))
                    .header("Authorization", auth(APP, APP_SECRET))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
            return client.send(req, HttpResponse.BodyHandlers.ofString());
        }

        private static String acquireJson(String topic, String worker) {
            return "{\"topic\":\""
                    + topic
                    + "\",\"lockDuration\":\"PT5M\",\"numberOfTasks\":1,\"workerId\":\""
                    + worker
                    + "\"}";
        }

        private static String auth(String user, String pass) {
            return "Basic " + Base64.getEncoder().encodeToString((user + ":" + pass).getBytes(StandardCharsets.UTF_8));
        }

        private static String field(String json, String name) {
            Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
            assertThat(m.find()).isTrue();
            return m.group(1);
        }

        private static int fieldInt(String json, String name) {
            Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*(\\d+)").matcher(json);
            assertThat(m.find()).isTrue();
            return Integer.parseInt(m.group(1));
        }
    }

    private static String taskDefinitionKeyFrom(RecordedWebhook w) {
        Matcher m = Pattern.compile("\"taskDefinitionKey\"\\s*:\\s*\"([^\"]+)\"")
                .matcher(new String(w.rawBody(), StandardCharsets.UTF_8));
        return m.find() ? m.group(1) : "review";
    }
}