// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.runtime.ProcessInstance;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class EngineSmokeTest {

    private static final String BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://digitilius.com/test">
              <process id="smoke" name="smoke" isExecutable="true">
                <startEvent id="start"/>
                <sequenceFlow id="f1" sourceRef="start" targetRef="work"/>
                <userTask id="work" flowable:candidateGroups="${officeId}:editor"/>
                <sequenceFlow id="f2" sourceRef="work" targetRef="end"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    @BeforeAll
    static void headlessAwtForCmmnDiagrams() {
        System.setProperty("java.awt.headless", "true");
    }

    @Value("${local.server.port}")
    int port;
    @Autowired RepositoryService repositoryService;
    @Autowired RuntimeService runtimeService;
    @Autowired ProcessEngine processEngine;
    @Autowired JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newHttpClient();

    private static String jsonStringField(String body, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        assertThat(matcher.find()).as("field %s in %s", field, body).isTrue();
        return matcher.group(1);
    }

    private static int jsonIntField(String body, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*(\\d+)").matcher(body);
        assertThat(matcher.find()).as("field %s in %s", field, body).isTrue();
        return Integer.parseInt(matcher.group(1));
    }

    private String basicAuth(String user, String password) {
        String token = Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        return "Basic " + token;
    }

    private int get(String path, String user, String password) throws Exception {
        return exchange("GET", path, user, password, null, null).statusCode();
    }

    private HttpResponse<String> exchange(String method, String path, String user, String password, String contentType, String body)
            throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (user != null) {
            req.header("Authorization", basicAuth(user, password));
        }
        if (contentType != null) {
            req.header("Content-Type", contentType);
        }
        HttpRequest.BodyPublisher publisher =
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body);
        return http.send(req.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString());
    }

    private byte[] getBytes(String path, String user, String password) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        req.header("Authorization", basicAuth(user, password));
        return http.send(req.build(), HttpResponse.BodyHandlers.ofByteArray()).body();
    }

    private HttpResponse<String> postMultipart(String path, String user, String password, String fieldName, String filename, byte[] fileBytes)
            throws Exception {
        String boundary = "----FlowableSmoke" + System.nanoTime();
        byte[] body = multipartBody(boundary, fieldName, filename, "application/xml", fileBytes);
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", basicAuth(user, password))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private static byte[] multipartBody(String boundary, String fieldName, String filename, String contentType, byte[] fileBytes)
            throws IOException {
        String preamble = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n";
        String closing = "\r\n--" + boundary + "--\r\n";
        byte[] pre = preamble.getBytes(StandardCharsets.UTF_8);
        byte[] close = closing.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[pre.length + fileBytes.length + close.length];
        System.arraycopy(pre, 0, out, 0, pre.length);
        System.arraycopy(fileBytes, 0, out, pre.length, fileBytes.length);
        System.arraycopy(close, 0, out, pre.length + fileBytes.length, close.length);
        return out;
    }

    private static final byte[] TINY_PNG = Base64.getDecoder()
            .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    private static byte[] zipCmmnAndDiagram(String cmmnXml) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("cmmnSmoke.cmmn.xml"));
            zip.write(cmmnXml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("cmmnSmoke.cmmnSmoke.png"));
            zip.write(TINY_PNG);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static String readClasspath(String resource) throws IOException {
        try (InputStream in = EngineSmokeTest.class.getResourceAsStream(resource)) {
            assertThat(in).as("classpath resource %s", resource).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

  @Test
  void healthIsOpen() throws Exception {
    assertThat(get("/actuator/health", null, null)).isEqualTo(200);
  }

  @Test
  void restIsClosedWithoutCredentials() throws Exception {
    assertThat(get("/process-api/repository/deployments", null, null)).isEqualTo(401);
    assertThat(get("/process-api/repository/deployments", "app", "wrong")).isEqualTo(401);
    assertThat(get("/cmmn-api/cmmn-repository/deployments", null, null)).isEqualTo(401);
  }

  @Test
  void appAndAdminReachRestButManagementIsAdminOnly() throws Exception {
    assertThat(get("/process-api/repository/deployments", "app", "app-secret")).isEqualTo(200);
    assertThat(get("/process-api/repository/deployments", "admin", "admin-secret")).isEqualTo(200);
    assertThat(get("/process-api/management/jobs", "app", "app-secret")).isEqualTo(403);
    assertThat(get("/process-api/management/jobs", "admin", "admin-secret")).isEqualTo(200);
    assertThat(get("/cmmn-api/cmmn-repository/case-definitions", "app", "app-secret")).isEqualTo(200);
    assertThat(get("/cmmn-api/cmmn-management/jobs", "app", "app-secret")).isEqualTo(403);
    assertThat(get("/cmmn-api/cmmn-management/jobs", "admin", "admin-secret")).isEqualTo(200);
  }

  @Test
  void noIdmTablesAndAuditHistory() {
    Integer idm = jdbc.queryForObject(
        "select count(*) from information_schema.tables where upper(table_name) like 'ACT\\_ID\\_%' escape '\\'",
        Integer.class);
    assertThat(idm).isZero();
    Integer eventRegistry = jdbc.queryForObject(
        "select count(*) from information_schema.tables where upper(table_name) like 'FLW\\_EVENT\\_%' escape '\\'",
        Integer.class);
    assertThat(eventRegistry).isZero();
    Integer runtime = jdbc.queryForObject(
        "select count(*) from information_schema.tables where upper(table_name) = 'ACT_RU_EXECUTION'",
        Integer.class);
    assertThat(runtime).isEqualTo(1);
    Integer webhookOutbox = jdbc.queryForObject(
        "select count(*) from information_schema.tables where upper(table_name) = 'ENGINE_WEBHOOK_OUTBOX'",
        Integer.class);
    assertThat(webhookOutbox).isEqualTo(1);
    assertThat(processEngine.getProcessEngineConfiguration().getHistoryLevel().getKey()).isEqualTo("audit");
  }

  @Test
  void tenantsAreIsolatedAndBusinessKeyIsKept() {
    for (String tenant : List.of("alpha", "beta")) {
      repositoryService
          .createDeployment()
          .addString("smoke.bpmn20.xml", BPMN)
          .tenantId(tenant)
          .deploy();
    }
    ProcessInstance alpha = runtimeService
        .createProcessInstanceBuilder()
        .processDefinitionKey("smoke")
        .businessKey("material-1")
        .tenantId("alpha")
        .variable("officeId", "alpha")
        .start();
    runtimeService
        .createProcessInstanceBuilder()
        .processDefinitionKey("smoke")
        .businessKey("material-1")
        .tenantId("beta")
        .variable("officeId", "beta")
        .start();

    assertThat(alpha.getBusinessKey()).isEqualTo("material-1");
    assertThat(alpha.getTenantId()).isEqualTo("alpha");
    assertThat(runtimeService
            .createProcessInstanceQuery()
            .processInstanceTenantId("alpha")
            .processInstanceBusinessKey("material-1")
            .count())
        .isEqualTo(1);
    assertThat(processEngine
            .getTaskService()
            .createTaskQuery()
            .taskTenantId("alpha")
            .taskCandidateGroup("alpha:editor")
            .count())
        .isEqualTo(1);
    assertThat(processEngine
            .getTaskService()
            .createTaskQuery()
            .taskTenantId("beta")
            .taskCandidateGroup("alpha:editor")
            .count())
        .isZero();
  }

  @Test
  void cmmnRestApiLifecycle() throws Exception {
    String cmmnXml = readClasspath("/cmmnSmoke.cmmn.xml");
    HttpResponse<String> deploy = postMultipart(
        "/cmmn-api/cmmn-repository/deployments",
        "app",
        "app-secret",
        "file",
        "cmmnSmoke.bar",
        zipCmmnAndDiagram(cmmnXml));
    assertThat(deploy.statusCode()).isEqualTo(201);

    HttpResponse<String> definitions = exchange("GET", "/cmmn-api/cmmn-repository/case-definitions?key=cmmnSmoke", "app", "app-secret", null, null);
    assertThat(definitions.statusCode()).isEqualTo(200);
    String caseDefinitionId = jsonStringField(definitions.body(), "id");

    HttpResponse<String> startBody = exchange(
        "POST",
        "/cmmn-api/cmmn-runtime/case-instances",
        "app",
        "app-secret",
        "application/json",
        "{\"caseDefinitionKey\":\"cmmnSmoke\",\"businessKey\":\"cmmn-1\"}");
    assertThat(startBody.statusCode()).isEqualTo(201);
    String caseInstanceId = jsonStringField(startBody.body(), "id");

    HttpResponse<String> planItems =
        exchange("GET", "/cmmn-api/cmmn-runtime/plan-item-instances?caseInstanceId=" + caseInstanceId, "app", "app-secret", null, null);
    assertThat(planItems.statusCode()).isEqualTo(200);
    assertThat(jsonIntField(planItems.body(), "total")).isGreaterThanOrEqualTo(2);
    String planItemsBody = planItems.body().toLowerCase();
    assertThat(planItemsBody).contains("\"planitemdefinitiontype\":\"humantask\"");
    assertThat(planItemsBody).contains("\"planitemdefinitiontype\":\"stage\"");
    HttpResponse<String> caseResource = exchange(
        "GET",
        "/cmmn-api/cmmn-repository/case-definitions/" + caseDefinitionId + "/resourcedata",
        "app",
        "app-secret",
        null,
        null);
    assertThat(caseResource.statusCode()).isEqualTo(200);
    assertThat(caseResource.body()).contains("milestone1");

    HttpResponse<String> stages = exchange(
        "GET", "/cmmn-api/cmmn-runtime/case-instances/" + caseInstanceId + "/stage-overview", "app", "app-secret", null, null);
    assertThat(stages.statusCode()).isEqualTo(200);
    assertThat(stages.body().trim()).startsWith("[");
    assertThat(stages.body().length()).isGreaterThan(2);

    HttpResponse<String> tasks =
        exchange("GET", "/cmmn-api/cmmn-runtime/tasks?candidateOrAssigned=app", "app", "app-secret", null, null);
    assertThat(tasks.statusCode()).isEqualTo(200);
    String taskId = jsonStringField(tasks.body(), "id");

    HttpResponse<String> claim = exchange(
        "POST",
        "/cmmn-api/cmmn-runtime/tasks/" + taskId,
        "app",
        "app-secret",
        "application/json",
        "{\"action\":\"claim\",\"assignee\":\"app\"}");
    assertThat(claim.statusCode()).isEqualTo(200);

    HttpResponse<String> complete = exchange(
        "POST",
        "/cmmn-api/cmmn-runtime/tasks/" + taskId,
        "app",
        "app-secret",
        "application/json",
        "{\"action\":\"complete\",\"variables\":[]}");
    assertThat(complete.statusCode()).isEqualTo(200);

    HttpResponse<String> startForTerminate = exchange(
        "POST",
        "/cmmn-api/cmmn-runtime/case-instances",
        "app",
        "app-secret",
        "application/json",
        "{\"caseDefinitionKey\":\"cmmnSmoke\",\"businessKey\":\"cmmn-terminate\"}");
    assertThat(startForTerminate.statusCode()).isEqualTo(201);
    String terminateCaseId = jsonStringField(startForTerminate.body(), "id");

    HttpResponse<String> terminated = exchange(
        "DELETE", "/cmmn-api/cmmn-runtime/case-instances/" + terminateCaseId, "app", "app-secret", null, null);
    assertThat(terminated.statusCode()).isEqualTo(204);

    HttpResponse<String> history =
        exchange("GET", "/cmmn-api/cmmn-history/historic-case-instances?caseDefinitionKey=cmmnSmoke", "app", "app-secret", null, null);
    assertThat(history.statusCode()).isEqualTo(200);
    assertThat(jsonIntField(history.body(), "total")).isGreaterThanOrEqualTo(2);

    byte[] image = getBytes("/cmmn-api/cmmn-repository/case-definitions/" + caseDefinitionId + "/image", "app", "app-secret");
    assertThat(image.length).isGreaterThan(8);
    assertThat(image[0]).isEqualTo((byte) 0x89);
    assertThat(image[1]).isEqualTo((byte) 'P');
    assertThat(image[2]).isEqualTo((byte) 'N');
    assertThat(image[3]).isEqualTo((byte) 'G');
  }
}