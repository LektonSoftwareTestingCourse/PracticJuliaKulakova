package com.processing.e2e.scenarios.support;

import io.restassured.response.Response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;

/**
 * Клиент Gateway и вспомогательных API стенда.
 *
 * <p>Все вызовы идут через Gateway — как у настоящего клиента; напрямую
 * опрашиваются только сервисы, у которых нет маршрута в Gateway
 * (notification-service, RabbitMQ Management API).</p>
 */
public final class GatewayApi {

    public static final String BIN = "400000";

    private GatewayApi() {
    }

    /** {@code POST /api/cards} — карта создаётся внутри сценария. */
    public static Response createCard(BigDecimal balance, BigDecimal dailyLimit, BigDecimal monthlyLimit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bin", BIN);
        body.put("cardholderName", TestData.cardholderName());
        body.put("currencyCode", "643");
        body.put("dailyLimit", dailyLimit);
        body.put("monthlyLimit", monthlyLimit);
        body.put("initialBalance", balance);
        return given()
                .baseUri(E2eConfig.gatewayUrl())
                .contentType("application/json")
                .body(body)
                .post("/api/cards");
    }

    /**
     * {@code GET /api/cards/{pan}}.
     *
     * <p>Кэш-бастер в query обязателен: Gateway кэширует GET-ответы по пути и query
     * на 5 минут и сбрасывает кэш только на POST {@code /api/cards}. Без бастера
     * второй замер баланса вернул бы закэшированное значение.</p>
     */
    public static Response card(String pan) {
        return given()
                .baseUri(E2eConfig.gatewayUrl())
                .queryParam("v", UUID.randomUUID().toString())
                .get("/api/cards/{pan}", pan);
    }

    /** {@code POST /api/transactions} — авторизация покупки через Gateway. */
    public static Response authorize(
            String pan, String stan, BigDecimal amount, String terminalId, String merchantId, Instant transmission) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mti", "0100");
        body.put("stan", stan);
        body.put("pan", pan);
        body.put("processingCode", "000000");
        body.put("amount", amount);
        body.put("currencyCode", "643");
        body.put("transmissionDateTime", transmission.toString());
        body.put("terminalId", terminalId);
        body.put("terminalType", "POS");
        body.put("merchantId", merchantId);
        body.put("mcc", "5411");
        body.put("acquirerId", "ACQ001");
        return given()
                .baseUri(E2eConfig.gatewayUrl())
                .contentType("application/json")
                .body(body)
                .post("/api/transactions");
    }

    /** {@code POST /api/cards/{pan}/rollback} — возврат по rrn. */
    public static Response rollback(String pan, String rrn, BigDecimal amount) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rrn", rrn);
        body.put("pan", pan);
        body.put("amount", amount);
        return given()
                .baseUri(E2eConfig.gatewayUrl())
                .contentType("application/json")
                .body(body)
                .post("/api/cards/{pan}/rollback", pan);
    }

    /** {@code GET /api/transactions/search?pan=...} — поиск в логгере через Gateway. */
    public static Response searchByPan(String pan) {
        return given()
                .baseUri(E2eConfig.gatewayUrl())
                .queryParam("pan", pan)
                .queryParam("limit", 50)
                .get("/api/transactions/search");
    }

    /** {@code GET /api/notifications} — страница уведомлений notification-service (напрямую, вне Gateway). */
    public static Response notificationsPage(int page, int size) {
        return given()
                .baseUri(E2eConfig.notificationsUrl())
                .queryParam("page", page)
                .queryParam("size", size)
                .get("/api/notifications");
    }

    /** {@code GET /health} — готовность Gateway и его downstream. */
    public static Response health() {
        return given().baseUri(E2eConfig.gatewayUrl()).get("/health");
    }
}
