package com.processing.e2e.scenarios;

import com.processing.e2e.scenarios.support.CardPolicy;
import com.processing.e2e.scenarios.support.E2eDb;
import com.processing.e2e.scenarios.support.E2eSupport;
import com.processing.e2e.scenarios.support.Evidence;
import com.processing.e2e.scenarios.support.GatewayApi;
import com.processing.e2e.scenarios.support.Notifications;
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
import static org.testng.Assert.assertTrue;

/**
 * SC-001. Покупка APPROVED.
 *
 * <p>Три звена: ответ ({@code 00}, rrn, authCode), данные (баланс уменьшился ровно на сумму,
 * резерв и счётчики лимитов) и асинхронный след (запись логгера, уведомление о резерве).</p>
 */
public class Sc001PurchaseApprovedTest {

    private static final String SCENARIO = "SC-001";
    private static final BigDecimal AMOUNT = new BigDecimal("1500");

    private String pan;
    private String stan;

    @BeforeClass
    public void createCard() {
        E2eSupport.awaitStack();
        pan = Responses.cardPan(GatewayApi.createCard(
                CardPolicy.BALANCE, CardPolicy.DAILY_LIMIT, CardPolicy.MONTHLY_LIMIT));
        stan = TestData.stan();
    }

    @Test
    public void approvedPurchaseReservesMoneyAndLeavesAsyncTrail() {
        Instant transmission = TestData.now();

        // OPERATE: покупка через Gateway
        Response response = GatewayApi.authorize(
                pan, stan, AMOUNT, TestData.terminalId(), TestData.merchantId(), transmission);
        Evidence.response(SCENARIO + " POST /api/transactions", response);

        // Звено 1 — ответ клиенту
        assertEquals(response.getStatusCode(), 200);
        assertEquals(response.jsonPath().getString("status"), "APPROVED");
        assertEquals(response.jsonPath().getString("responseCode"), "00");
        String rrn = Responses.rrn(response);
        assertNotNull(rrn, "APPROVED-ответ обязан содержать rrn");
        assertNotNull(Responses.authCode(response), "APPROVED-ответ обязан содержать authCode");
        assertEquals(response.jsonPath().getString("stan"), stan, "STAN в ответе должен совпадать с запросом");

        // Звено 2 — данные: баланс и резерв
        BigDecimal balance = CardPolicy.balance(pan);
        Evidence.state(SCENARIO + " availableBalance", "ожидание", "8500");
        Evidence.state(SCENARIO + " availableBalance", "факт", balance);
        E2eSupport.assertAmount(balance, "8500", "баланс после списания 1500 из 10000");
        E2eSupport.assertAmount(
                E2eDb.decimal("SELECT reservation_amount FROM reservations WHERE rrn = ?", rrn),
                "1500", "сумма резерва по rrn");
        E2eSupport.assertAmount(
                CardPolicy.dailyUsage(pan, TestData.usageDate(transmission)),
                "1500", "накопленный дневной лимит");

        // Звено 3 — асинхронный след: запись логгера
        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> assertNotNull(Responses.transactionByRrn(pan, rrn), "нет записи в логгере"));
        Map<String, Object> logged = Responses.transactionByRrn(pan, rrn);
        Evidence.state(SCENARIO + " logger", "transaction", logged);
        assertEquals(logged.get("status"), "APPROVED");
        assertEquals(logged.get("stan"), stan);

        // Звено 3 — асинхронный след: уведомление о резерве
        Notifications.awaitDelivered("CardServiceReserveEvent", pan, Duration.ofSeconds(30));
        Evidence.state(SCENARIO + " notification", "CardServiceReserveEvent",
                Notifications.outboxStatus("CardServiceReserveEvent", pan));
        assertTrue(Notifications.delivered("CardServiceReserveEvent", pan),
                "уведомление о резерве не дошло до notification-service");
    }
}
