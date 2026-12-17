package com.processing.e2e.scenarios.support;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;

/**
 * Общие ожидания и утверждения набора.
 *
 * <p>Готовность стека проверяется health-check'ом Gateway (он опрашивает downstream),
 * поэтому первый прогон после {@code docker compose up -d} не падает по connection refused.
 * Все ожидания — через Awaitility, {@code Thread.sleep} в наборе не используется.</p>
 */
public final class E2eSupport {

    private static final AtomicBoolean READY = new AtomicBoolean(false);

    private E2eSupport() {
    }

    /** Идемпотентно ждёт готовности Gateway, а вместе с ним — всего стека. */
    public static void awaitStack() {
        if (READY.get()) {
            return;
        }
        await()
                .atMost(Duration.ofSeconds(180))
                .pollInterval(Duration.ofSeconds(2))
                .ignoreExceptions()
                .until(() -> given()
                        .baseUri(E2eConfig.gatewayUrl())
                        .get("/health")
                        .getStatusCode() == 200);
        READY.set(true);
    }

    /** Сравнивает суммы по значению, а не по scale: 8500 == 8500.00. */
    public static void assertAmount(BigDecimal actual, String expected, String message) {
        assertNotNull(actual, message + ": значение отсутствует");
        assertEquals(actual.compareTo(new BigDecimal(expected)), 0,
                message + ": ожидалось " + expected + ", получено " + actual);
    }
}
