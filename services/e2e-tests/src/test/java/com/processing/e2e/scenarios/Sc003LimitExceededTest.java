package com.processing.e2e.scenarios;

import com.processing.e2e.scenarios.support.CardPolicy;
import com.processing.e2e.scenarios.support.E2eDb;
import com.processing.e2e.scenarios.support.E2eSupport;
import com.processing.e2e.scenarios.support.Evidence;
import com.processing.e2e.scenarios.support.GatewayApi;
import com.processing.e2e.scenarios.support.Responses;
import com.processing.e2e.scenarios.support.TestData;
import io.restassured.response.Response;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.awaitility.Awaitility.await;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;

/**
 * SC-003. Отказ 61 «превышен лимит».
 *
 * <p>Дневной лимит карты меньше суммы операции, а баланса хватает. Проверка лимита
 * в authorization выполняется до резерва, поэтому при отказе не меняются ни баланс,
 * ни счётчики {@code limit_usage}, ни резервы.</p>
 */
public class Sc003LimitExceededTest {

    private static final String SCENARIO = "SC-003";
    private static final BigDecimal BALANCE = new BigDecimal("10000");
    private static final BigDecimal DAILY_LIMIT = new BigDecimal("1000");
    private static final BigDecimal MONTHLY_LIMIT = new BigDecimal("100000");
    private static final BigDecimal AMOUNT = new BigDecimal("1500");

    private String pan;
    private String stan;

    @BeforeClass
    public void createCard() {
        E2eSupport.awaitStack();
        pan = Responses.cardPan(GatewayApi.createCard(BALANCE, DAILY_LIMIT, MONTHLY_LIMIT));
        stan = TestData.stan();
    }

    @Test
    public void exceededDailyLimitDeclinesWithoutTouchingBalanceAndCounters() {
        Instant transmission = TestData.now();

        Response response = GatewayApi.authorize(
                pan, stan, AMOUNT, TestData.terminalId(), TestData.merchantId(), transmission);
        Evidence.response(SCENARIO + " POST /api/transactions", response);

        // Звено 1 — ответ клиенту
        assertEquals(response.getStatusCode(), 200);
        assertEquals(response.jsonPath().getString("status"), "DECLINED");
        assertEquals(response.jsonPath().getString("responseCode"), "61");
        assertEquals(response.jsonPath().getString("declineReason"), "EXCEEDS_AMOUNT_LIMIT");

        // Звено 2 — данные: баланс, счётчики лимитов и резервы не изменились
        BigDecimal balance = CardPolicy.balance(pan);
        BigDecimal daily = CardPolicy.dailyUsage(pan, TestData.usageDate(transmission));
        Evidence.state(SCENARIO + " availableBalance", "ожидание", "10000");
        Evidence.state(SCENARIO + " availableBalance", "факт", balance);
        Evidence.state(SCENARIO + " daily_amount", "ожидание", "0 (нет записи)");
        Evidence.state(SCENARIO + " daily_amount", "факт", daily);

        E2eSupport.assertAmount(balance, "10000", "баланс при отказе 61 не меняется");
        assertEquals(CardPolicy.limitRows(pan), 0L,
                "при отказе 61 не должно появиться накопление в limit_usage");
        assertEquals(
                E2eDb.count("SELECT COUNT(*) FROM reservations WHERE pan = ?", pan), 0L,
                "при отказе 61 резерв не создаётся");

        // Звено 3 — асинхронный след: отказ залогирован с корректным кодом
        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() ->
                        assertNotNull(Responses.transactionByStan(pan, stan), "отказ не попал в логгер"));
        Map<String, Object> logged = Responses.transactionByStan(pan, stan);
        Evidence.state(SCENARIO + " logger", "declined transaction", logged);
        assertEquals(String.valueOf(logged.get("declineReason")), "EXCEEDS_AMOUNT_LIMIT");
    }
}
