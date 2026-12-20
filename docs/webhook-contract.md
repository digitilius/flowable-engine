[Русский](webhook-contract.ru.md)

# Webhook contract (engine → host)

## 1. Purpose and authority

This document is the normative contract for **outbound task webhooks** from the flowable-engine service to the host application. It describes HTTP delivery, headers, signing, JSON payload shape, retries, and what the host must implement.

The engine posts events to a URL you configure; it does not expose an inbound webhook API. Scope matches the [engine service design brief](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md) (webhook and host-integration sections).

## 2. When the engine emits events

The engine listens for Flowable task lifecycle changes and emits exactly three event types:

| Wire `eventType` | When |
|------------------|------|
| `task.created` | A user task is created |
| `task.assigned` | A task is assigned, claimed, reassigned, or unclaimed (`assignee` is JSON `null` after unclaim) |
| `task.completed` | A user task is completed |

**BPMN user tasks only.** The task must belong to a process instance (`processInstanceId` and process definition present). Standalone or non-process tasks produce no webhook.

Each event is written to the transactional outbox in the **same database transaction** as the task change. If outbox persistence fails, the task change rolls back.

## 3. HTTP delivery (engine → host)

| Item | Value |
|------|--------|
| Method | `POST` |
| URL | Configured target (`ENGINE_WEBHOOK_URL` / `engine.webhook.url`); leading and trailing whitespace is stripped on send |
| `Content-Type` | `application/json` |
| Body | UTF-8 JSON bytes stored in the outbox at emit time; retries send the **same octets** (same `eventId` in the body and header) |
| Success | HTTP status **200–299** |
| Redirects | Not followed |
| Timeout | `engine.webhook.sender.request-timeout` (default `PT10S`) for connect and request |

If the URL is set but the shared secret is blank, the engine does not send HTTP (the attempt is recorded as failed). The service may start with an empty URL; events are still stored as pending until a URL is configured.

## 4. Request headers

| Header | Value |
|--------|--------|
| `X-Webhook-Event-Id` | Same string as JSON `eventId` |
| `X-Webhook-Signature` | `sha256=<hex>` (see §5) |

## 5. Signature (HMAC-SHA256)

The engine signs the **raw POST body bytes** (the entity body), not a re-parsed JSON object.

- Algorithm: HMAC-SHA256
- Key: UTF-8 bytes of `engine.webhook.secret` / `ENGINE_WEBHOOK_SECRET`
- Header: literal prefix `sha256=` followed by the digest as **lowercase hexadecimal**

**Host requirement:** Recompute the HMAC from the raw request body using the same secret. Compare the expected header value in **constant time**. Reject requests with a missing or invalid signature with HTTP **401**. Use `eventId` for idempotency, not timestamps.

## 6. JSON payload

### Serialization rules

- Property names are **camelCase**.
- `businessKey` and `tenantId` are **omitted** when null.
- `assignee` is **always** present; JSON `null` when the task has no assignee.
- `candidateUsers` and `candidateGroups` are JSON arrays (possibly empty `[]`). Values come from CANDIDATE identity links, sorted ascending at emit time.
- `eventId` is a new UUID string at emit time and is stable across delivery retries.
- `occurredAt` is an ISO-8601 UTC instant (fractional seconds may vary), e.g. `2026-12-20T12:03:42.225152573Z`.
- `processDefinitionKey` is the BPMN process definition key (not the deployment id).
- `taskDefinitionKey` is the BPMN user task element id.

### Field table

| Field | Type | Null in JSON | Notes |
|-------|------|--------------|--------|
| `eventId` | string | no | UUID |
| `eventType` | string | no | `task.created` \| `task.assigned` \| `task.completed` |
| `taskId` | string | no | Flowable task id |
| `processDefinitionKey` | string | no | BPMN process key |
| `processInstanceId` | string | no | |
| `businessKey` | string | omitted if null | Process business key when set |
| `tenantId` | string | omitted if null | |
| `assignee` | string | `null` allowed | Host user id string |
| `candidateUsers` | string[] | no | May be `[]` |
| `candidateGroups` | string[] | no | May be `[]` |
| `taskDefinitionKey` | string | no | BPMN userTask id |
| `occurredAt` | string (instant) | no | UTC ISO-8601 |

### Examples

`task.created` (no business key or tenant):

```json
{"eventId":"3fc1e354-581f-4355-b88c-929a7fdc3877","eventType":"task.created","taskId":"task-99","processDefinitionKey":"orderFlow","processInstanceId":"pi-42","assignee":"alice","candidateUsers":[],"candidateGroups":[],"taskDefinitionKey":"review","occurredAt":"2026-12-20T11:30:45.123Z"}
```

