[English](integration-test.md)

# Полноценный интеграционный тест (стаб «хоста»)

`StubHostEndToEndTest` поднимает реальный `FlowableEngineApplication` на **файловой H2** в каталоге JUnit `@TempDir`, управляет движком **только через REST с HTTP Basic** (как хост-приложение) и принимает вебхуки на локальный **JDK `HttpServer`** стаб «хоста» (`StubHostHttpServer`, путь `/webhook`, проверка HMAC, запись по tenant).

## Требования

- JDK **21**
- **Без Docker** для этого теста (только H2 в памяти или в файле)
- Файловая H2 во временном каталоге; стаб на `127.0.0.1` со случайным портом

## Что покрывается

1. Деплой BPMN и старт инстансов для tenant **alpha** / **beta** (общий business key, `tenantId` у деплоя и инстанса).
2. Вебхуки `task.created` с `tenantId` и корректной подписью HMAC.
3. Запросы задач по candidate group с изоляцией по tenant.
4. Claim, переназначение, unclaim, complete пользовательской задачи и вебхуки `task.assigned` / `task.completed`.
5. External worker: acquire / complete (alpha).
6. Корреляция сообщения только для alpha, пока beta ждёт на user task.
7. Dead letter: **403** для APP, move и complete под ADMIN.
8. Перезапуск движка на тех же файлах H2: alpha завершён, beta активен; проверка после рестарта (complete beta → вебхук + external worker job).
9. Устойчивость вебхуков: повторы после **503** с тем же телом; **lost ack** (500, затем дубликат **200**) без двойной обработки.

См. также: [host-rest-api.ru.md](host-rest-api.ru.md), [webhook-contract.ru.md](webhook-contract.ru.md).

## Запуск

Только этот тест:

```bash
./gradlew test --tests 'com.digitilius.flowable.StubHostEndToEndTest'
```

Полная проверка (как job **build** в CI):

```bash
./gradlew check
```

В CI на каждый push и pull request выполняется `./gradlew build` в job **build** (`.github/workflows/ci.yml`).