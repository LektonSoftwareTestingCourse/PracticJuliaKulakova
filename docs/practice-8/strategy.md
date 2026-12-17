# Практика 8. Финальная тестовая стратегия СМП


## 1. Цель и сверка со стратегией практики 2

Объект тестирования — система обработки платежей: Gateway, Switch, Authorization, Card Management, Merchant Acquirer, Terminal Simulator, Transaction Logger, BIN Lookup, Notification Service, Web Dashboard, PostgreSQL и RabbitMQ.

Главная цель — убедиться в корректности принятия решений по транзакциям, сохранении денежных инвариантов (балансы, резервы, лимиты), согласованности данных и доставке асинхронных событий. Приоритет определяется последствиями ошибки для денег, данных и доступности системы, а не только количеством тестов или процентом покрытия.

Первоначальная [стратегия практики 2](../practice-2/test-strategy.md) предусматривала риск-ориентированное тестирование. По итогам курса:

| Приоритет из практики 2 | План | Фактический результат |
|---|---|---|
| P1 | Авторизация, лимиты, баланс, резервирование, карты | Unit-тесты бизнес-логики, [API-тестирование](../practice-5/api-test-report.md), E2E SC-001–SC-004. Обнаружены критические нарушения денежных инвариантов на сборке с дефектами. |
| P2 | Интеграции сервисов, rollback, журналирование, события | Результаты [интеграционных проверок практики 6](../practice-6/integration-test-report.md), E2E-проверки трёх звеньев, включая DLQ; обнаружены дефекты асинхронного следа и повторного rollback. |
| P3 | Gateway, симуляторы, поиск, Dashboard | Unit-проверки валидации и rate limiter, функциональные API-проверки; настроена наблюдаемость в CI и выполнен [нагрузочный smoke](load-report.md). |

В первоначальный объём не входило нагрузочное тестирование. В практике 8 область расширена до короткого smoke-прогона при штатной интенсивности 5 TPS, без поиска предела производительности, stress- и soak-тестирования.

Сохраняются исключения исходной стратегии: полноценный аудит безопасности (PIN/CVV/3-D Secure, защита чувствительных данных) и оценка дизайна, адаптивности и UX Dashboard. Проверки отдельных защитных механизмов, например маскирования данных, не равнозначны аудиту безопасности.

## 2. Карта покрытия

В карте приведены ссылки на конкретные тесты и отчёты. Сведения об интеграционных и API-проверках относятся к результатам соответствующих практик. Прочерк означает отсутствие отдельного доказательства на данном уровне, а не отсутствие функциональности. Нагрузочный smoke относится к цепочке штатной покупки, не к отказам или rollback.

