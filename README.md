# flowable-engine

Внешний движок процессов Digitilius — отдельный сервис. Наша сборка, а не форк: Spring Boot 4 (Java 21) со стандартным Flowable OSS 8 REST-стартером, свой Docker-образ и своя база PostgreSQL. Глобальный слушатель событий Flowable шлёт вебхуки хозяину о создании, назначении и завершении задач; служебные шаги хозяин забирает как external worker. Движок ничего не знает о предметной области приложения-хозяина; REST закрыт учётными записями приложения и администраторов.

Образ публикуется в GHCR: `ghcr.io/digitilius/flowable-engine`, версии фиксированы.

Дизайн и бриф: [digitilius/editorial-lab](https://github.com/digitilius/editorial-lab), [бриф сервиса движка](https://github.com/digitilius/editorial-lab/blob/main/docs/architecture/addons/flowable-engine.md).

Лицензия: Apache 2.0.