`task.assigned` after unclaim (`assignee` null):

```json
{"eventId":"0b7c8a52-6d0e-4a3e-9f0c-5d0a7a2b9c11","eventType":"task.assigned","taskId":"task-1","processDefinitionKey":"proc","processInstanceId":"pi-1","assignee":null,"candidateUsers":[],"candidateGroups":[],"taskDefinitionKey":"work","occurredAt":"2026-12-20T11:30:45.123Z"}
```

## 7. Event types (summary)

See §2. There are no other webhook event types in this service.

## 8. Delivery guarantees and retries

- **At-least-once** delivery; duplicates are possible.
- **No ordering guarantee** between events at the host. If state is unclear, read task state from Flowable REST, not webhook order alone.
- **Retries:** After the first failed attempt, the engine retries up to **5** times with pauses **1 s, 5 s, 30 s, 2 min, 10 min** before attempts 2–6 (**6 attempts** total). Then the outbox row becomes `EXHAUSTED`.
- Configure pauses with `ENGINE_WEBHOOK_RETRY_DELAYS` / `engine.webhook.retry.delays` (comma-separated durations). The list length is the number of retries after the initial attempt.
- Failures include non-2xx responses, I/O errors, and blank secret when delivering. Each attempt is recorded in the attempt journal.

A background sender polls the outbox on `engine.webhook.sender.poll-interval` (default `PT1S`) and processes due `PENDING` rows in batches.

## 9. Host implementation checklist

1. **Idempotency:** Handle each `eventId` at most once for side effects (check header and body).
2. **Signature:** Verify `X-Webhook-Signature` on the raw body; respond with **401** if missing or invalid.
3. **Ordering:** Do not assume event order; reconcile via Flowable REST (e.g. `GET` task queries on `/process-api`) when unsure.
4. **Polling safety net:** Periodically list active tasks (recommended: about **once a minute** and **on host start**) so missed or exhausted webhooks do not leave the host permanently out of sync.

## 10. Engine persistence (operators)

| Table | Role |
|-------|------|
| `ENGINE_WEBHOOK_OUTBOX` | Pending and delivered webhook bodies and delivery state |
| `ENGINE_WEBHOOK_ATTEMPT_JOURNAL` | Per-attempt metadata (HTTP status, errors, timing) |

Outbox `status` values:

| Status | Meaning |
|--------|---------|
| `PENDING` | Awaiting delivery or retry |
| `DELIVERED` | Successfully delivered |
| `EXHAUSTED` | All attempts failed; row **retained** until an administrator handles it manually |

There is **no** admin HTTP API in this service to re-queue exhausted events. An administrator may inspect `ENGINE_WEBHOOK_OUTBOX` and `ENGINE_WEBHOOK_ATTEMPT_JOURNAL` in the database; the host should still catch up via task polling.

With a blank `ENGINE_WEBHOOK_URL`, HTTP delivery is skipped; events are still inserted as `PENDING`.

Delivered rows older than `ENGINE_WEBHOOK_RETENTION_DELIVERED` (default `P7D`) are removed on an hourly schedule. `PENDING` and `EXHAUSTED` rows are never deleted by retention.

## 11. Configuration

| Environment variable | Spring property | Default | Role |
|----------------------|-----------------|---------|------|
| `ENGINE_WEBHOOK_URL` | `engine.webhook.url` | *(empty)* | POST target; empty = no HTTP send |
| `ENGINE_WEBHOOK_SECRET` | `engine.webhook.secret` | *(empty)* | HMAC secret (required for successful send when URL is set) |
| `ENGINE_WEBHOOK_RETRY_DELAYS` | `engine.webhook.retry.delays` | `1s,5s,30s,2m,10m` | Pauses before attempts 2–6 |
| `ENGINE_WEBHOOK_RETENTION_DELIVERED` | `engine.webhook.retention.delivered` | `P7D` | Delete delivered rows after age |
| `ENGINE_WEBHOOK_SENDER_POLL_INTERVAL` | `engine.webhook.sender.poll-interval` | `PT1S` | Outbox poll interval |
| `ENGINE_WEBHOOK_SENDER_REQUEST_TIMEOUT` | `engine.webhook.sender.request-timeout` | `PT10S` | Connect + request timeout |

When set, the URL must be valid **http** or **https** with a host.

## 12. Related documentation

- Service overview and REST accounts: [README.md](../README.md)
- Flowable process REST used by the host: `/process-api` (same HTTP Basic credentials as documented in the README)
- Design brief: [flowable-engine addon](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md)