| Требование / сервис | Unit | API | Integration | E2E | Нагрузка |
|---|---|---|---|---|---|
| Gateway: валидация, ограничения потока, доступность | [TransactionRequestValidatorTest](../../services/gateway/src/test/java/com/processing/gateway/validation/TransactionRequestValidatorTest.java), [InMemoryRateLimiterTest](../../services/gateway/src/test/java/com/processing/gateway/ratelimit/InMemoryRateLimiterTest.java), [LogDataMaskerTest](../../services/gateway/src/test/java/com/processing/gateway/logging/LogDataMaskerTest.java) | [TransactionValidationApiTest](../../services/api-tests/src/test/java/com/processing/apitests/TransactionValidationApiTest.java), [GatewayHealthApiTest](../../services/api-tests/src/test/java/com/processing/apitests/GatewayHealthApiTest.java) | — | [Sc001PurchaseApprovedTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc001PurchaseApprovedTest.java) | [Smoke: TPS и latency](load-report.md) |
| Switch: маршрутизация, нормализация и обработка зависимостей | [RoutingServiceTest](../../services/switch/src/test/java/com/processing/service/RoutingServiceTest.java), [RouteServiceTest](../../services/switch/src/test/java/com/processing/service/RouteServiceTest.java), [RouteControllerTest](../../services/switch/src/test/java/com/processing/controller/RouteControllerTest.java), [AuthorizationClientTest](../../services/switch/src/test/java/com/processing/service/AuthorizationClientTest.java), [AuthorizationRequestNormalizerTest](../../services/switch/src/test/java/com/processing/service/AuthorizationRequestNormalizerTest.java), [RetryFactoryTest](../../services/switch/src/test/java/com/processing/config/RetryFactoryTest.java), [CircuitBreakerFactoryTest](../../services/switch/src/test/java/com/processing/config/CircuitBreakerFactoryTest.java) | [InternalRouteAuthorizeApiTest](../../services/api-tests/src/test/java/com/processing/apitests/InternalRouteAuthorizeApiTest.java), [EndToEndChainApiTest](../../services/api-tests/src/test/java/com/processing/apitests/EndToEndChainApiTest.java) | [ChainAuthorizationIT](../../services/integration-tests/src/test/java/com/processing/integration/chain/ChainAuthorizationIT.java) | [Sc001PurchaseApprovedTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc001PurchaseApprovedTest.java), [Sc002InsufficientFundsTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc002InsufficientFundsTest.java), [Sc003LimitExceededTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java) | [Smoke: цепочка покупки](load-report.md) |
| Authorization: одобрение и отказы, баланс, статус и лимиты | [AuthServiceImplTest](../../services/authorization/src/test/java/com/processing/authorization/services/AuthServiceImplTest.java) | [TransactionApprovalApiTest](../../services/api-tests/src/test/java/com/processing/apitests/TransactionApprovalApiTest.java), [TransactionDeclineApiTest](../../services/api-tests/src/test/java/com/processing/apitests/TransactionDeclineApiTest.java) | [LimitUsageRepositoryIT](../../services/authorization/src/test/java/com/processing/authorization/repositories/LimitUsageRepositoryIT.java), [ChainAuthorizationIT](../../services/integration-tests/src/test/java/com/processing/integration/chain/ChainAuthorizationIT.java) | [Sc001PurchaseApprovedTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc001PurchaseApprovedTest.java), [Sc002InsufficientFundsTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc002InsufficientFundsTest.java), [Sc003LimitExceededTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java), [BR-001, BR-002](../practice-7/e2e-report.md) | [Smoke: успешные авторизации](load-report.md) |
| Card Management: создание карт, PAN, резервы, баланс | [CardTest](../../services/card-management/src/test/java/com/processing/cardmanagement/models/CardTest.java), [LuhnValidatorTest](../../services/card-management/src/test/java/com/processing/cardmanagement/services/LuhnValidatorTest.java), [ReservationTest](../../services/card-management/src/test/java/com/processing/cardmanagement/models/ReservationTest.java), [CardServiceImplTest](../../services/card-management/src/test/java/com/processing/cardmanagement/services/CardServiceImplTest.java) | [CardsApiTest](../../services/api-tests/src/test/java/com/processing/apitests/CardsApiTest.java), [CardGenerateApiTest](../../services/api-tests/src/test/java/com/processing/apitests/CardGenerateApiTest.java) | [CardRepositoryIT](../../services/card-management/src/test/java/com/processing/cardmanagement/repositories/CardRepositoryIT.java) | [Sc001PurchaseApprovedTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc001PurchaseApprovedTest.java), [Sc002InsufficientFundsTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc002InsufficientFundsTest.java) | [Smoke: пул карт](load-report.md) |
| Возврат средств и идемпотентность rollback | [ReservationTest](../../services/card-management/src/test/java/com/processing/cardmanagement/models/ReservationTest.java), [CardServiceImplTest](../../services/card-management/src/test/java/com/processing/cardmanagement/services/CardServiceImplTest.java) | — | — | [Sc004RollbackTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc004RollbackTest.java), [BR-004](../practice-7/e2e-report.md) | — |
| Transaction Logger: запись и поиск, отсутствие дубликатов, доставка отказов | [LoggerClientTest](../../services/switch/src/test/java/com/processing/service/LoggerClientTest.java) (клиент Switch) | [TransactionSearchApiTest](../../services/api-tests/src/test/java/com/processing/apitests/TransactionSearchApiTest.java), [InternalLogIdempotencyApiTest](../../services/api-tests/src/test/java/com/processing/apitests/InternalLogIdempotencyApiTest.java) | [PoisonMessageDlqIT](../../services/integration-tests/src/test/java/com/processing/integration/messaging/PoisonMessageDlqIT.java) | [Sc001PurchaseApprovedTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc001PurchaseApprovedTest.java), [Sc002InsufficientFundsTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc002InsufficientFundsTest.java), [Sc003LimitExceededTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java), [BR-003](../practice-7/e2e-report.md) | [SQL и сверка журнала](load-report.md) |
| RabbitMQ: доставка событий и DLQ | — | [AsyncEffectsApiTest](../../services/api-tests/src/test/java/com/processing/apitests/AsyncEffectsApiTest.java) | [PoisonMessageDlqIT](../../services/integration-tests/src/test/java/com/processing/integration/messaging/PoisonMessageDlqIT.java) | [Sc005PoisonMessageDlqTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc005PoisonMessageDlqTest.java) | [Состояние очередей](img/load-rabbitmq-management.png) |
| Notification Service / outbox: уведомление по результату резерва | — | [AsyncEffectsApiTest](../../services/api-tests/src/test/java/com/processing/apitests/AsyncEffectsApiTest.java) | — | [Sc001PurchaseApprovedTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc001PurchaseApprovedTest.java) | — |
| Merchant Acquirer: клиент сервиса | [MerchantAcquirerClientTest](../../services/switch/src/test/java/com/processing/service/MerchantAcquirerClientTest.java) (клиент Switch) | — | — | — | — |
| Terminal Simulator: генерация транзакций | — | [SimulatorApiTest](../../services/api-tests/src/test/java/com/processing/apitests/SimulatorApiTest.java) | — | — | [CSV клиентских метрик](../../client-load-results.csv), [отчёт](load-report.md) |
| Web Dashboard: данные и агрегации API | — | [DashboardApiTest](../../services/api-tests/src/test/java/com/processing/apitests/DashboardApiTest.java) | — | — | — |

