# E2E-отчёт: СМП

## 1. Summary

| Всего сценариев | Пройдено (обычная сборка) | Упало (сборка с дефектами) | Оформлено баг-репортов |
|:---:|:---:|:---:|:---:|
| 5 | 5 | 3 (в двух прогонах) | 4 |

### Как воспроизвести

```bash
# 1. Обычная сборка
cp .env.example .env
docker compose up -d --wait --wait-timeout 300
mvn -f services/pom.xml -Ppractice-7 test -Dcheckstyle.skip=true     # ожидается 5/5 PASS

# 2. Сборка с дефектами (часть В)
# pull обязателен: без него compose соберёт образы practice-7-bugs из локального бездефектного кода
docker compose down -v
docker compose -f docker-compose.yaml -f docker-compose.practice-7-bugs.yml pull authorization card-management switch
docker compose -f docker-compose.yaml -f docker-compose.practice-7-bugs.yml up -d --wait --wait-timeout 300
mvn -f services/pom.xml -Ppractice-7 test -Dcheckstyle.skip=true || true   # 3 сценария падают — это находки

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
Файл: [`Sc001PurchaseApprovedTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc001PurchaseApprovedTest.java) · Результат: **PASS** (обычная сборка; сборка с дефектами — PASS 2/2)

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

На сборке с дефектами: `APPROVED/00`, баланс `8500`, резерв `1500 RESERVED`, запись в логгере, уведомление `PROCESSED` — `[EVIDENCE] SC-001` прогона от 21:08 UTC.

---

### SC-002: Отказ `51` (недостаточно средств)
Файл: [`Sc002InsufficientFundsTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc002InsufficientFundsTest.java) · Результат: **PASS** (обычная сборка) / **FAIL** на сборке с дефектами (BR-001)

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

На сборке с дефектами ответ корректен (`DECLINED/51`), но `availableBalance = −4000`, создан резерв и счётчики — см. §3 и BR-001.

---

### SC-003: Отказ `61` (превышен лимит)
Файл: [`Sc003LimitExceededTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc003LimitExceededTest.java) · Результат: **PASS** (обычная сборка) / **FAIL** на сборке с дефектами (BR-002, BR-003)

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

На сборке с дефектами: ответ и баланс корректны, но появляется строка `limit_usage` (BR-002); проверка следа остановилась на ассерте данных, отсутствие записи в логгере зафиксировано SQL-снимком (BR-003).

---

