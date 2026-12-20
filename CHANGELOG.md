# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed

- Code comments translated to English.

### Added

- Webhook HMAC-SHA256 signing helpers (`WebhookHmacSha256Signer`, payload UTF-8 JSON serializer, signing headers factory); HTTP delivery is not implemented yet.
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

[Unreleased]: https://github.com/digitilius/flowable-engine/compare/main...HEAD
[0.1.0]: https://github.com/digitilius/flowable-engine/commit/dfd4754