BIN Lookup и вспомогательные E2E-тесты представлены в исходниках проекта: [BinLookupE2eTest](../../services/e2e-tests/src/test/java/com/processing/e2e/tests/BinLookupE2eTest.java), [NotificationServiceE2eTest](../../services/e2e-tests/src/test/java/com/processing/e2e/tests/NotificationServiceE2eTest.java), [RabbitMQAsyncE2eTest](../../services/e2e-tests/src/test/java/com/processing/e2e/tests/RabbitMQAsyncE2eTest.java). Они не включены в число пяти подтверждённых сценариев практики 7, поэтому отдельно не засчитываются как результаты этого прогона.

Источники результатов уровней: [API — практика 5](../practice-5/api-test-report.md), [Integration — практика 6](../practice-6/integration-test-report.md), [E2E — практика 7](../practice-7/e2e-report.md). Проверка отдельного метода не доказывает корректность всей межсервисной цепочки; поэтому наибольшая ценность сценариев E2E состоит в проверке ответа, данных и асинхронного следа одновременно.

## 3. Карта рисков

Оценки вероятности (В — высокая, С — средняя, Н — низкая) и влияния являются экспертными, а не измеренной частотой дефектов. Шкала: В = 3, С = 2, Н = 1. Приоритет определяется произведением вероятности и влияния. Влияние 3 означает потерю денег, нарушение финансовой целостности или критической доступности; 2 — существенную деградацию либо потерю наблюдаемости; 1 — локальное неудобство. Дефекты учебной сборки подтверждают чувствительность тестов к соответствующим нарушениям, но не означают, что эти дефекты присутствуют в штатной сборке.

