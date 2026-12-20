[Русский](integration-test.ru.md)

# Full-engine integration test (stub host)

`StubHostEndToEndTest` boots the real `FlowableEngineApplication` on a **file-based H2** database in a JUnit `@TempDir`, drives the engine only through **HTTP Basic REST** (as the host application would), and receives webhooks on a local **JDK `HttpServer` stub host** (`StubHostHttpServer` on `/webhook` with HMAC verification and per-tenant recording).

## Requirements

- JDK **21**
- **No Docker** for this test (in-memory or file H2 only)
- File H2 in a temporary directory; stub host on `127.0.0.1` with a random port

## What is covered

1. Deploy BPMN and start process instances for tenants **alpha** / **beta** (same business key, `tenantId` on deployment and instance).
2. `task.created` webhooks with `tenantId` and valid HMAC signatures.
3. Tenant-scoped candidate-group task queries.
4. User task claim, reassign, unclaim, complete with `task.assigned` / `task.completed` webhooks.
5. External worker acquire / complete (alpha).
6. Message correlation for alpha only while beta waits on the user task.
7. Dead-letter job: APP **403**, ADMIN move and complete.
8. Engine restart on the same H2 files: finished alpha instance, beta still active; post-restart smoke (beta user task complete → webhook + external worker job).
9. Webhook resilience: **503** retries with byte-identical bodies; **lost ack** (500 then duplicate **200**) without double-processing.

Related contracts: [host-rest-api.md](host-rest-api.md), [webhook-contract.md](webhook-contract.md).

## How to run

Single test class:

```bash
./gradlew test --tests 'com.digitilius.flowable.StubHostEndToEndTest'
```

Full verification (same as CI **build** job):

```bash
./gradlew check
```

CI runs `./gradlew build` in the **build** job on every push and pull request (see `.github/workflows/ci.yml`).