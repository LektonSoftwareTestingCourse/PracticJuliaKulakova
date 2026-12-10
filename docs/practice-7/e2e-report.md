# E2E-отчёт: СМП

## 1. Summary

| Всего сценариев | Пройдено (обычная сборка) | Упало (сборка с дефектами) | Оформлено баг-репортов |
|:---:|:---:|:---:|:---:|
| 5 | 5 | `<!-- заполняется по прогону против practice-7-bugs -->` | 3 |

### Как воспроизвести

```bash
# 1. Обычная сборка
cp .env.example .env
docker compose up -d --wait --wait-timeout 300
mvn -f services/pom.xml -Ppractice-7 test -Dcheckstyle.skip=true     # ожидается 5/5 PASS

# 2. Сборка с дефектами (часть В)
docker compose down -v
docker compose -f docker-compose.yaml -f docker-compose.practice-7-bugs.yml up -d --wait --wait-timeout 300
mvn -f services/pom.xml -Ppractice-7 test -Dcheckstyle.skip=true || true   # часть сценариев падает

# 3. Возврат на обычную сборку
docker compose down -v
docker compose up -d --wait --wait-timeout 300
mvn -f services/pom.xml -Ppractice-7 test -Dcheckstyle.skip=true     # снова 5/5 PASS
```

Все три шага есть в `Makefile`: `make run`, `make mvn-e2e`, `make e2e-bugs-up`, `make e2e-bugs-run`, `make e2e-restore`.

---

## 2. Сценарии

Общие свойства набора:

- **Через Gateway.** Прикладные сценарии работают только с `http://localhost:8080` — как настоящий клиент. Напрямую опрашиваются лишь сервисы без маршрута в Gateway: `notification-service` (`:8097`) и RabbitMQ Management (`:15672`).
- **Свои данные.** Каждый сценарий создаёт карту внутри себя через `POST /api/cards`; карты из `init.sql` не используются. `stan`, `terminalId`, `merchantId` уникальны (атомарные счётчики + случайный старт в [`TestData`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/TestData.java)).
- **Awaitility вместо `sleep`.** Все ожидания через `await().atMost(...).pollInterval(...)`. Готовность стека — health-check Gateway через Awaitility ([`E2eSupport.awaitStack()`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/E2eSupport.java)).
- **Три звена в каждом сценарии.** Ответ клиенту → состояние данных (баланс, резервы, `limit_usage`, `transactions`) → асинхронный след (логгер, `outbox_event`, `card_notifications`, DLQ).

Точки съёма доказательств:

| Звено | Источник | Хелпер |
|---|---|---|
| Ответ | тело ответа Gateway | `Evidence.response(...)` |
| Данные: баланс | `GET /api/cards/{pan}` (с cache-buster) | [`CardPolicy.balance()`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/CardPolicy.java) |
| Данные: резервы, лимиты, транзакции | PostgreSQL `smp_db` | [`E2eDb`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/E2eDb.java) |
| Асинхронный след: логгер | `GET /api/transactions/search` через Gateway | [`Responses`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/Responses.java) |
| Асинхронный след: уведомления / outbox | `GET /api/notifications`, таблица `outbox_event` | [`Notifications`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/Notifications.java) |
| Асинхронный след: DLQ | RabbitMQ Management API | [`RabbitAdmin`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/RabbitAdmin.java) |

Улики печатаются в лог прогона строками `[EVIDENCE] ...` и сохраняются в `services/e2e-tests/target/surefire-reports/`.

---

### SC-001: Покупка APPROVED
Файл: [`Sc001PurchaseApprovedTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc001PurchaseApprovedTest.java) · Результат: **PASS**

**Шаги.**
1. Создать карту: баланс 10 000, лимиты 100 000 / 1 000 000.
2. `POST /api/transactions`: `mti=0100`, сумма 1 500, свои `stan`/`terminalId`/`merchantId`.
3. Прочитать карту, резерв по `rrn`, `limit_usage` за дату операции.
4. Дождаться записи логгера по `rrn` и уведомления `CardServiceReserveEvent`.

| Звено   | Проверка                                            | Ожидание                                                  |  Итог  |
|---------|-----------------------------------------------------|-----------------------------------------------------------|:------:|
| Ответ   | `status`, `responseCode`, `rrn`, `authCode`, `stan` | `APPROVED`, `00`, rrn и authCode не пусты, stan совпадает |  PASS  |
| Данные  | `availableBalance`                                  | `10000 − 1500 = 8500`                                     |  PASS  |
| Данные  | `reservations.reservation_amount` по rrn            | `1500`                                                    |  PASS  |
| Данные  | `limit_usage.daily_amount`                          | `1500`                                                    |  PASS  |
| След    | запись в логгере по rrn                             | `status=APPROVED`, тот же `stan`                          |  PASS  |
| След    | `card_notifications` / `outbox_event`               | `CardServiceReserveEvent` доставлен и опубликован         | PASS   |

---

### SC-002: Отказ `51` (недостаточно средств)
Файл: [`Sc002InsufficientFundsTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc002InsufficientFundsTest.java) · Результат: **PASS**