### SC-004: Возврат (`POST /api/cards/{pan}/rollback`)
Файл: [`Sc004RollbackTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc004RollbackTest.java) · Результат: **PASS** (обычная сборка) / **FAIL** на сборке с дефектами (BR-004)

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

Идемпотентность возврата держится на статусе резерва (`startRollback` отказывает при `ROLLED_BACK`) и уникальном индексе `uk_reservation_rollbacks_rrn`; на обычной сборке подтверждена телом ответа `409 {"error":"RollbackAlreadySatisfiedException", ...}`.

---

### SC-005: Технический — poison message → DLQ, конвейер жив
Файл: [`Sc005PoisonMessageDlqTest`](../../services/e2e-tests/src/test/java/com/processing/e2e/scenarios/Sc005PoisonMessageDlqTest.java) · Результат: **PASS** (обычная сборка; сборка с дефектами — PASS во втором прогоне)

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

Проверяет устойчивость асинхронного звена: нераспознанное сообщение не «зависает» в очереди и не останавливает обработку следующих. На сборке с дефектами: `[EVIDENCE] SC-005 DLQ | глубина=1`, контрольная покупка `APPROVED/00`, запись в логгере есть.

---

## 3. Прогон против сборки с дефектами

Первый и второй прогон дали три падения по звеньям данных

| Проверка                                 | Сценарий | Звено               | Ожидали                                               | Получили                                                                                                                 |
|------------------------------------------|----------|---------------------|-------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------|
| BR-001: баланс и резерв при отказе `51`  | SC-002   | Данные              | `DECLINED/51`, баланс `1000`, резерва и счётчиков нет | `DECLINED/51`, `availableBalance = −4000`; резерв `RESERVED 5000` (rrn `634400000004`); `limit_usage` 5000.00            |
| BR-002: счётчики лимитов при отказе `61` | SC-003   | Данные              | `DECLINED/61`, `limit_usage` — 0 строк                | `DECLINED/61`, баланс не изменился, но появилась строка `limit_usage` c `daily_amount=1500.00`, `monthly_amount=1500.00` |
| BR-003: запись отказа `61` в журнале     | SC-003   | Асинхронный след    | отказ `61` появляется в логгере                       | `SELECT ... WHERE decline_reason='EXCEEDS_AMOUNT_LIMIT'` → **0 строк** в обоих прогонах                                  |
| BR-004: повторный возврат по rrn         | SC-004   | Ответ, данные, след | повтор → `409`, баланс `10000`, одна запись возврата  | повтор → `200`, баланс `11500`, **две** записи `reservation_rollbacks` с одним rrn                                       |

SC-001 и SC-005 прошли в обоих прогонах (SC-005: глубина `transaction-log-dlq` = 1, контрольная покупка `APPROVED/00`).

Снимки БД после прогонов (PostgreSQL `smp_db`):

```text
reservations (фрагмент):
  pan              | rrn          | reservation_amount | status
  4000009663092677 | 634400000004 | 5000               | RESERVED     <- карта отказа 51 (прогон 2)
  4000008119225840 | 634400000005 | 1500               | ROLLED_BACK  <- карта SC-004 (прогон 2)
  4000007644132737 | 634400000001 | 5000               | RESERVED     <- карта отказа 51 (прогон 1)

limit_usage (фрагмент):
  pan              | usage_date | daily_amount | monthly_amount
  4000006938946612 | 2026-12-10 | 1500.00      | 1500.00        <- карта отказа 61 (прогон 2)
  4000004184247173 | 2026-12-10 | 1500.00      | 1500.00        <- карта отказа 61 (прогон 1)

reservation_rollbacks:
  pan              | rrn          | rollback_amount
  4000008119225840 | 634400000005 | 1500             <- две строки с одним rrn (прогон 2)
  4000008119225840 | 634400000005 | 1500
  4000009031876793 | 634400000002 | 1500             <- и здесь две (прогон 1)
  4000009031876793 | 634400000002 | 1500

transactions WHERE decline_reason = 'EXCEEDS_AMOUNT_LIMIT': 0 rows
```

---

## 4. Баг-репорты

Все дефекты воспроизведены на сборке `practice-7-bugs` (Gateway `http://localhost:8080`), по два прогона каждый. Доказательства — строки `[EVIDENCE]` прогонов (`services/e2e-tests/target/surefire-reports/`) и SQL-снимки из §3.

### BR-001: Authorization при отказе `51` (недостаточно средств) списывает сумму и создаёт резерв

- **Шаги.**
  1. Поднять сборку `practice-7-bugs`, дождаться `GET /health == 200`.
  2. `POST /api/cards`: баланс 1 000, лимиты 100 000 / 1 000 000 → PAN `4000009663092677` (прогон 2; в прогоне 1 — `4000007644132737`).
  3. `POST /api/transactions`: `mti=0100`, сумма 5 000, `stan=669777` → ответ `DECLINED/51`.
  4. `GET /api/cards/{pan}` — `availableBalance`.
  5. SQL-снимки `reservations` и `limit_usage` по карте.
- **Ожидалось:** баланс остаётся `1000`; строк в `reservations` и `limit_usage` нет — резерв и счётчики создаются только при успешной авторизации. Требование: [ТЗ Authorization](../../tz/04-authorization.md), [`AuthServiceImpl`](../../services/authorization/src/main/java/com/processing/authorization/services/AuthServiceImpl.java) резервирует после успешных проверок.
- **Получено:** HTTP 200, `DECLINED/51`, `rrn=null`, `authCode=null`; `availableBalance = −4000` (уменьшен ровно на сумму запроса); в БД резерв `RESERVED 5000` по rrn `634400000004` и строка `limit_usage` с `daily_amount = 5000.00`, `monthly_amount = 5000.00`.
- **Доказательства:** `[EVIDENCE] SC-002` (тело ответа; баланс ожидание `1000` / факт `−4000`); SQL-снимки `reservations` и `limit_usage` из §3; PAN `4000009663092677`, `stan 669777`, rrn резерва `634400000004`, время `2026-12-10T21:08:03Z`.
- **Severity:** критическая — отклонённая покупка блокирует средства и уводит доступный баланс в минус.   
- **Priority:** высокий — воспроизводится обычной попыткой покупки без средств.
- **Связи:** требование «резерв только при успешной авторизации» ([tz/04-authorization.md](../../tz/04-authorization.md)); сценарий **SC-002**.
- **Воспроизводимость:** 2 из 2.

---

### BR-002: Authorization при отказе `61` (превышен дневной лимит) расходует счётчики лимитов

- **Шаги.**
  1. Поднять сборку `practice-7-bugs`, дождаться `GET /health == 200`.
  2. `POST /api/cards`: баланс 10 000, дневной лимит 1 000, месячный 100 000 → PAN `4000006938946612` (прогон 2; в прогоне 1 — `4000004184247173`); убедиться, что `limit_usage` по карте пуст.
  3. `POST /api/transactions`: `mti=0100`, сумма 1 500, `stan=669778` → ответ `DECLINED/61`.
  4. Сравнить баланс и `limit_usage` с состоянием до операции.
- **Ожидалось:** HTTP 200, `DECLINED/61`; баланс `10000` не меняется; строк в `reservations` и `limit_usage` нет — отказ по лимиту не накапливает счётчики. Требование: атомарный `upsertLimitUsage` возвращает 0 без вставки ([`LimitUsageRepository`](../../services/authorization/src/main/java/com/processing/authorization/repositories/LimitUsageRepository.java), [ТЗ Authorization](../../tz/04-authorization.md)).
- **Получено:** HTTP 200, `DECLINED/61`, `rrn=null`, `authCode=null`; `availableBalance = 10000` (корректно); при этом в `limit_usage` появилась строка с `daily_amount = 1500.00` и `monthly_amount = 1500.00`.
- **Доказательства:** `[EVIDENCE] SC-003` (тело ответа; `daily_amount` ожидание `0 (нет записи)` / факт `1500.00`); SQL-снимок `limit_usage` из §3; PAN `4000006938946612`, `stan 669778`.
- **Severity:** высокая — отказ расходует лимит карты и может привести к отказу следующей допустимой покупки. 
- **Priority:** высокий.
- **Связи:** требование контроля лимитов до резервирования ([tz/04-authorization.md](../../tz/04-authorization.md)); сценарий **SC-003**.
- **Воспроизводимость:** 2 из 2.

---

### BR-003: Transaction Logger не сохраняет отказ `61` (EXCEEDS_AMOUNT_LIMIT)

- **Шаги.**
  1. Выполнить операцию из BR-002 (отказ `61` по карте с дневным лимитом 1 000).
  2. В течение 30 с опрашивать `GET /api/transactions/search?pan=...` (в сценарии — через Awaitility).
  3. Снять SQL-снимок: `SELECT ... FROM transactions WHERE decline_reason = 'EXCEEDS_AMOUNT_LIMIT'`.
- **Ожидалось:** в логгере появляется запись `DECLINED` с исходными PAN, STAN, суммой и причиной `EXCEEDS_AMOUNT_LIMIT` — как для отказа `51` и успешных покупок. Требование: Switch публикует транзакцию с итогом авторизации, Logger сохраняет ([`LoggerClient`](../../services/switch/src/main/java/com/processing/service/LoggerClient.java), [`TransactionLogListener`](../../services/transaction-logger/src/main/java/com/processing/transactionlogger/listener/TransactionLogListener.java), [ТЗ Transaction Logger](../../tz/08-transaction-logger.md)).
- **Получено:** SQL-снимок вернул **0 строк** с `decline_reason='EXCEEDS_AMOUNT_LIMIT'` за оба прогона — записи отказа `61` в журнале нет; успешные покупки (`APPROVED`) в тех же прогонах логируются.
- **Доказательства:** ответ `DECLINED/61` из `[EVIDENCE] SC-003`; SQL-снимок `transactions WHERE decline_reason='EXCEEDS_AMOUNT_LIMIT'` → `0 rows` (§3); записи `APPROVED` в `[EVIDENCE] SC-001`/`SC-005` тех же прогонов.
- **Severity:** высокая — у операции нет асинхронного следа: оператор не может найти отказ по идентификаторам, разбир спорную ситуацию нечем. 
- **Priority:** средний.
- **Связи:** требование обязательного логирования транзакций ([tz/08-transaction-logger.md](../../tz/08-transaction-logger.md)); сценарий **SC-003** (звено 3).
- **Воспроизводимость:** 2 из 2 (0 записей в обоих прогонах).

---

### BR-004: Card-management при повторном rollback по тому же RRN зачисляет сумму повторно

- **Шаги.**
  1. Поднять сборку `practice-7-bugs`, дождаться `GET /health == 200`.
  2. `POST /api/cards`: баланс 10 000, лимиты 100 000 / 1 000 000 → PAN `4000008119225840` (прогон 2).
  3. `POST /api/transactions`: сумма 1 500, `stan=669779` → `APPROVED/00`, rrn `634400000005`, баланс `8500`.
  4. `POST /api/cards/{pan}/rollback` с `{rrn, pan, amount:1500}` → `200`, баланс `10000`, резерв `ROLLED_BACK`.
  5. Повторить шаг 4 с теми же данными.
- **Ожидалось:** повтор возвращает `409` (`RollbackAlreadySatisfiedException`), баланс остаётся `10000`, по rrn — одна запись `reservation_rollbacks`. Требование: идемпотентность возврата — уникальный индекс `uk_reservation_rollbacks_rrn` ([`V5.4`](../../services/card-management/src/main/resources/db/migration/V5.4__init_reservations_rollbacks_table.sql), [`Reservation.startRollback`](../../services/card-management/src/main/java/com/processing/cardmanagement/models/Reservation.java), [ТЗ Card Management](../../tz/05-card-management.md)).
- **Получено:** повтор вернул **HTTP 200**; `availableBalance = 11500` (+1 500); в `reservation_rollbacks` — **две** записи по rrn `634400000005` с `rollback_amount = 1500` каждая.
- **Доказательства:** `[EVIDENCE] SC-004` (оба тела rollback-ответов: баланс `10000` → `11500`); SQL-снимок `reservation_rollbacks` из §3 (4 строки за два прогона — по две на каждый rrn); PAN `4000008119225840`, rrn `634400000005`, `stan 669779`.
- **Severity:** критическая — повтор запроса (например, при сетевом сбое) зачисляет клиенту сумму сверх исходного баланса. 
- **Priority:** высокий.
- **Связи:** требование идемпотентности возврата по RRN ([tz/05-card-management.md](../../tz/05-card-management.md)); сценарий **SC-004**.
- **Воспроизводимость:** 2 из 2.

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
| Прогон против `practice-7-bugs`, падения разобраны по звеньям | §3: 3 падения в двух прогонах (2/2), таблица по звеньям и снимки БД                                                                                                       |
| Баг-репорты по шаблону (≥3), связь со сценарием               | BR-001…BR-004, каждый 2 из 2 с `[EVIDENCE]` и SQL-снимками                                                                                                                |
| Каждый баг-репорт воспроизводится, не описывает спроектированное поведение | все BR — на сборке `practice-7-bugs`; `?fail=` / `?delay=` Bin Lookup не используются как дефекты                                                          |
| Отчёт в `docs/practice-7/e2e-report.md`                       | этот файл                                                                                                                                                                 |
