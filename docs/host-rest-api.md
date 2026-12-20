[Русский](host-rest-api.ru.md)

# Host REST API (host → engine)

## 1. Purpose and authority

This document is the normative guide for **inbound** Flowable REST used by the **host** application. The flowable-engine service exposes standard Flowable 8 REST only; there are no custom endpoints.

It complements the outbound [webhook contract](webhook-contract.md). Scope matches the [engine service design brief](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md).

Paths below are verified against Flowable **8.0.0** in this repository.

## 2. Base URLs and references

| API | Prefix |
|-----|--------|
| Process (BPMN) | `/process-api` |
| External worker jobs | `/external-job-api` |

Official references: [BPMN REST (ch.14)](https://www.flowable.com/open-source/docs/bpmn/ch14-REST), [flowable-engine](https://github.com/flowable/flowable-engine).

## 3. Authentication and access

HTTP Basic; credentials from `ENGINE_APP_*` and `ENGINE_ADMIN_*` (passwords required, no defaults). Sessions are not used.

| Path | No credentials | `APP` | `ADMIN` |
|------|----------------|-------|---------|
| `/actuator/health`, `/actuator/health/**` | 200 | 200 | 200 |
| `/process-api/**`, `/external-job-api/**`, `/dmn-api/**`, `/cmmn-api/**` | 401 | 200* | 200* |
| `/process-api/management/**`, `/dmn-api/management/**`, `/cmmn-api/cmmn-management/**`, `/cmmn-api/management/**` | 401 | **403** | 200* |
| Any other path | **401** | **403** | **403** |

\*Success status depends on the underlying Flowable resource (for example 200 on list GET, 201 on create).

DMN and CMMN REST (`/dmn-api`, `/cmmn-api`) follow the same rules as in the table; this document focuses on BPMN **`/process-api`** and **`/external-job-api`** for host integration.

## 4. Multi-tenancy (`tenantId`)

The host supplies an opaque `tenantId` (for example an editorial office id).

- Always pass **`tenantId`** on deployment (`multipart` form field) and when starting a process instance (`tenantId` in JSON).
- Filter queries with **`tenantId`** (tasks, process instances, external worker jobs, history).
- `assignee`, `candidateUsers`, and `candidateGroups` are host-defined strings; the engine does not validate users.
- Convention: candidate groups like `{tenantId}:role` (for example `alpha:managers`).
- Process variable `officeId` is typically set to the same value as `tenantId` so BPMN expressions can build group names.

## 5. Repository — deploy definition

| Method | Path | Notes |
|--------|------|--------|
| POST | `/process-api/repository/deployments` | `multipart/form-data`: field **`tenantId`**, field **`file`** (BPMN XML) |
| GET | `/process-api/repository/deployments/{deploymentId}` | Response includes `tenantId` |
| GET | `/process-api/repository/process-definitions` | Query `key`, **`tenantId`** |

Example:

```bash
curl -u app:$ENGINE_APP_PASSWORD -F tenantId=alpha -F file=@process.bpmn20.xml \
  https://engine.example/process-api/repository/deployments
```

## 6. Runtime — start process

| Method | Path | Body |
|--------|------|------|
| POST | `/process-api/runtime/process-instances` | `processDefinitionKey`, `businessKey`, **`tenantId`**, `variables` |

Example:

```json
{
  "processDefinitionKey": "hostRestTenantUser",
  "businessKey": "material-1",
  "tenantId": "alpha",
  "variables": [{ "name": "officeId", "value": "alpha" }]
}
```

## 7. User tasks (within tenant)

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/process-api/runtime/tasks` | Query **`tenantId`**, `candidateGroup`, `assignee`, … |
| GET | `/process-api/runtime/tasks/{taskId}` | Single task (for example check `assignee` after unclaim) |
| POST | `/process-api/runtime/tasks/{taskId}` | `action`: `claim` (with `assignee`; **unclaim** is `claim` with `"assignee": null`), `complete` (+ optional `variables`). There is no `unclaim` action |
| PUT | `/process-api/runtime/tasks/{taskId}` | Set `assignee` (reassign) |

The host should enforce authorization before calling claim or complete. Outcome fields are usually passed as variables on `complete`.

## 8. External worker jobs (`/external-job-api`)

BPMN: `flowable:type="external-worker"` with `flowable:topic="…"`.

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/external-job-api/jobs` | List jobs; query **`tenantId`**, `unlocked`, … |
| GET | `/external-job-api/jobs/{jobId}` | Single job (includes **`tenantId`**) |
| POST | `/external-job-api/acquire/jobs` | Fetch and lock; body: **`topic`**, **`lockDuration`** (ISO-8601 duration, e.g. `PT5M`), `numberOfTasks`, **`workerId`** |
| POST | `/external-job-api/acquire/jobs/{jobId}/complete` | Body: **`workerId`** → **204** on success |
| POST | `/external-job-api/acquire/jobs/{jobId}/fail` | Body: **`workerId`**, `errorMessage`, **`retries`** (use `0` to move to dead letter without async retry) → **204** |

`lockDuration` is an ISO-8601 duration string, not a millisecond integer. Acquire does not accept `tenantId` in the body on Flowable 8.0.0; use **`GET /external-job-api/jobs?tenantId=…`** to inspect jobs per tenant, and check `tenantId` on each acquired job. Only the worker that locked a job may complete or fail it.

## 9. Message correlation

There is no single “correlate message” URL. Use a two-step pattern:

1. **Find the instance and the waiting execution** — `GET /process-api/runtime/process-instances?businessKey=…&tenantId=…` gives the process instance id (the business key lives on the instance, so it cannot be combined with the subscription filter); then `GET /process-api/runtime/executions?processInstanceId=…&messageEventSubscriptionName=<message name>` returns the execution that waits for the message.
2. **Deliver message** — `PUT /process-api/runtime/executions/{executionId}` with `action`: `messageEventReceived`, `messageName`, optional `variables`. Success: **204**.

Correlation is scoped by **business key + message name + tenant**; the same business key in another tenant is unaffected.

## 10. Instances and variables

| Method | Path |
|--------|------|
| GET | `/process-api/runtime/process-instances` |
| GET | `/process-api/runtime/process-instances/{processInstanceId}` |
| GET | `/process-api/runtime/process-instances/{processInstanceId}/variables` |

## 11. History

History level is `audit` (service configuration).

| Method | Path |
|--------|------|
| GET | `/process-api/history/historic-process-instances` |
| GET | `/process-api/history/historic-task-instances` |
| GET | `/process-api/history/historic-variable-instances` |

Use query parameters such as **`tenantId`**, `processInstanceBusinessKey`, `processInstanceId`, and `variableName`.

## 12. Jobs, dead letters, retry (**ADMIN** only)

Day-to-day worker traffic uses **`APP`** on `/external-job-api`. Inspecting async/dead-letter jobs and moving them back uses **`ADMIN`**.

| Method | Path | Role |
|--------|------|------|
| GET | `/process-api/management/jobs` | Operator visibility |
| GET | `/process-api/management/deadletter-jobs` | Failed jobs (query **`tenantId`**) |
| POST | `/process-api/management/deadletter-jobs/{jobId}` | Body `{"action":"move"}` — return to executable queue (**204**) |
| GET | `/process-api/management/engine-properties` | Engine configuration properties |

## 13. Related documentation

- Accounts table: [README.md](../README.md)
- Outbound webhooks: [webhook-contract.md](webhook-contract.md)
- Version history: [CHANGELOG.md](../CHANGELOG.md)

## 14. Verification

Endpoints in §5–§12 are covered by automated integration tests in this repository (Flowable 8.0.0, isolated H2). `HostRestApiTest` uses in-process `@SpringBootTest`; `StubHostEndToEndTest` boots the full application with a JDK stub host (see [integration-test.md](integration-test.md)).