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
import static org.testng.Assert.assertNull;

/**
 * SC-002. Отказ 51 «недостаточно средств».
 *
 * <p>Сумма больше доступного баланса: карта ACTIVE, поэтому отказ формирует
 * authorization на проверке баланса — до резерва и до счётчиков лимитов дело не доходит.</p>
 */
public class Sc002InsufficientFundsTest {

    private static final String SCENARIO = "SC-002";
    private static final BigDecimal BALANCE = new BigDecimal("1000");
    private static final BigDecimal AMOUNT = new BigDecimal("5000");

    private String pan;
    private String stan;

    @BeforeClass
    public void createCard() {
        E2eSupport.awaitStack();
        pan = Responses.cardPan(GatewayApi.createCard(
                BALANCE, CardPolicy.DAILY_LIMIT, CardPolicy.MONTHLY_LIMIT));
        stan = TestData.stan();
    }

    @Test
    public void insufficientFundsDeclinesWithoutReservationAndKeepsBalance() {
        Instant transmission = TestData.now();

        Response response = GatewayApi.authorize(
                pan, stan, AMOUNT, TestData.terminalId(), TestData.merchantId(), transmission);
        Evidence.response(SCENARIO + " POST /api/transactions", response);

        // Звено 1 — ответ клиенту
        assertEquals(response.getStatusCode(), 200, "бизнес-отказ идёт с HTTP 200 и доменным кодом");
        assertEquals(response.jsonPath().getString("status"), "DECLINED");
        assertEquals(response.jsonPath().getString("responseCode"), "51");
        assertEquals(response.jsonPath().getString("declineReason"), "INSUFFICIENT_FUNDS");
        assertNull(response.jsonPath().getString("rrn"), "у отказа не должно быть rrn");
        assertNull(response.jsonPath().getString("authCode"), "у отказа не должно быть authCode");

        // Звено 2 — данные: баланс и счётчики лимитов не изменились, резерва нет
        BigDecimal balance = CardPolicy.balance(pan);
        Evidence.state(SCENARIO + " availableBalance", "ожидание", "1000");
        Evidence.state(SCENARIO + " availableBalance", "факт", balance);
        E2eSupport.assertAmount(balance, "1000", "баланс при отказе 51 не меняется");
        assertEquals(CardPolicy.limitRows(pan), 0L,
                "отказ по балансу не должен создавать запись limit_usage");
        assertEquals(
                E2eDb.count("SELECT COUNT(*) FROM reservations WHERE pan = ?", pan), 0L,
                "отказ по балансу не должен создавать резерв");

        // Звено 3 — асинхронный след: отказ доехал до логгера с тем же stan и кодом
        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() ->
                        assertNotNull(Responses.transactionByStan(pan, stan), "отказ не попал в логгер"));
        Map<String, Object> logged = Responses.transactionByStan(pan, stan);
        Evidence.state(SCENARIO + " logger", "declined transaction", logged);
        assertEquals(logged.get("status"), "DECLINED");
        assertEquals(String.valueOf(logged.get("declineReason")), "INSUFFICIENT_FUNDS");
    }
}
