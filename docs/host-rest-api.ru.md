[English](host-rest-api.md)

# REST для хоста (хост → движок)

## 1. Назначение и статус документа

Этот документ — нормативное руководство по **входящему** REST Flowable для **хоста**. Сервис flowable-engine предоставляет только штатный REST Flowable 8; собственных endpoint’ов нет.

Документ дополняет исходящий [контракт вебхуков](webhook-contract.ru.md). Объём совпадает с [брифом сервиса движка](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md).

Пути ниже проверены на Flowable **8.0.0** в этом репозитории.

## 2. Базовые URL и ссылки

| API | Префикс |
|-----|---------|
| Процесс (BPMN) | `/process-api` |
| External worker | `/external-job-api` |

Официальные материалы: [BPMN REST (гл.14)](https://www.flowable.com/open-source/docs/bpmn/ch14-REST), [flowable-engine](https://github.com/flowable/flowable-engine).

## 3. Аутентификация и доступ

HTTP Basic; учётные данные из `ENGINE_APP_*` и `ENGINE_ADMIN_*` (пароли обязательны, значений по умолчанию нет). Сессии не используются.

| Путь | Без учётных данных | `APP` | `ADMIN` |
|------|-------------------|-------|---------|
| `/actuator/health`, `/actuator/health/**` | 200 | 200 | 200 |
| `/process-api/**`, `/external-job-api/**`, `/dmn-api/**`, `/cmmn-api/**` | 401 | 200* | 200* |
| `/process-api/management/**`, `/dmn-api/management/**`, `/cmmn-api/cmmn-management/**`, `/cmmn-api/management/**` | 401 | **403** | 200* |
| Любой другой путь | **401** | **403** | **403** |

\*Код ответа зависит от ресурса Flowable (например 200 на список, 201 при создании).

REST DMN и CMMN (`/dmn-api`, `/cmmn-api`) подчиняются тем же правилам из таблицы; в документе подробно разобраны **`/process-api`** и **`/external-job-api`** для интеграции хоста с BPMN.

## 4. Мультиарендность (`tenantId`)

Хост передаёт непрозрачный **`tenantId`** (например идентификатор редакции).

- Всегда указывайте **`tenantId`** при деплое (поле `multipart`) и при старте экземпляра (поле JSON).
- Фильтруйте запросы по **`tenantId`** (задачи, экземпляры, external worker jobs, история).
- `assignee`, `candidateUsers` и `candidateGroups` — строки хоста; движок не проверяет пользователей.
- Соглашение для групп: `{tenantId}:роль` (например `alpha:managers`).
- Переменная `officeId` обычно совпадает с `tenantId` для выражений в BPMN.

## 5. Репозиторий — деплой определения

| Метод | Путь | Примечания |
|--------|------|------------|
| POST | `/process-api/repository/deployments` | `multipart/form-data`: поле **`tenantId`**, поле **`file`** (BPMN XML) |
| GET | `/process-api/repository/deployments/{deploymentId}` | В ответе есть `tenantId` |
| GET | `/process-api/repository/process-definitions` | Query `key`, **`tenantId`** |

Пример:

```bash
curl -u app:$ENGINE_APP_PASSWORD -F tenantId=alpha -F file=@process.bpmn20.xml \
  https://engine.example/process-api/repository/deployments
```

## 6. Runtime — старт процесса

| Метод | Путь | Тело |
|--------|------|------|
| POST | `/process-api/runtime/process-instances` | `processDefinitionKey`, `businessKey`, **`tenantId`**, `variables` |

Пример:

```json
{
  "processDefinitionKey": "hostRestTenantUser",
  "businessKey": "material-1",
  "tenantId": "alpha",
  "variables": [{ "name": "officeId", "value": "alpha" }]
}
```

## 7. Пользовательские задачи (в рамках tenant)

| Метод | Путь | Назначение |
|--------|------|------------|
| GET | `/process-api/runtime/tasks` | Query **`tenantId`**, `candidateGroup`, `assignee`, … |
| GET | `/process-api/runtime/tasks/{taskId}` | Одна задача (например `assignee` после unclaim) |
| POST | `/process-api/runtime/tasks/{taskId}` | `action`: `claim` (с `assignee`; **unclaim** — это `claim` с `"assignee": null`), `complete` (+ `variables`). Действия `unclaim` нет |
| PUT | `/process-api/runtime/tasks/{taskId}` | Поле `assignee` (переназначение) |

Авторизацию на стороне хоста выполняют до claim/complete. Результат обычно передают переменными в `complete`.

## 8. External worker (`/external-job-api`)

В BPMN: `flowable:type="external-worker"` и `flowable:topic="…"`.

| Метод | Путь | Назначение |
|--------|------|------------|
| GET | `/external-job-api/jobs` | Список; query **`tenantId`**, `unlocked`, … |
| GET | `/external-job-api/jobs/{jobId}` | Одна job (есть **`tenantId`**) |
| POST | `/external-job-api/acquire/jobs` | Захват и блокировка: **`topic`**, **`lockDuration`** (ISO-8601, напр. `PT5M`), `numberOfTasks`, **`workerId`** |
| POST | `/external-job-api/acquire/jobs/{jobId}/complete` | Тело: **`workerId`** → **204** при успехе |
| POST | `/external-job-api/acquire/jobs/{jobId}/fail` | Тело: **`workerId`**, `errorMessage`, **`retries`** (`0` — в dead letter без async retry) → **204** |

`lockDuration` — строка ISO-8601, не миллисекунды. В теле acquire на Flowable 8.0.0 нет `tenantId`; для просмотра по арендатору — **`GET /external-job-api/jobs?tenantId=…`**, у каждой захваченной job проверяйте `tenantId`. Complete/fail может только worker, заблокировавший job.

## 9. Корреляция сообщений

Отдельного URL «correlate» нет. Два шага:

1. **Найти экземпляр и ждущий execution** — `GET /process-api/runtime/process-instances?businessKey=…&tenantId=…` возвращает id экземпляра (business key хранится на экземпляре, поэтому его нельзя сочетать с фильтром по подписке); затем `GET /process-api/runtime/executions?processInstanceId=…&messageEventSubscriptionName=<имя сообщения>` возвращает execution, который ждёт сообщение.
2. **Отправить сообщение** — `PUT /process-api/runtime/executions/{executionId}` с `action`: `messageEventReceived`, `messageName`, опционально `variables`. Успех: **204**.

Область — **business key + имя сообщения + tenant**; тот же business key в другом tenant не затрагивается.

## 10. Экземпляры и переменные

| Метод | Путь |
|--------|------|
| GET | `/process-api/runtime/process-instances` |
| GET | `/process-api/runtime/process-instances/{processInstanceId}` |
| GET | `/process-api/runtime/process-instances/{processInstanceId}/variables` |

## 11. История

Уровень истории: `audit` (конфигурация сервиса).

| Метод | Путь |
|--------|------|
| GET | `/process-api/history/historic-process-instances` |
| GET | `/process-api/history/historic-task-instances` |
| GET | `/process-api/history/historic-variable-instances` |

Query: **`tenantId`**, `processInstanceBusinessKey`, `processInstanceId`, `variableName` и др.

## 12. Jobs, dead letter, повтор (**только ADMIN**)

Повседневная работа worker — **`APP`** на `/external-job-api`. Просмотр dead letter и `move` — **`ADMIN`**.

| Метод | Путь | Роль |
|--------|------|------|
| GET | `/process-api/management/jobs` | Наблюдение за jobs |
| GET | `/process-api/management/deadletter-jobs` | Dead letter (query **`tenantId`**) |
| POST | `/process-api/management/deadletter-jobs/{jobId}` | Тело `{"action":"move"}` — вернуть в очередь (**204**) |
| GET | `/process-api/management/engine-properties` | Свойства движка |

## 13. Связанная документация

- Учётные записи: [README.ru.md](../README.ru.md)
- Исходящие вебхуки: [webhook-contract.ru.md](webhook-contract.ru.md)
- Версии: [CHANGELOG.md](../CHANGELOG.md)

## 14. Проверка

Endpoint’ы из §5–§12 покрыты автоматическими интеграционными тестами в этом репозитории (Flowable 8.0.0, изолированный H2). `HostRestApiTest` — внутрипроцессный `@SpringBootTest`; `StubHostEndToEndTest` поднимает полное приложение со стабом «хоста» на JDK (см. [integration-test.ru.md](integration-test.ru.md)).