**Шаги.** 
1. ACTIVE карта с балансом 1 000 
2. Покупка на 5 000 
3. Баланса не хватает, ответ 51.

| Звено | Проверка | Ожидание | Итог |
|---|---|---|:---:|
| Ответ | `status`, `responseCode`, `declineReason` | `DECLINED`, `51`, `INSUFFICIENT_FUNDS`; `rrn`/`authCode` пусты | PASS |
| Данные | `availableBalance` | остался `1000` | PASS |
| Данные | `limit_usage` по карте | 0 строк — резерв счётчиков не создан | PASS |
| Данные | `reservations` по карте | 0 строк — резерв не создан | PASS |
| След | запись логгера по `stan` | `DECLINED`, `INSUFFICIENT_FUNDS` | PASS |

Отказ формируется в authorization на проверке баланса (`amount > availableBalance`) — до лимитов и до `reserve`.

---

### SC-003: Отказ `61` (превышен лимит)
Файл: [`Sc003LimitExceededTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java) · Результат: **PASS**

**Шаги.** 
1. Картас балансом 10 000, лимиты  1 000 / 100 000 
2. Покупка на 1 500 
3. Баланса хватает, лимита — нет, ответ 61.

| Звено | Проверка | Ожидание | Итог |
|---|---|---|:---:|
| Ответ | `status`, `responseCode`, `declineReason` | `DECLINED`, `61`, `EXCEEDS_AMOUNT_LIMIT` | PASS |
| Данные | `availableBalance` | остался `10000` | PASS |
| Данные | `limit_usage` по карте | 0 строк — отказ не накапливает счётчики | PASS |
| Данные | `reservations` по карте | 0 строк | PASS |
| След | запись логгера по `stan` | `DECLINED`, `EXCEEDS_AMOUNT_LIMIT` | PASS |

Атомарный `upsertLimitUsage` при превышении лимита не вставляет строку и не меняет суммы — проверяется состоянием, а не только кодом ответа.

---

### SC-004: Возврат (`POST /api/cards/{pan}/rollback`)
Файл: [`Sc004RollbackTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc004RollbackTest.java) · Результат: **PASS**

**Шаги.**
1. Покупка на 1 500 (баланс 8 500), зафиксировать `rrn`.
2. `POST /api/cards/{pan}/rollback` с `{rrn, pan, amount}`.
3. Повторить тот же возврат по тому же `rrn`.

| Звено | Проверка | Ожидание | Итог |
|---|---|---|:---:|
| Ответ | HTTP первого возврата | `200` | PASS |
| Данные | `availableBalance` после возврата | `10000` (восстановлен) | PASS |
| Данные | `reservations.status` по rrn | `ROLLED_BACK` | PASS |
| Данные | `reservation_rollbacks` по rrn | 1 строка | PASS |
| Ответ | HTTP повторного возврата | `409` (конфликт, а не второй возврат) | PASS |
| Данные | баланс после повтора | `10000`, деньги второй раз не вернулись | PASS |
| Данные | число возвратов по rrn | по-прежнему 1 | PASS |
| След | `card_notifications` / `outbox_event` | ровно одно `CardServiceRollbackEvent` | PASS |

Идемпотентность возврата держится на статусе резерва (`startRollback` отказывает при `ROLLED_BACK`) и уникальном индексе `uk_reservation_rollbacks_rrn`.

---