| ID | Событие и последствия | Вероятность | Влияние | Оценка | Обоснование | Проверки и остаточный риск |
|---|---|:---:|:---:|:---:|---|---|
| R1 | При отказе 51 средства резервируются; баланс уходит в минус | В | В | 9 | Проверка баланса и изменение средств проходят через несколько сервисов; BR-001 воспроизведён. | [Sc002InsufficientFundsTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc002InsufficientFundsTest.java), [AuthServiceImplTest](../../services/authorization/src/test/java/com/processing/authorization/services/AuthServiceImplTest.java). Одиночный отказ проверен; конкурентные покупки не покрыты. |
| R2 | При отказе 61 изменяются лимиты, последующие покупки отклоняются ошибочно | В | В | 9 | Счётчики и решение об авторизации должны изменяться согласованно; BR-002 воспроизведён. | [Sc003LimitExceededTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java), [LimitUsageRepositoryIT](../../services/authorization/src/test/java/com/processing/authorization/repositories/LimitUsageRepositoryIT.java). Не доказана корректность параллельного изменения лимитов. |
| R3 | Повторный rollback возвращает деньги дважды | В | В | 9 | Повтор запроса реален при сетевых ошибках; BR-004 выявил повторное зачисление. | [Sc004RollbackTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc004RollbackTest.java). Последовательный повтор проверен; одновременные повторы остаются риском. |
| R4 | Ответ клиенту получен, но журнал не содержит транзакции | В | В | 9 | Асинхронная доставка независима от синхронного ответа; BR-003 показал потерю записи об отказе. | [Sc003LimitExceededTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java), [Sc005PoisonMessageDlqTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc005PoisonMessageDlqTest.java), [smoke](load-report.md). Длительные перебои и повторная доставка покрыты не полностью. |
| R5 | Неверная маршрутизация или сбой зависимости приводит к ошибочному решению/недоступности платежа | С | В | 6 | Switch зависит от нескольких сервисов и политик retry/circuit breaker. | [RoutingServiceTest](../../services/switch/src/test/java/com/processing/service/RoutingServiceTest.java), [AuthorizationClientTest](../../services/switch/src/test/java/com/processing/service/AuthorizationClientTest.java), [RetryFactoryTest](../../services/switch/src/test/java/com/processing/config/RetryFactoryTest.java), [CircuitBreakerFactoryTest](../../services/switch/src/test/java/com/processing/config/CircuitBreakerFactoryTest.java), [ChainAuthorizationIT](../../services/integration-tests/src/test/java/com/processing/integration/chain/ChainAuthorizationIT.java). Не все комбинации одновременных отказов проверены. |
| R6 | Под штатной нагрузкой растут задержки, очередь и число отказов | С | В | 6 | Производительность цепочки ограничена самым медленным ресурсом, ответ и доставка события разнесены во времени. | [Smoke 5 TPS](load-report.md). Пороги пройдены в исследованном режиме; запас мощности не установлен. |
| R7 | Повреждённое сообщение блокирует потребителя и последующие операции | С | В | 6 | Некорректное сообщение может многократно переобрабатываться и задерживать очередь. | [PoisonMessageDlqIT](../../services/integration-tests/src/test/java/com/processing/integration/messaging/PoisonMessageDlqIT.java), [Sc005PoisonMessageDlqTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc005PoisonMessageDlqTest.java). Проверен отдельный poison message, массовый поток не исследован. |
| R8 | Некорректный запрос или избыток запросов нарушают доступность внешнего API | С | С | 4 | Входная валидация и rate limiter имеют граничные условия. | [TransactionRequestValidatorTest](../../services/gateway/src/test/java/com/processing/gateway/validation/TransactionRequestValidatorTest.java), [InMemoryRateLimiterTest](../../services/gateway/src/test/java/com/processing/gateway/ratelimit/InMemoryRateLimiterTest.java), [TransactionValidationApiTest](../../services/api-tests/src/test/java/com/processing/apitests/TransactionValidationApiTest.java). Не проверен распределённый поток на пороге ограничителя. |

## 4. Сводка дефектов практики 7

Источник: [E2E-отчёт, сценарии и баг-репорты](../practice-7/e2e-report.md). На обычной сборке прошли все 5 сценариев. На специально подготовленной сборке с дефектами дважды воспроизведены падения трёх сценариев (SC-002, SC-003 и SC-004); оформлены четыре дефекта. SC-001 и SC-005 прошли оба прогона. Это проверка способности тестов обнаруживать дефекты, а не заключение о наличии этих ошибок в обычной сборке.

