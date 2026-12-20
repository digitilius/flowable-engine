// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.flowable.engine.RepositoryService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** REST tests for paths in {@code docs/host-rest-api.md}; every documented endpoint is asserted here. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:hostRestApi;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class HostRestApiTest {

    private static final String APP = "app", APP_SECRET = "app-secret", ADMIN = "admin", ADMIN_SECRET = "admin-secret";
    private static final String A = "alpha", B = "beta", TOPIC = "hostRestWorker", TOPIC_FAIL = "hostRestFailWorker";
    private static final String MSG = "continueRequest";

    @BeforeAll
    static void headlessAwt() {
        System.setProperty("java.awt.headless", "true");
    }

    @Value("${local.server.port}")
    int port;

    @Autowired RepositoryService repositoryService;

    /** Every test starts from an empty engine so tenant and task counts are exact. */
    @BeforeEach
    void cleanEngine() {
        repositoryService.createDeploymentQuery().list().forEach(d -> repositoryService.deleteDeployment(d.getId(), true));
    }

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void externalJobApiRejectsMissingOrInvalidCredentials() throws Exception {
        assertThat(code("GET", "/external-job-api/jobs", null, null, null)).isEqualTo(401);
        assertThat(code("GET", "/external-job-api/jobs", APP, "wrong", null)).isEqualTo(401);
        assertThat(code("POST", "/external-job-api/acquire/jobs", null, null, acquireJson("t", "w"))).isEqualTo(401);
    }

    @Test
    void externalJobApiAllowsAppAndAdmin() throws Exception {
        assertThat(code("GET", "/external-job-api/jobs", APP, APP_SECRET, null)).isEqualTo(200);
        assertThat(code("GET", "/external-job-api/jobs", ADMIN, ADMIN_SECRET, null)).isEqualTo(200);
        String json = acquireJson("none", "test-worker");
        assertThat(body("POST", "/external-job-api/acquire/jobs", APP, APP_SECRET, json).trim()).isEqualTo("[]");
        assertThat(body("POST", "/external-job-api/acquire/jobs", ADMIN, ADMIN_SECRET, json).trim()).isEqualTo("[]");
    }

    @Test
    void unlistedHttpPathsRejectAnonymousAndApp() throws Exception {
        assertThat(code("GET", "/actuator", null, null, null)).isEqualTo(401);
        assertThat(code("GET", "/actuator", APP, APP_SECRET, null)).isEqualTo(403);
    }

    @Test
    void processManagementEndpointsAreAdminOnly() throws Exception {
        assertThat(code("GET", "/process-api/management/jobs", APP, APP_SECRET, null)).isEqualTo(403);
        assertThat(code("GET", "/process-api/management/jobs", ADMIN, ADMIN_SECRET, null)).isEqualTo(200);
        assertThat(code("GET", "/process-api/management/deadletter-jobs", APP, APP_SECRET, null)).isEqualTo(403);
        assertThat(code("GET", "/process-api/management/deadletter-jobs", ADMIN, ADMIN_SECRET, null)).isEqualTo(200);
        assertThat(code("GET", "/process-api/management/engine-properties", APP, APP_SECRET, null)).isEqualTo(403);
        assertThat(code("GET", "/process-api/management/engine-properties", ADMIN, ADMIN_SECRET, null)).isEqualTo(200);
    }

    @Test
    void tenantDeployStartAndTaskQueryIsolation() throws Exception {
        byte[] bpmn = bpmn("/bpmn/host-rest-tenant-user.bpmn20.xml");
        String dA = deploy(A, bpmn), dB = deploy(B, bpmn);
        assertThat(get("/process-api/repository/process-definitions?key=hostRestTenantUser&tenantId=" + A))
                .contains("\"tenantId\":\"alpha\"");
        assertThat(get("/process-api/repository/process-definitions?key=hostRestTenantUser&tenantId=" + B))
                .contains("\"tenantId\":\"beta\"");
        assertThat(get("/process-api/repository/deployments/" + dA)).contains("\"tenantId\":\"alpha\"");
        assertThat(get("/process-api/repository/deployments/" + dB)).contains("\"tenantId\":\"beta\"");
        assertThat(start("hostRestTenantUser", "material-1", A)).contains("\"tenantId\":\"alpha\"");
        assertThat(start("hostRestTenantUser", "material-1", B)).contains("\"tenantId\":\"beta\"");
        assertThat(total("/process-api/runtime/process-instances?businessKey=material-1&tenantId=" + A)).isEqualTo(1);
        assertThat(total("/process-api/runtime/process-instances?businessKey=material-1&tenantId=" + B)).isEqualTo(1);
        assertThat(taskTotal(A, "alpha:managers")).isEqualTo(1);
        assertThat(taskTotal(B, "alpha:managers")).isZero();
        assertThat(taskTotal(B, "beta:managers")).isEqualTo(1);
    }

    @Test
    void userTaskClaimUnclaimReassignCompleteWithVariables() throws Exception {
        deploy(A, bpmn("/bpmn/host-rest-tenant-user.bpmn20.xml"));
        String inst = field(start("hostRestTenantUser", "task-flow-1", A), "id");
        String task = taskId(A, "alpha:managers");
        assertThat(code("POST", "/process-api/runtime/tasks/" + task, APP, APP_SECRET, "{\"action\":\"claim\",\"assignee\":\"alice\"}"))
                .isEqualTo(200);
        assertThat(taskTotal(B, "beta:managers")).isZero();
        assertThat(code("PUT", "/process-api/runtime/tasks/" + task, APP, APP_SECRET, "{\"assignee\":\"carol\"}"))
                .isEqualTo(200);
        assertThat(code(
                        "POST",
                        "/process-api/runtime/tasks/" + task,
                        APP,
                        APP_SECRET,
                        "{\"action\":\"complete\",\"variables\":[{\"name\":\"outcome\",\"value\":\"approved\"}]}"))
                .isEqualTo(200);
        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(get(
                                "/process-api/history/historic-variable-instances?processInstanceId="
                                        + inst
                                        + "&variableName=outcome"))
                        .contains("approved"));
        start("hostRestTenantUser", "task-flow-unclaim", A);
        String t2 = taskId(A, "alpha:managers");
        post("/process-api/runtime/tasks/" + t2, "{\"action\":\"claim\",\"assignee\":\"alice\"}");
        assertThat(code("POST", "/process-api/runtime/tasks/" + t2, APP, APP_SECRET, "{\"action\":\"claim\",\"assignee\":null}"))
                .isEqualTo(200);
        assertThat(get("/process-api/runtime/tasks/" + t2)).contains("\"assignee\":null");
    }

    @Test
    void externalWorkerFetchLockCompleteIsTenantScoped() throws Exception {
        byte[] bpmn = bpmn("/bpmn/host-rest-external-worker.bpmn20.xml");
        deploy(A, bpmn);
        deploy(B, bpmn);
        start("hostRestExtWorker", "ew-1", A);
        start("hostRestExtWorker", "ew-1", B);
        assertThat(total("/external-job-api/jobs?tenantId=alpha&unlocked=true")).isGreaterThanOrEqualTo(1);
        assertThat(total("/external-job-api/jobs?tenantId=beta&unlocked=true")).isGreaterThanOrEqualTo(1);
        String jobA = acquire(TOPIC, "alpha-worker");
        assertThat(code("GET", "/external-job-api/jobs/" + jobA, APP, APP_SECRET, null)).isEqualTo(200);
        assertThat(get("/external-job-api/jobs/" + jobA)).contains("\"tenantId\":\"alpha\"");
        String betaJobs = body("POST", "/external-job-api/acquire/jobs", APP, APP_SECRET, acquireJson(TOPIC, "beta-worker"));
        assertThat(betaJobs).doesNotContain(jobA);
        if (!betaJobs.trim().equals("[]")) {
            assertThat(betaJobs).contains("\"tenantId\":\"beta\"");
        }
        assertThat(code(
                        "POST",
                        "/external-job-api/acquire/jobs/" + jobA + "/complete",
                        APP,
                        APP_SECRET,
                        "{\"workerId\":\"alpha-worker\"}"))
                .isIn(200, 204);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(taskTotal(A, "alpha:managers")).isEqualTo(1));
    }

    @Test
    void messageCorrelationByBusinessKeyNameAndTenant() throws Exception {
        byte[] bpmn = bpmn("/bpmn/host-rest-message.bpmn20.xml");
        deploy(A, bpmn);
        deploy(B, bpmn);
        start("hostRestMessage", "msg-1", A);
        start("hostRestMessage", "msg-1", B);
        completeTask(A, "alpha:managers");
        completeTask(B, "beta:managers");
        String execA = execution("msg-1", A), execB = execution("msg-1", B);
        assertThat(execA).isNotEqualTo(execB);
        assertThat(get("/process-api/runtime/executions?messageEventSubscriptionName="
                        + MSG + "&processInstanceBusinessKey=msg-1&tenantId=beta"))
                .doesNotContain(execA);
        assertThat(code(
                        "PUT",
                        "/process-api/runtime/executions/" + execA,
                        APP,
                        APP_SECRET,
                        "{\"action\":\"messageEventReceived\",\"messageName\":\"" + MSG + "\",\"variables\":[]}"))
                .isEqualTo(204);
        assertThat(total("/process-api/runtime/process-instances?businessKey=msg-1&tenantId=" + A)).isZero();
        assertThat(total("/process-api/runtime/process-instances?businessKey=msg-1&tenantId=" + B)).isEqualTo(1);
    }

    @Test
    void processInstanceVariablesAndHistoryQueryableViaRest() throws Exception {
        deploy(A, bpmn("/bpmn/host-rest-tenant-user.bpmn20.xml"));
        String inst = field(start("hostRestTenantUser", "hist-1", A), "id");
        assertThat(code("GET", "/process-api/runtime/process-instances/" + inst, APP, APP_SECRET, null)).isEqualTo(200);
        assertThat(get("/process-api/runtime/process-instances/" + inst + "/variables")).contains("officeId");
        completeTask(A, "alpha:managers");
        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(total("/process-api/history/historic-process-instances?processInstanceBusinessKey=hist-1&tenantId="
                                + A))
                        .isGreaterThanOrEqualTo(1));
        assertThat(total("/process-api/history/historic-task-instances?processInstanceBusinessKey=hist-1&tenantId=" + A))
                .isGreaterThanOrEqualTo(1);
        assertThat(get("/process-api/history/historic-task-instances?processInstanceBusinessKey=hist-1&tenantId=" + A))
                .contains("\"taskDefinitionKey\":\"review\"");
    }

    @Test
    void externalWorkerFailCreatesDeadLetterAdminCanMoveAppDenied() throws Exception {
        deploy(A, bpmn("/bpmn/host-rest-fail-worker.bpmn20.xml"));
        start("hostRestFailWorker", "fail-1", A);
        String job = acquire(TOPIC_FAIL, "fail-worker");
        assertThat(code(
                        "POST",
                        "/external-job-api/acquire/jobs/" + job + "/fail",
                        APP,
                        APP_SECRET,
                        "{\"workerId\":\"fail-worker\",\"errorMessage\":\"planned test failure\",\"retries\":0}"))
                .isIn(200, 204);
        assertThat(code("GET", "/process-api/management/deadletter-jobs?tenantId=alpha", APP, APP_SECRET, null))
                .isEqualTo(403);
        String letters = get("/process-api/management/deadletter-jobs?tenantId=alpha", ADMIN, ADMIN_SECRET);
        assertThat(letters).contains(job);
        assertThat(code("POST", "/process-api/management/deadletter-jobs/" + job, ADMIN, ADMIN_SECRET, "{\"action\":\"move\"}"))
                .isEqualTo(204);
        assertThat(code("POST", "/process-api/management/deadletter-jobs/" + job, APP, APP_SECRET, "{\"action\":\"move\"}"))
                .isEqualTo(403);
        String again = acquire(TOPIC_FAIL, "fail-worker");
        assertThat(code(
                        "POST",
                        "/external-job-api/acquire/jobs/" + again + "/complete",
                        APP,
                        APP_SECRET,
                        "{\"workerId\":\"fail-worker\"}"))
                .isIn(200, 204);
        await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(total("/process-api/runtime/process-instances?businessKey=fail-1&tenantId=" + A))
                        .isZero());
    }

    private String deploy(String tenant, byte[] xml) throws Exception {
        HttpResponse<String> r = multipart(tenant, xml);
        assertThat(r.statusCode()).isEqualTo(201);
        return field(r.body(), "id");
    }

    private String start(String key, String bk, String tenant) throws Exception {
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
        return r.body();
    }

    private void completeTask(String tenant, String group) throws Exception {
        assertThat(code(
                        "POST",
                        "/process-api/runtime/tasks/" + taskId(tenant, group),
                        APP,
                        APP_SECRET,
                        "{\"action\":\"complete\",\"variables\":[]}"))
                .isEqualTo(200);
    }

    /** Fetch-and-lock; the job appears shortly after the process reaches the external-worker task. */
    private String acquire(String topic, String worker) throws Exception {
        AtomicReference<String> response = new AtomicReference<>("[]");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            response.set(body("POST", "/external-job-api/acquire/jobs", APP, APP_SECRET, acquireJson(topic, worker)));
            assertThat(response.get().trim()).isNotEqualTo("[]");
        });
        return field(response.get(), "id");
    }

    /** Message correlation: business key + tenant -> process instance, then its execution waiting for the message. */
    private String execution(String bk, String tenant) throws Exception {
        String instances = get("/process-api/runtime/process-instances?businessKey=" + bk + "&tenantId=" + tenant);
        assertThat(fieldInt(instances, "total")).isEqualTo(1);
        String path = "/process-api/runtime/executions?processInstanceId="
                + field(instances, "id")
                + "&messageEventSubscriptionName="
                + MSG;
        assertThat(total(path)).isEqualTo(1);
        return field(get(path), "id");
    }

    private int taskTotal(String tenant, String group) throws Exception {
        return total("/process-api/runtime/tasks?tenantId=" + tenant + "&candidateGroup=" + group);
    }

    private String taskId(String tenant, String group) throws Exception {
        String p = "/process-api/runtime/tasks?tenantId=" + tenant + "&candidateGroup=" + group;
        assertThat(total(p)).isGreaterThanOrEqualTo(1);
        return field(get(p), "id");
    }

    private int total(String path) throws Exception {
        return fieldInt(get(path), "total");
    }

    private String get(String path) throws Exception {
        return get(path, APP, APP_SECRET);
    }

    private String get(String path, String user, String pass) throws Exception {
        return body("GET", path, user, pass, null);
    }

    private void post(String path, String json) throws Exception {
        body("POST", path, APP, APP_SECRET, json);
    }

    private int code(String method, String path, String user, String pass, String json) throws Exception {
        return send(method, path, user, pass, json).statusCode();
    }

    private String body(String method, String path, String user, String pass, String json) throws Exception {
        return send(method, path, user, pass, json).body();
    }

    private HttpResponse<String> send(String method, String path, String user, String pass, String json)
            throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (user != null) {
            b.header("Authorization", auth(user, pass));
        }
        if (json != null) {
            b.header("Content-Type", "application/json");
        }
        HttpRequest.BodyPublisher pub =
                json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json);
        return http.send(b.method(method, pub).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> multipart(String tenantId, byte[] file) throws Exception {
        String boundary = "----HostRest" + System.nanoTime();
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
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/process-api/repository/deployments"))
                .header("Authorization", auth(APP, APP_SECRET))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static String acquireJson(String topic, String worker) {
        return "{\"topic\":\"" + topic + "\",\"lockDuration\":\"PT5M\",\"numberOfTasks\":1,\"workerId\":\"" + worker + "\"}";
    }

    private static byte[] bpmn(String cp) throws IOException {
        try (InputStream in = HostRestApiTest.class.getResourceAsStream(cp)) {
            assertThat(in).isNotNull();
            return in.readAllBytes();
        }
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