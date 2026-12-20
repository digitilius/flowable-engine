# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.2.0] - 2026-12-20

### Changed

- Code comments translated to English.
- Default `WebhookEventSink` is the transactional outbox; the Flowable task webhook listener fails on sink errors (`isFailOnException`).
- Webhook events are emitted only for BPMN user tasks (tasks without a process instance, e.g. CMMN human tasks, are ignored).
- Webhook JSON payloads include an explicit `"assignee":null` for unclaimed tasks.

### Added

- `StubHostEndToEndTest` (full Spring Boot boot, file H2, JDK stub host) and bilingual `docs/integration-test.md` / `docs/integration-test.ru.md` (brief §6 engine scenarios).
- Bilingual host REST integration docs (`docs/host-rest-api.md`, `docs/host-rest-api.ru.md`).
- `HostRestApiTest`: external-job auth, management ADMIN-only, brief acceptance checks 1, 4, and 7 over REST, plus message correlation and history/instance queries.
- Bilingual webhook contract for host implementers (`docs/webhook-contract.md`, `docs/webhook-contract.ru.md`).
- Transactional webhook outbox (`ENGINE_WEBHOOK_OUTBOX`, `ENGINE_WEBHOOK_ATTEMPT_JOURNAL`), Liquibase changelog with `ENGINE_*` history tables, background sender with retries, and retention cleanup for delivered events.
- Webhook sender settings: `ENGINE_WEBHOOK_SENDER_POLL_INTERVAL` (default `PT1S`), `ENGINE_WEBHOOK_SENDER_REQUEST_TIMEOUT` (default `PT10S`).
- Webhook HMAC-SHA256 signing helpers (`WebhookHmacSha256Signer`, payload UTF-8 JSON serializer, signing headers factory).
- SPDX license headers (`Copyright 2026 Stanislav Makarov and contributors`, `Apache-2.0`) on all source files, checked by Spotless; `NOTICE` file; `LICENSE` and `NOTICE` included in the image at `/app/licenses/`.
- Bilingual documentation: English `README.md` with the Russian version in `README.ru.md`, and this changelog.

## [0.1.0] - 2026-12-12

### Added

- Service skeleton: Spring Boot 4.0.10 (Java 21) with Flowable OSS 8.0.0 `flowable-spring-boot-starter-process-rest`, BPMN only (no CMMN, DMN, Event Registry or built-in Flowable IDM).
- Flowable's native REST API (`/process-api`, `/external-job-api`) protected with HTTP Basic and two accounts: `APP` (host application) and `ADMIN`; `/process-api/management/**` is `ADMIN` only. Passwords are required environment variables with no defaults.
- Open health endpoints: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`.
- PostgreSQL storage with the schema managed by Flowable; history level `audit`.
- Docker image and `docker-compose.yml` (PostgreSQL on `127.0.0.1:5437`, engine on `127.0.0.1:8085`).
- CI: build, tests, smoke test on PostgreSQL, and publishing the image to `ghcr.io/digitilius/flowable-engine` with `sha-<7>` and immutable version tags (no `latest`).
- Russian README and Apache-2.0 `LICENSE`.
- Smoke tests on in-memory H2.

[Unreleased]: https://github.com/digitilius/flowable-engine/compare/0.2.0...HEAD
[0.2.0]: https://github.com/digitilius/flowable-engine/compare/dfd4754...f728de5
[0.1.0]: https://github.com/digitilius/flowable-engine/commit/dfd4754