| Severity | Дефект | Сценарий | Звено | Ожидание → факт |
|---|---|---|---|---|
| Critical | BR-001: резервирование при недостатке средств | [Sc002InsufficientFundsTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc002InsufficientFundsTest.java) | Данные | Ответ DECLINED/51 корректен, но вместо баланса 1000 и отсутствия резерва получены баланс −4000, резерв 5000 и изменение лимитов. |
| Critical | BR-004: повторный rollback | [Sc004RollbackTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc004RollbackTest.java) | Ответ, данные, след | Повтор должен вернуть HTTP 409, баланс 10000 и одну запись rollback; фактически HTTP 200, баланс 11500 и две записи с одним RRN. |
| High | BR-002: изменение лимитов при отказе 61 | [Sc003LimitExceededTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java) | Данные | При отказе счётчики не должны изменяться; появились daily_amount и monthly_amount по 1500 при неизменном балансе. |
| High | BR-003: запись отказа отсутствует в журнале | [Sc003LimitExceededTest](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java) | Асинхронный след | Отказ 61 должен быть записан; запись с причиной EXCEEDS_AMOUNT_LIMIT не обнаружена в обоих прогонах. |

**Итого по severity:** Critical — 2, High — 2. **По звеньям:** ответ — 1, данные — 3, асинхронный след — 2 (BR-004 относится к нескольким звеньям, поэтому суммы по звеньям не равны числу дефектов).

Главный вывод: проверка одного кода ответа недостаточна. В BR-001 и BR-002 клиент получил правильный отказ, но состояние денежных данных нарушено; BR-003 обнаруживается при проверке доставки следа. Приоритет регрессии — денежные инварианты, идемпотентность и связь ответа с сохранёнными данными.

## 5. Метрики и отчётность

### 5.1. Allure и CI

Allure подключён к тестовым модулям, генерация и публикация HTML-отчётов выполняются в GitHub Actions. В CI отчёты доступны в разделе **Artifacts** на странице соответствующего запуска. Для истории предыдущих запусков предусмотрено восстановление и сохранение каталога history; графики Trend показывают результаты нескольких прогонов.

