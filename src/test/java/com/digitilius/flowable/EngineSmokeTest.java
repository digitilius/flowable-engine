// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
package com.digitilius.flowable;

import static org.assertj.core.api.Assertions.assertThat;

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

    @Value("${local.server.port}")
    int port;
    @Autowired RepositoryService repositoryService;
    @Autowired RuntimeService runtimeService;
    @Autowired ProcessEngine processEngine;
    @Autowired JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newHttpClient();

    private int get(String path, String user, String password) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (user != null) {
            String token = Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
            req.header("Authorization", "Basic " + token);
        }
        return http.send(req.build(), HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    @Test
    void healthIsOpen() throws Exception {
        assertThat(get("/actuator/health", null, null)).isEqualTo(200);
    }

    @Test
    void restIsClosedWithoutCredentials() throws Exception {
        assertThat(get("/process-api/repository/deployments", null, null)).isEqualTo(401);
        assertThat(get("/process-api/repository/deployments", "app", "wrong")).isEqualTo(401);
    }

    @Test
    void appAndAdminReachRestButManagementIsAdminOnly() throws Exception {
        assertThat(get("/process-api/repository/deployments", "app", "app-secret")).isEqualTo(200);
        assertThat(get("/process-api/repository/deployments", "admin", "admin-secret")).isEqualTo(200);
        assertThat(get("/process-api/management/jobs", "app", "app-secret")).isEqualTo(403);
        assertThat(get("/process-api/management/jobs", "admin", "admin-secret")).isEqualTo(200);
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
        assertThat(processEngine.getProcessEngineConfiguration().getHistoryLevel().getKey()).isEqualTo("audit");
    }

    @Test
    void tenantsAreIsolatedAndBusinessKeyIsKept() {
        for (String tenant : List.of("alpha", "beta")) {
            repositoryService.createDeployment()
                    .addString("smoke.bpmn20.xml", BPMN)
                    .tenantId(tenant)
                    .deploy();
        }
        ProcessInstance alpha = runtimeService.createProcessInstanceBuilder()
                .processDefinitionKey("smoke")
                .businessKey("material-1").tenantId("alpha")
                .variable("officeId", "alpha").start();
        runtimeService.createProcessInstanceBuilder()
                .processDefinitionKey("smoke")
                .businessKey("material-1").tenantId("beta")
                .variable("officeId", "beta").start();

        assertThat(alpha.getBusinessKey()).isEqualTo("material-1");
        assertThat(alpha.getTenantId()).isEqualTo("alpha");
        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceTenantId("alpha").processInstanceBusinessKey("material-1").count()).isEqualTo(1);
        assertThat(processEngine.getTaskService().createTaskQuery()
                .taskTenantId("alpha").taskCandidateGroup("alpha:editor").count()).isEqualTo(1);
        assertThat(processEngine.getTaskService().createTaskQuery()
                .taskTenantId("beta").taskCandidateGroup("alpha:editor").count()).isZero();
    }
}
