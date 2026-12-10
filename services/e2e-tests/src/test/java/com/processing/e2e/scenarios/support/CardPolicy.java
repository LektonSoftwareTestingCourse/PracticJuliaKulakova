package com.processing.e2e.scenarios.support;

import io.restassured.response.Response;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Политика тестовой карты (баланс и лимиты) и чтение её состояния.
 *
 * <p>Баланс читается через Gateway, счётчики {@code limit_usage} — из PostgreSQL:
 * второго публичного способа увидеть накопленные суммы нет.</p>
 */
public final class CardPolicy {

    /** Баланс по умолчанию: хватает на все сценарии, кроме отказов 51/61. */
    public static final BigDecimal BALANCE = new BigDecimal("10000");

    public static final BigDecimal DAILY_LIMIT = new BigDecimal("100000");

    public static final BigDecimal MONTHLY_LIMIT = new BigDecimal("1000000");

    private CardPolicy() {
    }

    /** Текущий {@code availableBalance} карты (число парсится из JSON-строки без потери точности). */
    public static BigDecimal balance(String pan) {
        Response card = GatewayApi.card(pan);
        String value = card.jsonPath().getString("availableBalance");
        if (value == null) {
            throw new IllegalStateException("GET /api/cards/" + pan + " без availableBalance: " + card.asString());
        }
        return new BigDecimal(value);
    }

    /** Накопленная дневная сумма операций для карты на дату. */
    public static BigDecimal dailyUsage(String pan, LocalDate date) {
        return E2eDb.decimal(
                "SELECT daily_amount FROM limit_usage WHERE pan = ? AND usage_date = ?", pan, date);
    }

    /** Накопленная месячная сумма операций для карты на дату. */
    public static BigDecimal monthlyUsage(String pan, LocalDate date) {
        return E2eDb.decimal(
                "SELECT monthly_amount FROM limit_usage WHERE pan = ? AND usage_date = ?", pan, date);
    }

    /** Число записей {@code limit_usage} по карте — при отказе счётчики создаваться не должны. */
    public static long limitRows(String pan) {
        return E2eDb.count("SELECT COUNT(*) FROM limit_usage WHERE pan = ?", pan);
    }

    /** Число резервов по rrn. */
    public static long reservations(String rrn) {
        return E2eDb.count("SELECT COUNT(*) FROM reservations WHERE rrn = ?", rrn);
    }
}
