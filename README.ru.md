[English](README.md)

# flowable-engine

Внешний движок процессов Digitilius — отдельный сервис. Это наша сборка, а не форк: Spring Boot 4 (Java 21) со стандартным Flowable OSS 8 REST-стартером, свой Docker-образ и своя база PostgreSQL. Хост управляет процессами через нативный REST Flowable, служебные шаги забирает как external worker. Движок ничего не знает о предметной области хост-приложения; REST закрыт учётными записями приложения и администраторов.

Образ публикуется в GHCR: `ghcr.io/digitilius/flowable-engine`, версии неизменяемы.

Изменения по версиям: [CHANGELOG.md](CHANGELOG.md).

Дизайн и бриф: [digitilius/editorial-lab](https://github.com/digitilius/editorial-lab), [бриф сервиса движка](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md).

## Что внутри

- Spring Boot 4.0.10 (Java 21) и Flowable OSS 8.0.0: стандартный `flowable-spring-boot-starter-process-rest` (процессный REST `/process-api` и external worker REST `/external-job-api`).
- **Только BPMN.** CMMN, DMN и Event Registry не подключены.
- **Без встроенного IDM Flowable**: пользователей и группы хранит хост, таблиц `ACT_ID_*` нет.
- **Без предметной логики**: движок не знает о содержимом хост-приложения и не разворачивает BPMN сам — определения процессов хост загружает через REST.
- Хранилище: PostgreSQL, схему создаёт и обновляет сам Flowable при старте. История: `audit`.
- Async job executor внутри сервиса, в MVP один инстанс.
- Здоровье: `GET /actuator/health` (открыт для проб), `/actuator/health/liveness`, `/actuator/health/readiness`.

**Вебхуки** (события о создании, назначении и завершении задач, HMAC-SHA256, доставка at-least-once с повторами): события сохраняются в транзакционный outbox (`ENGINE_WEBHOOK_OUTBOX`) в одной транзакции с изменением задачи, затем доставляются фоновым отправителем. Конфигурация в `engine.webhook.*` (шаг 1.7). **Контракт вебхуков** (нормативный формат для реализации на хосте): [docs/webhook-contract.ru.md](docs/webhook-contract.ru.md).

**REST для хоста** (как хост вызывает штатный REST Flowable): [docs/host-rest-api.ru.md](docs/host-rest-api.ru.md).

## Запуск локально

Нужны Java 21 и Docker.

**База в контейнере, сервис через Gradle** (сервис на `localhost:8080`):

```bash
docker compose up -d postgres            # PostgreSQL на 127.0.0.1:5437 (5432–5436 заняты на машине разработчика)
export ENGINE_APP_PASSWORD=app-dev-password ENGINE_ADMIN_PASSWORD=admin-dev-password
./gradlew bootRun
curl localhost:8080/actuator/health
curl -u app:app-dev-password localhost:8080/process-api/repository/deployments
```

Без `ENGINE_APP_PASSWORD` и `ENGINE_ADMIN_PASSWORD` сервис не стартует. `bootRun` не читает `.env`.

**Всё в контейнерах** (сервис на `127.0.0.1:8085`, значения из `.env.example`):

```bash
cp .env.example .env
docker compose up -d --build
curl localhost:8085/actuator/health
```

Тесты (`./gradlew build`) идут на H2 в памяти, Docker не нужен. Полноценный E2E со стабом «хоста»: [docs/integration-test.ru.md](docs/integration-test.ru.md).

### Конфигурация (переменные окружения)

| Переменная | По умолчанию | Назначение |
|---|---|---|
| `ENGINE_DB_URL` | `jdbc:postgresql://localhost:5437/flowable` | JDBC-адрес БД движка |
| `ENGINE_DB_USER` / `ENGINE_DB_PASSWORD` | `flowable` / `flowable` | учётка БД |
| `ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` | `app` / обязателен | REST-учётка хост-приложения |
| `ENGINE_ADMIN_USER` / `ENGINE_ADMIN_PASSWORD` | `admin` / обязателен | REST-учётка администратора |
| `ENGINE_HISTORY_LEVEL` | `audit` | уровень истории Flowable |
| `PORT` | `8080` | HTTP-порт сервиса (внутри контейнера) |
| `ENGINE_PORT` | `8085` | только docker compose: порт сервиса на `127.0.0.1` |
| `ENGINE_WEBHOOK_URL` | пусто | адрес POST для вебхуков о задачах (пусто = HTTP-доставка выключена; события всё равно пишутся в outbox) |
| `ENGINE_WEBHOOK_SECRET` | пусто | общий секрет HMAC-SHA256 для исходящих вебхуков |
| `ENGINE_WEBHOOK_RETRY_DELAYS` | `1s,5s,30s,2m,10m` | паузы между повторами доставки, через запятую |
| `ENGINE_WEBHOOK_RETENTION_DELIVERED` | `P7D` | ISO-8601: сколько хранить доставленные события вебхуков |
| `ENGINE_WEBHOOK_SENDER_POLL_INTERVAL` | `PT1S` | ISO-8601: интервал фонового опроса outbox |
| `ENGINE_WEBHOOK_SENDER_REQUEST_TIMEOUT` | `PT10S` | ISO-8601: таймаут соединения и запроса для POST вебхуков |

## Учётные записи и доступ

REST закрыт HTTP Basic, сессии не используются. Есть две учётки:

| Путь | Без учётки | `APP` | `ADMIN` |
|---|---|---|---|
| `/actuator/health`, `/actuator/health/**` | открыт | открыт | открыт |
| `/process-api/**`, `/external-job-api/**` | 401 | да | да |
| `/process-api/management/**` (jobs, retry, свойства движка) | 401 | 403 | да |
| всё остальное | 401 | запрещено | запрещено |

Пароли задаются только через окружение, значений по умолчанию нет.

## Публикация образа

CI (`.github/workflows/ci.yml`): на каждый PR — сборка, тесты, смоук на настоящем PostgreSQL и сборка образа без публикации. На push в `main` образ публикуется в `ghcr.io/digitilius/flowable-engine` токеном `GITHUB_TOKEN` (`packages: write`):

- тег `sha-<7 символов коммита>` — каждый раз;
- тег версии из `gradle.properties` (`version=`) — только если такого тега ещё нет: опубликованную версию не перезаписываем. Для релиза поднять `version` отдельным коммитом.

`latest` не публикуется; хост указывает в compose фиксированную версию образа.

## Лицензия

Apache-2.0, см. [LICENSE](LICENSE) и [NOTICE](NOTICE). Правообладатель: Copyright 2026 Stanislav Makarov and contributors.

Каждый исходный файл (Java и `*.gradle.kts`) начинается с двухстрочного SPDX-заголовка:

```
// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
```

Заголовки проверяет Spotless: `./gradlew build` падает, если заголовка нет. Проставить заголовки: `./gradlew spotlessApply`. Файлы `LICENSE` и `NOTICE` лежат в образе в `/app/licenses/`.

