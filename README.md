[Русский](README.ru.md)

# flowable-engine

The external Digitilius process engine, a standalone service. It is our own build rather than a fork: Spring Boot 4 (Java 21) with the standard Flowable OSS 8 REST starter, its own Docker image and its own PostgreSQL database. The host drives processes through Flowable's native REST API and picks up service steps as an external worker. The engine knows nothing about the domain of the host application; REST is protected by an application account and an administrator account.

The image is published to GHCR: `ghcr.io/digitilius/flowable-engine`, and versions are immutable.

Changes by version: [CHANGELOG.md](CHANGELOG.md).

Design and brief: [digitilius/editorial-lab](https://github.com/digitilius/editorial-lab), [engine service brief](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md).

## What's inside

- Spring Boot 4.0.10 (Java 21) and Flowable OSS 8.0.0: `flowable-spring-boot-starter-process-rest` (process REST `/process-api` and external worker REST `/external-job-api`) and `flowable-spring-boot-starter-dmn-rest` (DMN REST `/dmn-api`).
- **BPMN and DMN.** CMMN and Event Registry are not included. DMN decision tables must be [DMN 1.3](https://www.omg.org/spec/DMN/1.3/); deploy one `.dmn` file per request with `POST /dmn-api/dmn-repository/deployments` (multipart `file` field). List deployed decisions:

```bash
curl -u app:$ENGINE_APP_PASSWORD localhost:8080/dmn-api/dmn-repository/decisions
```

(Same HTTP Basic credentials as `/process-api`.)
- **No built-in Flowable IDM**: the host stores users and groups, and there are no `ACT_ID_*` tables.
- **No domain logic**: the engine knows nothing about the content of the host application and does not deploy BPMN on its own; the host uploads process definitions via REST.
- Storage: PostgreSQL; Flowable itself creates and updates the schema on startup. History level: `audit`.
- Async job executor inside the service; a single instance in the MVP.
- Health: `GET /actuator/health` (open for probes), `/actuator/health/liveness`, `/actuator/health/readiness`.

**Webhooks** (events about task creation, assignment and completion, HMAC-SHA256, at-least-once delivery with retries): task events are written to a transactional outbox (`ENGINE_WEBHOOK_OUTBOX`) in the same database transaction as the task change, then delivered in the background. Configuration is in `engine.webhook.*` (step 1.7). **Webhook contract** (authoritative format for host implementers): [docs/webhook-contract.md](docs/webhook-contract.md).

**Host REST API** (how the host calls Flowable REST; authoritative paths and auth): [docs/host-rest-api.md](docs/host-rest-api.md).

## Running locally

Java 21 and Docker are required.

**Database in a container, service via Gradle** (service on `localhost:8080`):

```bash
docker compose up -d postgres            # PostgreSQL on 127.0.0.1:5437 (5432–5436 are taken on the developer's machine)
export ENGINE_APP_PASSWORD=app-dev-password ENGINE_ADMIN_PASSWORD=admin-dev-password
./gradlew bootRun
curl localhost:8080/actuator/health
curl -u app:app-dev-password localhost:8080/process-api/repository/deployments
```

Without `ENGINE_APP_PASSWORD` and `ENGINE_ADMIN_PASSWORD` the service does not start. `bootRun` does not read `.env`.

**Everything in containers** (service on `127.0.0.1:8085`, values from `.env.example`):

```bash
cp .env.example .env
docker compose up -d --build
curl localhost:8085/actuator/health
```

Tests (`./gradlew build`) run on in-memory H2; Docker is not needed. Full-engine E2E with a stub host: [docs/integration-test.md](docs/integration-test.md).

### Configuration (environment variables)

| Variable | Default | Purpose |
|---|---|---|
| `ENGINE_DB_URL` | `jdbc:postgresql://localhost:5437/flowable` | JDBC URL of the engine database |
| `ENGINE_DB_USER` / `ENGINE_DB_PASSWORD` | `flowable` / `flowable` | database account |
| `ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` | `app` / required | REST account of the host application |
| `ENGINE_ADMIN_USER` / `ENGINE_ADMIN_PASSWORD` | `admin` / required | REST account of the administrator |
| `ENGINE_HISTORY_LEVEL` | `audit` | Flowable history level |
| `PORT` | `8080` | HTTP port of the service (inside the container) |
| `ENGINE_PORT` | `8085` | docker compose only: service port on `127.0.0.1` |
| `ENGINE_WEBHOOK_URL` | empty | POST target for task webhooks (blank = HTTP delivery disabled; events are still stored in the outbox) |
| `ENGINE_WEBHOOK_SECRET` | empty | HMAC-SHA256 shared secret for outbound webhooks |
| `ENGINE_WEBHOOK_RETRY_DELAYS` | `1s,5s,30s,2m,10m` | comma-separated pauses between delivery retries |
| `ENGINE_WEBHOOK_RETENTION_DELIVERED` | `P7D` | ISO-8601 duration to retain delivered webhook events |
| `ENGINE_WEBHOOK_SENDER_POLL_INTERVAL` | `PT1S` | ISO-8601 duration between background outbox delivery polls |
| `ENGINE_WEBHOOK_SENDER_REQUEST_TIMEOUT` | `PT10S` | ISO-8601 HTTP connect and per-request timeout for webhook POSTs |

## Accounts and access

REST is protected with HTTP Basic; sessions are not used. There are two accounts:

| Path | No credentials | `APP` | `ADMIN` |
|---|---|---|---|
| `/actuator/health`, `/actuator/health/**` | open | open | open |
| `/process-api/**`, `/external-job-api/**`, `/dmn-api/**` | 401 | yes | yes |
| `/process-api/management/**`, `/dmn-api/management/**` (jobs, retry, engine properties) | 401 | 403 | yes |
| everything else | 401 | denied | denied |

Passwords are set only through the environment; there are no defaults.

## Image publishing

CI (`.github/workflows/ci.yml`): every PR runs the build, the tests, a smoke test on real PostgreSQL, and builds the image without publishing it. On push to `main` the image is published to `ghcr.io/digitilius/flowable-engine` with the `GITHUB_TOKEN` token (`packages: write`):

- the `sha-<7 characters of the commit>` tag, every time;
- the version tag from `gradle.properties` (`version=`), only if that tag does not exist yet: a published version is never overwritten. For a release, bump `version` in a separate commit.

`latest` is not published; the host pins a fixed image version in compose.

## License

Apache-2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE). Copyright holder: Copyright 2026 Stanislav Makarov and contributors.

Every source file (Java and `*.gradle.kts`) starts with a two-line SPDX header:

```
// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
```

Spotless checks the headers: `./gradlew build` fails if a header is missing. To add the headers, run `./gradlew spotlessApply`. The `LICENSE` and `NOTICE` files are included in the image at `/app/licenses/`.

