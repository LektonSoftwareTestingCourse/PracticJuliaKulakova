package com.processing.e2e.scenarios;

import com.processing.e2e.scenarios.support.CardPolicy;
import com.processing.e2e.scenarios.support.E2eSupport;
import com.processing.e2e.scenarios.support.Evidence;
import com.processing.e2e.scenarios.support.GatewayApi;
import com.processing.e2e.scenarios.support.RabbitAdmin;
import com.processing.e2e.scenarios.support.Responses;
import com.processing.e2e.scenarios.support.TestData;
import io.restassured.response.Response;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.awaitility.Awaitility.await;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;

/**
 * SC-005. Технический сценарий: poison message → DLQ, конвейер остаётся живым.
 *
 * <p>В очередь {@code transaction-log} публикуется тело, которое consumer не может
 * разобрать. Ожидание: сообщение уходит в {@code transaction-log-dlq} (а не крутится
 * в основной очереди бесконечно), основная очередь остаётся пустой, а следующая
 * нормальная покупка через Gateway по-прежнему проходит и логируется.</p>
 */
public class Sc005PoisonMessageDlqTest {

    private static final String SCENARIO = "SC-005";
    private static final BigDecimal CONTROL_AMOUNT = new BigDecimal("1000");

    private String pan;

    @BeforeClass
    public void createCard() {
        E2eSupport.awaitStack();
        pan = Responses.cardPan(GatewayApi.createCard(
                CardPolicy.BALANCE, CardPolicy.DAILY_LIMIT, CardPolicy.MONTHLY_LIMIT));
    }

    @Test
    public void poisonMessageGoesToDlqAndPipelineStaysAlive() {
        int dlqBefore = RabbitAdmin.depth(RabbitAdmin.TRANSACTION_DLQ);

        // OPERATE: тело, несовместимое с TransactionRequest (обрезанный JSON и невалидный UUID)
        RabbitAdmin.publishRaw(RabbitAdmin.TRANSACTION_ROUTING_KEY, "{\"id\":\"not-a-uuid\",\"stan\":");

        // Звено 3 — асинхронный след: сообщение отложено в DLQ, а не потеряно и не зациклено
        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> assertTrue(
                        RabbitAdmin.depth(RabbitAdmin.TRANSACTION_DLQ) > dlqBefore,
                        "poison message не попал в DLQ: " + RabbitAdmin.depth(RabbitAdmin.TRANSACTION_DLQ)));
        Evidence.state(SCENARIO + " DLQ", "глубина", RabbitAdmin.depth(RabbitAdmin.TRANSACTION_DLQ));
        assertEquals(RabbitAdmin.depth(RabbitAdmin.TRANSACTION_QUEUE), 0,
                "основная очередь не должна забиваться необрабатываемым сообщением");

        // Звено 1 + 2 — конвейер жив: обычная покупка проходит и списывает деньги
        Instant transmission = TestData.now();
        String stan = TestData.stan();
        Response purchase = GatewayApi.authorize(
                pan, stan, CONTROL_AMOUNT,
                TestData.terminalId(), TestData.merchantId(), transmission);
        Evidence.response(SCENARIO + " контрольная покупка", purchase);
        assertEquals(purchase.jsonPath().getString("status"), "APPROVED");
        assertEquals(purchase.jsonPath().getString("responseCode"), "00");
        E2eSupport.assertAmount(CardPolicy.balance(pan), "9000", "баланс после покупки");

        // Звено 3 — асинхронный след живой: транзакция доехала до логгера
        String rrn = Responses.rrn(purchase);
        await()
                .atMost(Duration.ofSeconds(30))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> assertNotNull(
                        Responses.transactionByRrn(pan, rrn), "логгер перестал принимать сообщения после poison"));
        Evidence.state(SCENARIO + " logger", "transaction после poison", Responses.transactionByRrn(pan, rrn));
    }
}