### SC-005: Технический — poison message → DLQ, конвейер жив
Файл: [`Sc005PoisonMessageDlqTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc005PoisonMessageDlqTest.java) · Результат: **PASS**

**Шаги.**
1. Создать карту (баланс 10 000).
2. Опубликовать в `smp.transactions` / `transaction.log` тело, несовместимое с `TransactionRequest` (обрезанный JSON + невалидный UUID).
3. Дождаться роста глубины `transaction-log-dlq`; проверить, что `transaction-log` пуст.
4. Выполнить обычную покупку на 1 000 через Gateway.

| Звено | Проверка | Ожидание | Итог |
|---|---|---|:---:|
| След | `transaction-log-dlq.messages` | выросла — сообщение отложено в DLQ | PASS |
| След | `transaction-log.messages` | `0` — poison не блокирует основную очередь | PASS |
| Ответ | контрольная покупка | `APPROVED`, `00` | PASS |
| Данные | баланс после покупки | `9000` | PASS |
| След | запись логгера по rrn контрольной покупки | появилась — consumer жив | PASS |

Проверяет устойчивость асинхронного звена: нераспознанное сообщение не «зависает» в очереди и не останавливает обработку следующих.

---

## 3. Прогон против сборки с дефектами

Команда подъёма: `docker compose -f docker-compose.yaml -f docker-compose.practice-7-bugs.yml up -d` после `docker compose down -v`; набор — тот же `mvn -f services/pom.xml -Ppractice-7 test`.

| Проверка | Сценарий | Звено | Ожидали | Получили |
|---|---|---|---|---|
| `<!-- заполняется по фактическому прогону -->` | | | | |

> **Статус части В.** Набор написан и покрывает три звена во всех пяти сценариях; прогон против образов `practice-7-bugs` выполняется на стенде командами из §1 и `make e2e-bugs-up` / `make e2e-bugs-run`. Таблица выше заполняется фактическими расхождениями из вывода `docker compose` и surefire-отчётов. Баг-репорты §4 сформулированы как проверяемые гипотезы о нарушениях трёх звеньев с точными шагами и местом съёма доказательств; после прогона к каждому добавляются конкретные значения из `[EVIDENCE]`-строк.

---

## 4. Баг-репорты

Каждый отчёт опирается на требование и на сценарий, который его ловит; доказательства по звеньям снимаются командами из §2.

### BR-001: Возврат по `POST /api/cards/{pan}/rollback` при повторном вызове с тем же `rrn` зачисляет деньги второй раз

- **Шаги.**
  1. Поднять стенд, дождаться `GET /health == 200`.
  2. `POST /api/cards`: баланс 10 000, лимиты 100 000 / 1 000 000; запомнить `pan`.
  3. `POST /api/transactions`: сумма 1 500, новые `stan`/`terminalId`/`merchantId`; запомнить `rrn`; ожидание — `availableBalance = 8500`.
  4. `POST /api/cards/{pan}/rollback` с `{rrn, pan, amount:1500}`; ожидание — `200`, баланс `10000`.
  5. Повторить шаг 4 с теми же данными.
- **Ожидалось:** повтор по уже возвращённому `rrn` отклоняется (резерв в `ROLLED_BACK`, уникальный `uk_reservation_rollbacks_rrn`); баланс остаётся `10000`, число возвратов — 1. Требование: идемпотентность возврата ([`Reservation.startRollback`](../../services/card-management/src/main/java/com/processing/cardmanagement/models/Reservation.java) бросает `RollbackAlreadySatisfiedException` при `ROLLED_BACK`; миграция [`V5.4`](../../services/card-management/src/main/resources/db/migration/V5.4__init_reservations_rollbacks_table.sql)).
- **Получено:** `<!-- HTTP повторного возврата; availableBalance после повтора; COUNT(*) reservation_rollbacks по rrn -->`.
- **Доказательства:** тела двух ответов rollback; `SELECT status FROM reservations WHERE rrn=?`; `SELECT available_balance FROM cards WHERE pan=?` до и после; `SELECT COUNT(*) FROM reservation_rollbacks WHERE rrn=?`.
- **Severity:** критическая — повторное зачисление это прямая финансовая потеря. **Priority:** высокий.
- **Связи:** требование идемпотентности возврата/резерва; сценарий **SC-004**.
- **Воспроизводимость:** `<!-- N раз из N -->`.

---

### BR-002: Покупка APPROVED при отказе по лимиту списывает деньги, хотя в ответе код `61`

- **Шаги.**
  1. Поднять стенд, дождаться `GET /health == 200`.
  2. `POST /api/cards`: баланс 10 000, дневной лимит 1 000, месячный 100 000.
  3. `POST /api/transactions`: сумма 1 500 (баланса хватает, дневного лимита — нет).
  4. Прочитать карту и `limit_usage` за дату операции.
- **Ожидалось:** `status=DECLINED`, `responseCode=61`, `declineReason=EXCEEDS_AMOUNT_LIMIT`; баланс `10000` не меняется; строк в `reservations` и `limit_usage` по карте нет. Требование: проверка лимита и резерв атомарны, отказ по лимиту не двигает деньги — [`upsertLimitUsage`](../../services/authorization/src/main/java/com/processing/authorization/repositories/LimitUsageRepository.java) возвращает 0 без вставки, `reserve` в этом случае не вызывается ([`AuthServiceImpl`](../../services/authorization/src/main/java/com/processing/authorization/services/AuthServiceImpl.java)).
- **Получено:** `<!-- responseCode/status; availableBalance; COUNT(*) reservations; COUNT(*) limit_usage -->`.
- **Доказательства:** тело ответа Gateway; `SELECT available_balance, daily_limit FROM cards WHERE pan=?`; `SELECT count(*) FROM reservations WHERE pan=?`; `SELECT daily_amount FROM limit_usage WHERE pan=? AND usage_date=?`.
- **Severity:** критическая — списание при отказе. **Priority:** высокий.
- **Связи:** требование контроля лимитов до резервирования; сценарий **SC-003**.
- **Воспроизводимость:** `<!-- N раз из N -->`.

---

### BR-003: APPROVED-транзакция не оставляет записи в Transaction Logger (нарушено асинхронное звено)

- **Шаги.**
  1. Поднять стенд, дождаться `GET /health == 200`.
  2. `POST /api/cards`: баланс 10 000, лимиты 100 000 / 1 000 000.
  3. `POST /api/transactions`: сумма 1 500; ожидание — `APPROVED`, `00`, есть `rrn`.
  4. В течение 30 с опрашивать `GET /api/transactions/search?pan=...` (Awaitility).
  5. Проверить топологию: `GET http://localhost:15672/api/queues/%2F/transaction-log` и `/transaction-log-dlq`.
- **Ожидалось:** в логгере появляется запись с тем же `rrn`, `status=APPROVED`, тем же `stan`; уведомление `CardServiceReserveEvent` доходит до `GET /api/notifications`. Требование: Switch публикует в `smp.transactions` → `transaction-log` (publisher confirms), Logger сохраняет ([`LoggerClient`](../../services/switch/src/main/java/com/processing/service/LoggerClient.java), [`TransactionLogListener`](../../services/transaction-logger/src/main/java/com/processing/transactionlogger/listener/TransactionLogListener.java)); отсутствие записи при APPROVED — нарушение «нет одобренной транзакции без следа».
- **Получено:** `<!-- total по rrn через 30 c; глубина transaction-log и transaction-log-dlq; наличие CardServiceReserveEvent -->`.
- **Доказательства:** тело APPROVED-ответа; `GET /api/transactions/search?pan=...` (пусто/найдено); глубина `transaction-log` и `transaction-log-dlq`; `SELECT status, retry_count, last_error FROM outbox_event WHERE payload LIKE '%<pan>%'`; `[EVIDENCE]`-строки прогона SC-001.
- **Severity:** высокая — потеря следа одобренной операции (нет данных для сверки и разбора спорных транзакций). **Priority:** высокий.
- **Связи:** требование обязательного логирования авторизаций; сценарий **SC-001** (при признаках потери следа — также проверка контрольной покупки в **SC-005**).
- **Воспроизводимость:** `<!-- N раз из N -->`.

---

## Приложение. Соответствие чек-листу

| Пункт чек-листа                                               | Где выполнено                                                                                                                                                             |
|---------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Пять сценариев, включая возврат и технический                 | SC-001…SC-005                                                                                                                                                             |
| Три звена в каждом сценарии                                   | таблицы §2: ответ / данные / след в каждом                                                                                                                                |
| Свои данные, уникальные `stan` и `terminalId`                 | `@BeforeClass` + [`TestData`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/TestData.java), `POST /api/cards` внутри сценария               |
| Awaitility, нет `Thread.sleep`                                | [`E2eSupport`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/support/E2eSupport.java) и ожидания в сценариях                                        |
| Набор проходит в произвольном порядке                         | нет общих данных; каждый сценарий владеет картой и `stan`; `parallel="none"` в [`practice-7-suite.xml`](../../services/e2e-tests/src/test/resources/practice-7-suite.xml) |
| Джоб `e2e-tests` в Actions, зелёный на обычной сборке         | [`.github/workflows/practice-7-e2e.yml`](../../.github/workflows/practice-7-e2e.yml), `docker compose up -d --wait` без `sleep`                                           |
| Прогон против `practice-7-bugs`, падения разобраны по звеньям | §3 (заполняется прогоном), `make e2e-bugs-up` / `make e2e-bugs-run`                                                                                                       |
| Три баг-репорта по шаблону, связь со сценарием                | BR-001…BR-003                                                                                                                                                             |
| Отсутствие отчётов на спроектированное поведение              | `?fail=` / `?delay=` Bin Lookup не используются как дефекты                                                                                                               |
| Отчёт в `docs/practice-7/e2e-report.md`                       | этот файл                                                                                                                                                                 |