| Артефакт | Ссылка и подтверждение |
|---|---|
| CI java-services #54 | [Запуск #54](https://github.com/LektonSoftwareTestingCourse/PracticJuliaKulakova/actions/runs/50164619449): `allure-report-switch`, `allure-report-gateway`, `allure-report-authorization`, `allure-report-card-management` |
| История Allure Switch | [Trend Switch](img/allure-switch-trend.png), [локальный Allure](img/allure-switch-local.png) |
| E2E CI | [Запуск 2](https://github.com/LektonSoftwareTestingCourse/PracticJuliaKulakova/actions/runs/50167740683), [запуск 3](https://github.com/LektonSoftwareTestingCourse/PracticJuliaKulakova/actions/runs/50166372791), артефакт `allure-report-e2e` |
| История Allure E2E | [Trend E2E](img/allure-e2e-trend.png), [локальный Allure E2E](img/e2e-allure-local.png) |
| CI и конфигурация | [Workflow CI](../../.github/workflows/ci.yml), [Actions ветки practice-8](https://github.com/LektonSoftwareTestingCourse/PracticJuliaKulakova/actions?query=branch%3Apractice-8) |

Allure Trend Switch:

![История прогонов Switch](img/allure-switch-trend.png)

Allure Trend E2E:

![История E2E-прогонов](img/allure-e2e-trend.png)

В наборе Switch — 57 успешных тестов; E2E на штатной сборке — 5 из 5 успешных сценариев. По [отчёту практики 5](../practice-5/api-test-report.md) API-набор стабилен в трёх прогонах (121 из 121). Это показатели разных уровней и разных запусков: их нельзя складывать в показатель «процент покрытия требований».

### 5.2. Тренд branch coverage (JaCoCo)

Branch coverage = covered branches / (covered branches + missed branches) × 100%. Данные взяты из JaCoCo Job Summary трёх последовательных запусков CI. Отчёты доступны в артефактах `jacoco-report-gateway`, `jacoco-report-switch`, `jacoco-report-authorization`, `jacoco-report-card-management`.

| Прогон | Gateway | Switch | Authorization | Card Management | Terminal Simulator | Merchant Acquirer | Transaction Logger |
|---|---:|---:|---:|---:|---:|---|---|---|
| [#54](https://github.com/LektonSoftwareTestingCourse/PracticJuliaKulakova/actions/runs/50164619449) | 17,47% | 95,83% | 17,59% | 21,92% | н/д | н/д | н/д |
| #55 ([коммит прогона](https://github.com/LektonSoftwareTestingCourse/PracticJuliaKulakova/commit/5d3977b7d5a71880a8a8054375464eaedadcbd5f)) | 17,47% | 95,83% | 17,59% | 21,92% | н/д | н/д | н/д |
| #56 ([коммит прогона](https://github.com/LektonSoftwareTestingCourse/PracticJuliaKulakova/commit/87bb932fabe83ab640d69a82c188d765cbacf935)) | 17,47% | 95,83% | 17,59% | 21,92% | н/д | н/д | н/д |

| Модуль | Покрыто ветвей | Не покрыто | Всего | Покрытие |
|---|---:|---:|---:|---:|
| Gateway | 29 | 137 | 166 | 17,47% |
| Switch | 69 | 3 | 72 | 95,83% |
| Authorization | 19 | 89 | 108 | 17,59% |
| Card Management | 48 | 171 | 219 | 21,92% |
| Итого по четырём измеренным модулям | 165 | 400 | 565 | 29,20% |

«н/д» означает отсутствие сформированного отчёта, а не 0% покрытия. Для остальных сервисов в этой матрице отдельного значения покрытия также нет; итог нельзя переносить на всю СМП.

![Локальный отчёт JaCoCo Switch](img/jacoco-switch-local.png)

Тренд стабилен: изменение branch coverage между #54 и #56 равно 0 процентных пунктов во всех четырёх измеренных модулях. Настройка отчётности не изменила набор проверяемых ветвей. Switch превышает порог 70% и имеет только три непокрытые ветви. Наибольший объём непокрытых ветвей — Card Management (171), Gateway (137), Authorization (89). Особенно важны Authorization и Card Management, поскольку связаны с деньгами. Высокое покрытие Switch само по себе не доказывает корректность утверждений тестов: согласно закону Гудхарта, оптимизация только процента покрытия может маскировать слабую проверку бизнес-результатов. Четыре дефекта практики 7 показывают необходимость проверки состояния данных и следа независимо от покрытия ветвей.

### 5.3. Нагрузочный smoke

Подробные условия, команды, расчёты и скриншоты — в [load-report.md](load-report.md).

| Метрика | Порог | Факт | Вывод |
|---|---|---|---|
| Объём измерительной фазы | ≥ 500 | 1498 транзакций в каждом из двух прогонов | Достигнут |
| p95 клиент / сервер | < 2 с | 21,698 мс (клиент, прогон 2) / 25,06 мс (Gateway, прогон 1) | Пройден |
| Error rate | < 1% | 0% (1498 из 1498 ответов 00, прогон 2) | Пройден |
| Throughput | 5 TPS без провала | 4,9932 TPS (клиент, прогон 2); около 4,99 TPS (Gateway, прогон 1) | Соответствует заданию |
| Асинхронный след | Все записи доставлены, backlog не растёт монотонно | 1498 записей с 1498 уникальными STAN в PostgreSQL, все APPROVED; после прогона Ready/Unacked = 0 (прогон 1) | Пройден по наблюдаемому следу |

Стенд выдержал штатную интенсивность 5 TPS на протяжении пяти минут после разогрева. Клиентские и серверные замеры собраны в отдельных эквивалентных прогонах, поэтому не следует трактовать их разность как сетевую задержку. Данные не позволяют оценить максимальную пропускную способность.

## 6. Что осталось непроверенным

| Пробел | Почему | Остаточный риск |
|---|---|---|
| Одновременные запросы покупки/rollback по одной карте, гонки обновления баланса и лимитов | E2E-сценарии проверяют отдельные покупки и последовательный повтор; smoke использует штатный сценарий | Двойное резервирование или зачисление, превышение лимитов при конкуренции (R1–R3). |
| Длительная нагрузка, всплески, предел capacity, работа около порога 100 RPS | Практика требует короткого smoke, а не stress/soak; нагрузочный эксперимент ограничен ресурсами локального стенда | Насыщение CPU, пулов, рост задержек или накопление очереди вне проверенного режима (R6, R8). |
| Восстановление после длительной остановки логгера/брокера, массовые повторы и DLQ | Подтверждена обычная доставка и отдельный сценарий повреждённого сообщения; длительный отказ не моделировался в smoke | Потеря или дубль следа после восстановления, монотонный рост backlog (R4, R7). |
| Неизмеренные ветви Gateway, Authorization, Card Management и сервисы без отчётов JaCoCo | Текущие тесты покрывают выбранные функциональные сценарии; отчёты показывают существенные пробелы или отсутствие метрик | Скрытые ошибки в альтернативных путях, обработке исключений, граничных условиях (R1–R5, R8). |
| Комплексный security-аудит: чувствительные данные, PIN/CVV/3-D Secure | Исходное ограничение учебной системы; эти механизмы в проекте упрощены | Реальная защищённость платёжного контура не доказана. |
| Вёрстка, адаптивность и UX Dashboard; комплексная проверка периферийных сервисов | Меньший риск прямых денежных потерь; упор на обработку платежей | Ошибочное отображение данных, неудобство работы, отдельные функциональные проблемы периферии. |

## 7. Рекомендации

| Приоритет | Пробел / риск | Действие | Ожидаемый эффект |
|---|---|---|---|
| 1 | R1–R3: финансовые инварианты и идемпотентность | Добавить параметризованные тесты граничных значений (равно/меньше/больше баланса и лимита) и конкурентные покупки/повторные rollback; утверждать итоговый баланс, резервы, счётчики и число записей. | Раннее обнаружение гонок, двойных списаний и возвратов, ошибочного изменения лимитов. |
| 2 | R4, R7: потеря или дубль асинхронного следа | Проверять доставку всех разновидностей decline, остановку и восстановление потребителя, повторную публикацию с тем же идентификатором; сверять STAN/RRN и состояние DLQ. | Доказательство согласованности журнала, контролируемое восстановление и отсутствие дублей. |
| 3 | R5, R8: альтернативные пути и отказы зависимостей | Приоритизировать непокрытые ветви Authorization, Card Management и Gateway по денежному риску, добавить тесты timeout/retry и rate-limit вокруг границы, включить JaCoCo для модулей без отчётов при наличии тестов. | Больше проверенных критических путей, наблюдаемый прогресс без искусственной погони за процентом. |
| 4 | R6: неизвестен запас производительности | В отдельном эксперименте выполнить ступенчатые прогоны 5, 10, 25, 50 TPS с достаточным пулом карт, измерять клиент/сервер в одном интервале, CPU, пулы, lag и очередь; автоматизировать сверку по уникальному идентификатору и времени. | Определение начала деградации и локализация ограничивающего ресурса; воспроизводимая регрессия производительности. |

## 8. Итог

Базовые сценарии обработки платежей подтверждены на штатной сборке, а E2E-набор способен обнаруживать критические нарушения денежных инвариантов и асинхронной доставки. CI дополнен Allure с историей и JaCoCo-метриками, по которым виден стабильный тренд и конкретные пробелы. Нагрузочный smoke пройден при 5 TPS. Результат даёт основания для доверия к проверенным сценариям в зафиксированных условиях, но не является гарантией отсутствия дефектов или подтверждением готовности системы к произвольной нагрузке.
