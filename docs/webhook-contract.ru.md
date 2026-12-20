[English](webhook-contract.md)

# Контракт вебхуков (движок → хост)

## 1. Назначение и статус документа

Этот документ — нормативный контракт **исходящих вебхуков по задачам** из сервиса flowable-engine в хост-приложение. В нём описаны HTTP-доставка, заголовки, подпись, форма JSON-полезной нагрузки, повторы и требования к реализации на стороне хоста.

Движок отправляет события на настроенный URL и **не** предоставляет входящий API вебхуков. Объём совпадает с [брифом сервиса движка](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md) (разделы про вебхук и интеграцию с хостом).

## 2. Когда движок генерирует события

Движок слушает изменения жизненного цикла задач Flowable и отправляет ровно три типа событий:

| `eventType` в wire-формате | Когда |
|--------------------------|--------|
| `task.created` | Создана пользовательская задача |
| `task.assigned` | Назначение, claim, переназначение или unclaim (`assignee` — JSON `null` после unclaim) |
| `task.completed` | Пользовательская задача завершена |

**Только BPMN user task.** У задачи должен быть экземпляр процесса (есть `processInstanceId` и определение процесса). Отдельные или непроцессные задачи вебхук не порождают.

Каждое событие записывается в транзакционный outbox в **той же транзакции БД**, что и изменение задачи. При сбое записи в outbox изменение задачи откатывается.

## 3. HTTP-доставка (движок → хост)

| Параметр | Значение |
|----------|----------|
| Метод | `POST` |
| URL | Настроенный адрес (`ENGINE_WEBHOOK_URL` / `engine.webhook.url`); при отправке обрезаются пробелы по краям |
| `Content-Type` | `application/json` |
| Тело | UTF-8 JSON, сохранённый в outbox в момент события; при повторах те же **октеты** (тот же `eventId` в теле и заголовке) |
| Успех | HTTP **200–299** |
| Редиректы | Не выполняются |
| Таймаут | `engine.webhook.sender.request-timeout` (по умолчанию `PT10S`) на connect и запрос |

Если URL задан, а общий секрет пуст, HTTP не отправляется (попытка фиксируется как неуспешная). Сервис может стартовать с пустым URL; события всё равно сохраняются как `PENDING`, пока URL не настроят.

## 4. Заголовки запроса

| Заголовок | Значение |
|-----------|----------|
| `X-Webhook-Event-Id` | Та же строка, что JSON `eventId` |
| `X-Webhook-Signature` | `sha256=<hex>` (см. §5) |

## 5. Подпись (HMAC-SHA256)

Движок подписывает **сырые байты тела POST** (entity body), а не объект JSON после разбора.

- Алгоритм: HMAC-SHA256
- Ключ: UTF-8 байты `engine.webhook.secret` / `ENGINE_WEBHOOK_SECRET`
- Заголовок: литерал `sha256=` и digest в **нижнем регистре hex**

**Требование к хосту:** пересчитать HMAC по сырому телу с тем же секретом. Сравнивать ожидаемое значение заголовка в **константное время**. Отклонять запросы без подписи или с неверной подписью с HTTP **401**. Идемпотентность — по `eventId`, не по времени.

## 6. JSON-полезная нагрузка

### Правила сериализации

- Имена свойств — **camelCase**.
- `businessKey` и `tenantId` **пропускаются**, если null.
- `assignee` **всегда** присутствует; JSON `null`, если исполнитель не назначен.
- `candidateUsers` и `candidateGroups` — массивы JSON (возможен пустой `[]`). Значения из identity link типа CANDIDATE, при записи отсортированы по возрастанию.
- `eventId` — новая UUID-строка в момент события, не меняется при повторах доставки.
- `occurredAt` — момент UTC в ISO-8601 (дробная часть секунд может отличаться), например `2026-12-20T12:03:42.225152573Z`.
- `processDefinitionKey` — ключ определения BPMN-процесса (не id деплоя).
- `taskDefinitionKey` — id элемента BPMN userTask.

### Таблица полей

| Поле | Тип | Null в JSON | Примечание |
|------|-----|-------------|------------|
| `eventId` | string | нет | UUID |
| `eventType` | string | нет | `task.created` \| `task.assigned` \| `task.completed` |
| `taskId` | string | нет | id задачи Flowable |
| `processDefinitionKey` | string | нет | ключ процесса BPMN |
| `processInstanceId` | string | нет | |
| `businessKey` | string | пропуск, если null | business key процесса |
| `tenantId` | string | пропуск, если null | |
| `assignee` | string | допускается `null` | id пользователя на хосте |
| `candidateUsers` | string[] | нет | Может быть `[]` |
| `candidateGroups` | string[] | нет | Может быть `[]` |
| `taskDefinitionKey` | string | нет | id userTask в BPMN |
| `occurredAt` | string (instant) | нет | UTC ISO-8601 |

### Примеры

`task.created` (без business key и tenant):

```json
{"eventId":"3fc1e354-581f-4355-b88c-929a7fdc3877","eventType":"task.created","taskId":"task-99","processDefinitionKey":"orderFlow","processInstanceId":"pi-42","assignee":"alice","candidateUsers":[],"candidateGroups":[],"taskDefinitionKey":"review","occurredAt":"2026-12-20T11:30:45.123Z"}
```

