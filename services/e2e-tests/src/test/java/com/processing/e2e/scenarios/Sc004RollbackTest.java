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

import static org.testng.Assert.assertEquals;

/**
 * SC-004. Возврат по {@code POST /api/cards/{pan}/rollback}.
 *
 * <p>Покупка → возврат: баланс восстановлен, резерв помечен {@code ROLLED_BACK}.
 * Повторный возврат по тому же rrn не возвращает деньги второй раз:
 * ожидается конфликт, а баланс и число возвратов остаются прежними.</p>
 */
public class Sc004RollbackTest {

    private static final String SCENARIO = "SC-004";
    private static final BigDecimal AMOUNT = new BigDecimal("1500");

    private String pan;
    private String rrn;

    @BeforeClass
    public void purchase() {
        E2eSupport.awaitStack();
        pan = Responses.cardPan(GatewayApi.createCard(
                CardPolicy.BALANCE, CardPolicy.DAILY_LIMIT, CardPolicy.MONTHLY_LIMIT));
        Instant transmission = TestData.now();
        Response purchase = GatewayApi.authorize(
                pan, TestData.stan(), AMOUNT, TestData.terminalId(), TestData.merchantId(), transmission);
        Evidence.response(SCENARIO + " покупка", purchase);
        assertEquals(purchase.jsonPath().getString("status"), "APPROVED", "подготовка: покупка должна пройти");
        rrn = Responses.rrn(purchase);
        E2eSupport.assertAmount(CardPolicy.balance(pan), "8500", "подготовка: баланс после покупки");
    }

    @Test
    public void rollbackRestoresBalanceAndIsNotAppliedTwice() {
        // Звено 1 + 2 — ответ возврата и восстановленный баланс
        Response rollback = GatewayApi.rollback(pan, rrn, AMOUNT);
        Evidence.response(SCENARIO + " первый rollback", rollback);
        assertEquals(rollback.getStatusCode(), 200, "первый возврат должен пройти");
        BigDecimal restored = CardPolicy.balance(pan);
        Evidence.state(SCENARIO + " availableBalance", "после первого rollback", restored);
        E2eSupport.assertAmount(restored, "10000", "баланс восстановлен полностью");

        assertEquals(
                E2eDb.text("SELECT status FROM reservations WHERE rrn = ?", rrn),
                "ROLLED_BACK", "резерв должен быть помечен ROLLED_BACK");
        assertEquals(
                E2eDb.count("SELECT COUNT(*) FROM reservation_rollbacks WHERE rrn = ?", rrn), 1L,
                "должен быть ровно один возврат по rrn");

        // Звено 2 — повторный возврат не двигает деньги
        Response second = GatewayApi.rollback(pan, rrn, AMOUNT);
        Evidence.response(SCENARIO + " повторный rollback", second);
        assertEquals(second.getStatusCode(), 409, "повтор по тому же rrn — конфликт, а не второй возврат");
        BigDecimal afterSecond = CardPolicy.balance(pan);
        Evidence.state(SCENARIO + " availableBalance", "после повторного rollback", afterSecond);
        E2eSupport.assertAmount(afterSecond, "10000", "повторный возврат не увеличивает баланс");
        assertEquals(
                E2eDb.count("SELECT COUNT(*) FROM reservation_rollbacks WHERE rrn = ?", rrn), 1L,
                "число возвратов по rrn не должно вырасти");

        // Звено 3 — асинхронный след: событие возврата доставлено в notification-service
        Notifications.awaitDelivered("CardServiceRollbackEvent", pan, Duration.ofSeconds(30));
        Evidence.state(SCENARIO + " notification", "CardServiceRollbackEvent",
                Notifications.outboxStatus("CardServiceRollbackEvent", pan));
        assertEquals(Notifications.outboxCount("CardServiceRollbackEvent", pan), 1L,
                "по карте должно быть ровно одно событие возврата, а не два");
    }
}
