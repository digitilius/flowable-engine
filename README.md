# flowable-engine

Внешний движок процессов Digitilius — отдельный сервис. Наша сборка, а не форк: Spring Boot 4 (Java 21) со стандартным Flowable OSS 8 REST-стартером, свой Docker-образ и своя база PostgreSQL. Глобальный слушатель событий Flowable шлёт вебхуки хозяину о создании, назначении и завершении задач; служебные шаги хозяин забирает как external worker. Движок ничего не знает о предметной области приложения-хозяина; REST закрыт учётными записями приложения и администраторов.

Образ публикуется в GHCR: `ghcr.io/digitilius/flowable-engine`, версии фиксированы.

Дизайн и бриф: [digitilius/editorial-lab](https://github.com/digitilius/editorial-lab), [бриф сервиса движка](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md).

## Что внутри

- Spring Boot 4.0.10 (Java 21) и Flowable OSS 8.0.0: стандартный `flowable-spring-boot-starter-process-rest` (процессный REST и external worker REST). CMMN, DMN, Event Registry и встроенный IDM не подключены, таблиц `ACT_ID_*` нет.
- Хранилище: PostgreSQL, схему создаёт и обновляет сам Flowable при старте. История: `audit`.
- Async job executor внутри сервиса, в MVP один инстанс.
- REST закрыт HTTP Basic: учётка приложения (`APP`) и администратора (`ADMIN`). Раздел `/process-api/management/**` (jobs, retry, свойства движка) только для `ADMIN`. Пароли из окружения, значений по умолчанию нет.
- Здоровье: `GET /actuator/health` (открыт для проб), `/actuator/health/liveness`, `/actuator/health/readiness`.
- Вебхуки и REST-контракт для ядра: issue #2, пакет `com.digitilius.flowable.webhook` пока пуст.

## Запуск локально

Нужны Java 21 и Docker.

```bash
docker compose up -d postgres            # PostgreSQL на localhost:5437 (5432–5436 заняты на машине разработчика)
export ENGINE_APP_PASSWORD=app-dev-password ENGINE_ADMIN_PASSWORD=admin-dev-password
./gradlew bootRun                        # сервис на localhost:8080
curl localhost:8080/actuator/health
curl -u app:app-dev-password localhost:8080/process-api/repository/deployments
```

Всё в контейнерах (сервис на `localhost:8085`, значения из `.env.example`):

```bash
cp .env.example .env
docker compose up -d --build
```

Тесты (`./gradlew build`) идут на H2 в памяти, Docker не нужен.

### Конфигурация (переменные окружения)

| Переменная | По умолчанию | Назначение |
|---|---|---|
| `ENGINE_DB_URL` | `jdbc:postgresql://localhost:5437/flowable` | JDBC-адрес БД движка |
| `ENGINE_DB_USER` / `ENGINE_DB_PASSWORD` | `flowable` / `flowable` | учётка БД |
| `ENGINE_APP_USER` / `ENGINE_APP_PASSWORD` | `app` / обязателен | REST-учётка приложения-хозяина |
| `ENGINE_ADMIN_USER` / `ENGINE_ADMIN_PASSWORD` | `admin` / обязателен | REST-учётка администратора |
| `ENGINE_HISTORY_LEVEL` | `audit` | уровень истории Flowable |
| `PORT` | `8080` | порт сервиса |

## Публикация образа

CI (`.github/workflows/ci.yml`): на каждый PR — сборка, тесты, смоук на настоящем PostgreSQL и сборка образа без публикации. На push в `main` образ публикуется в `ghcr.io/digitilius/flowable-engine` токеном `GITHUB_TOKEN` (`packages: write`):

- тег `sha-<7 символов коммита>` — каждый раз;
- тег версии из `gradle.properties` (`version=`) — только если такого тега ещё нет: опубликованную версию не перезаписываем. Для релиза поднять `version` отдельным коммитом.

`latest` не публикуется; хозяин указывает в compose фиксированную версию образа.

## Лицензия

Apache-2.0, см. [LICENSE](LICENSE) и [NOTICE](NOTICE). Правообладатель: Copyright 2026 Stanislav Makarov and contributors.

Каждый исходный файл (Java и `*.gradle.kts`) начинается с двухстрочного SPDX-заголовка:

```
// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: Apache-2.0
```

Заголовки проверяет Spotless: `./gradlew build` падает, если заголовка нет. Проставить заголовки: `./gradlew spotlessApply`. Файлы `LICENSE` и `NOTICE` лежат в образе в `/app/licenses/`.
