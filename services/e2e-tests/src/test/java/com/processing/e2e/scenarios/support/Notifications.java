package com.processing.e2e.scenarios.support;

import io.restassured.response.Response;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static io.restassured.path.json.JsonPath.from;
import static org.awaitility.Awaitility.await;

/**
 * Проверки третьего звена: след в {@code card_notifications} (outbox → RabbitMQ → notification-service)
 * и в {@code outbox_event} (статус публикации).
 */
public final class Notifications {

    /** Страховка от бесконечного листания: notification-service отдаёт по 100 записей на страницу. */
    private static final int PAGE_SIZE = 100;

    private static final int MAX_PAGES = 20;

    private Notifications() {
    }

    /** Событие дошло до notification-service: есть уведомление по данному типу с pan в payload. */
    public static boolean delivered(String eventType, String pan) {
        for (int page = 0; page < MAX_PAGES; page++) {
            Response response = GatewayApi.notificationsPage(page, PAGE_SIZE);
            if (response.getStatusCode() != 200) {
                return false;
            }
            String body = response.asString();
            List<Map<String, Object>> content = from(body).getList("content");
            if (content == null || content.isEmpty()) {
                return false;
            }
            boolean found = content.stream().anyMatch(item ->
                    eventType.equals(item.get("eventType"))
                            && String.valueOf(item.get("payload")).contains(pan));
            if (found) {
                return true;
            }
            if (content.size() < PAGE_SIZE) {
                return false;
            }
        }
        return false;
    }

    /** Ждёт доставки события; таймаут — диагноз сценария, не пауза в коде. */
    public static void awaitDelivered(String eventType, String pan, Duration timeout) {
        await()
                .atMost(timeout)
                .pollInterval(Duration.ofMillis(500))
                .until(() -> delivered(eventType, pan));
    }

    /**
     * Доказательство третьего звена на уровне outbox: статус публикации события
     * {@code CardServiceXxxEvent} с данным pan. {@code null} — события нет.
     */
    public static String outboxStatus(String eventType, String pan) {
        return E2eDb.text(
                "SELECT status FROM outbox_event "
                        + "WHERE event_type = ? AND payload::text LIKE ? ORDER BY created_at DESC LIMIT 1",
                eventType, "%" + pan + "%");
    }

    /** Количество событий типа с данным pan в outbox. */
    public static long outboxCount(String eventType, String pan) {
        return E2eDb.count(
                "SELECT COUNT(*) FROM outbox_event WHERE event_type = ? AND payload::text LIKE ?",
                eventType, "%" + pan + "%");
    }
}
