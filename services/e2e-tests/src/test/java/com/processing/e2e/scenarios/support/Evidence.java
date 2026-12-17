package com.processing.e2e.scenarios.support;

import io.restassured.response.Response;

/**
 * Печать улик для баг-репортов.
 *
 * <p>Строки с меткой {@code [EVIDENCE]} попадают в вывод Surefire
 * ({@code services/e2e-tests/target/surefire-reports/*.txt}), поэтому тело ответа,
 * снимок БД и состояние очереди/уведомлений можно приложить к дефекту без ручных запросов.</p>
 */
public final class Evidence {

    private Evidence() {
    }

    public static void response(String link, Response response) {
        print(link + " | HTTP " + response.getStatusCode() + " | " + response.asString());
    }

    public static void state(String link, String name, Object value) {
        print(link + " | " + name + "=" + value);
    }

    public static void print(String line) {
        System.out.println("[EVIDENCE] " + line);
    }
}
