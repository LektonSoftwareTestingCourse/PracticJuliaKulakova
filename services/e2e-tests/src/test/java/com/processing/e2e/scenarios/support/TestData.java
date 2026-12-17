package com.processing.e2e.scenarios.support;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Фабрика уникальных данных сценария: каждый прогон получает собственные
 * STAN, terminalId, merchantId и имя держателя, поэтому набор не зависит от порядка.
 */
public final class TestData {

    private static final AtomicInteger STAN =
            new AtomicInteger(ThreadLocalRandom.current().nextInt(1, 800_000));
    private static final AtomicInteger TERMINAL =
            new AtomicInteger(ThreadLocalRandom.current().nextInt(1, 9_000));
    private static final AtomicInteger MERCHANT =
            new AtomicInteger(ThreadLocalRandom.current().nextInt(1, 800_000_000));
    private static final AtomicInteger HOLDER =
            new AtomicInteger(ThreadLocalRandom.current().nextInt(1, 500_000));

    private TestData() {
    }

    /** STAN: 6 цифр. */
    public static String stan() {
        return String.format("%06d", STAN.updateAndGet(value -> value >= 999_999 ? 1 : value + 1));
    }

    /** terminalId: 8 символов, контракт AuthorizationRequest. */
    public static String terminalId() {
        return String.format("TERM%04d", TERMINAL.updateAndGet(value -> value >= 9_999 ? 1 : value + 1));
    }

    /** merchantId: 15 символов, контракт AuthorizationRequest. */
    public static String merchantId() {
        return String.format("MERCH%010d", MERCHANT.updateAndGet(value -> value >= 999_999_999 ? 1 : value + 1));
    }

    /** Имя держателя: только заглавные буквы и пробелы — паттерн CreateCardRequest. */
    public static String cardholderName() {
        return "TEST USER " + letters(HOLDER.incrementAndGet());
    }

    public static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS);
    }

    /** Дата, по которой authorization накапливает limit_usage (UTC). */
    public static LocalDate usageDate(Instant transmissionDateTime) {
        return transmissionDateTime.atZone(ZoneOffset.UTC).toLocalDate();
    }

    private static String letters(int value) {
        StringBuilder result = new StringBuilder();
        int rest = value;
        while (rest > 0) {
            result.append((char) ('A' + rest % 26));
            rest /= 26;
        }
        return result.reverse().toString();
    }
}