`task.assigned` после unclaim (`assignee` null):

```json
{"eventId":"0b7c8a52-6d0e-4a3e-9f0c-5d0a7a2b9c11","eventType":"task.assigned","taskId":"task-1","processDefinitionKey":"proc","processInstanceId":"pi-1","assignee":null,"candidateUsers":[],"candidateGroups":[],"taskDefinitionKey":"work","occurredAt":"2026-12-20T11:30:45.123Z"}
```

## 7. Типы событий (кратко)

См. §2. Других типов вебхуков в этом сервисе нет.

## 8. Гарантии доставки и повторы

- Доставка **at-least-once**; возможны дубликаты.
- **Порядок событий на хост не гарантируется.** При сомнениях читайте состояние задач через REST Flowable, а не только порядок вебхуков.
- **Повторы:** после первой неудачной попытки до **5** повторов с паузами **1 с, 5 с, 30 с, 2 мин, 10 мин** перед попытками 2–6 (**6 попыток** всего). Затем строка outbox переходит в `EXHAUSTED`.
- Паузы задаются `ENGINE_WEBHOOK_RETRY_DELAYS` / `engine.webhook.retry.delays` (длительности через запятую). Длина списка — число повторов после первой попытки.
- Неудача: не-2xx, ошибки I/O, пустой секрет при доставке и т.п. Каждая попытка пишется в журнал попыток.

Фоновый отправитель опрашивает outbox с интервалом `engine.webhook.sender.poll-interval` (по умолчанию `PT1S`) и обрабатывает Due-строки `PENDING` пакетами.

## 9. Чеклист реализации на хосте

1. **Идемпотентность:** побочные эффекты не чаще одного раза на `eventId` (проверять заголовок и тело).
2. **Подпись:** проверять `X-Webhook-Signature` по сырому телу; отвечать **401**, если подписи нет или она неверна.
3. **Порядок:** не полагаться на порядок событий; при расхождениях — REST Flowable (например, запросы задач на `/process-api`).
4. **Страховочный опрос:** периодически получать список активных задач (рекомендуется **примерно раз в минуту** и **при старте хоста**), чтобы пропущенные или исчерпавшие повторы вебхуки не оставляли хост рассинхронизированным.

## 10. Хранение в движке (для операторов)

| Таблица | Назначение |
|---------|------------|
| `ENGINE_WEBHOOK_OUTBOX` | Тела вебхуков и состояние доставки |
| `ENGINE_WEBHOOK_ATTEMPT_JOURNAL` | Метаданные попыток (HTTP-код, ошибки, длительность) |

Значения `status` в outbox:

| Status | Смысл |
|--------|--------|
| `PENDING` | Ожидает доставки или повтора |
| `DELIVERED` | Успешно доставлено |
| `EXHAUSTED` | Попытки исчерпаны; строка **сохраняется**, пока администратор не разберётся вручную |

В сервисе **нет** HTTP admin API для повторной постановки в очередь. Администратор может смотреть `ENGINE_WEBHOOK_OUTBOX` и `ENGINE_WEBHOOK_ATTEMPT_JOURNAL` в БД; хост всё равно должен догонять состояние опросом задач.

При пустом `ENGINE_WEBHOOK_URL` HTTP не отправляется; события по-прежнему пишутся как `PENDING`.

Доставленные строки старше `ENGINE_WEBHOOK_RETENTION_DELIVERED` (по умолчанию `P7D`) удаляются по расписанию раз в час. `PENDING` и `EXHAUSTED` retention не удаляет.

## 11. Конфигурация

| Переменная окружения | Свойство Spring | По умолчанию | Роль |
|----------------------|-----------------|--------------|------|
| `ENGINE_WEBHOOK_URL` | `engine.webhook.url` | *(пусто)* | URL POST; пусто = без HTTP |
| `ENGINE_WEBHOOK_SECRET` | `engine.webhook.secret` | *(пусто)* | Секрет HMAC (нужен для успешной отправки при заданном URL) |
| `ENGINE_WEBHOOK_RETRY_DELAYS` | `engine.webhook.retry.delays` | `1s,5s,30s,2m,10m` | Паузы перед попытками 2–6 |
| `ENGINE_WEBHOOK_RETENTION_DELIVERED` | `engine.webhook.retention.delivered` | `P7D` | Удаление доставленных по возрасту |
| `ENGINE_WEBHOOK_SENDER_POLL_INTERVAL` | `engine.webhook.sender.poll-interval` | `PT1S` | Интервал опроса outbox |
| `ENGINE_WEBHOOK_SENDER_REQUEST_TIMEOUT` | `engine.webhook.sender.request-timeout` | `PT10S` | Таймаут connect и запроса |

При заданном URL он должен быть корректным **http** или **https** с хостом.

## 12. Связанная документация

- Обзор сервиса и учётные записи REST: [README.ru.md](../README.ru.md)
- Процессный REST Flowable для хоста: `/process-api` (те же HTTP Basic, что в README)
- Бриф: [аддон flowable-engine](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md)