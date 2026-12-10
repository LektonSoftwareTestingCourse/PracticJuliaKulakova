package com.processing.e2e.scenarios.support;

import io.restassured.response.Response;

import java.util.List;
import java.util.Map;

import static org.testng.Assert.assertNotNull;

/**
 * Разбор ответов Gateway и API стенда в типизированные значения.
 */
public final class Responses {

    private Responses() {
    }

    public static String cardPan(Response created) {
        String pan = created.jsonPath().getString("pan");
        assertNotNull(pan, "Ответ POST /api/cards без PAN: " + created.asString());
        return pan;
    }

    public static String rrn(Response authorization) {
        return authorization.jsonPath().getString("rrn");
    }

    public static String authCode(Response authorization) {
        return authorization.jsonPath().getString("authCode");
    }

    /** Транзакция из ответа {@code GET /api/transactions/search}, найденная по rrn; {@code null} если нет. */
    public static Map<String, Object> transactionByRrn(String pan, String rrn) {
        List<Map<String, Object>> transactions = GatewayApi.searchByPan(pan).jsonPath().getList("transactions");
        if (transactions == null) {
            return null;
        }
        return transactions.stream()
                .filter(transaction -> rrn.equals(transaction.get("rrn")))
                .findFirst()
                .orElse(null);
    }

    /** Транзакция из ответа логгера по stan; {@code null} если нет. */
    public static Map<String, Object> transactionByStan(String pan, String stan) {
        List<Map<String, Object>> transactions = GatewayApi.searchByPan(pan).jsonPath().getList("transactions");
        if (transactions == null) {
            return null;
        }
        return transactions.stream()
                .filter(transaction -> stan.equals(transaction.get("stan")))
                .findFirst()
                .orElse(null);
    }
}
