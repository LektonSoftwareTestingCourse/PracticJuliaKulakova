package com.processing.e2e.scenarios.support;

import io.restassured.response.Response;

import java.util.LinkedHashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;

/**
 * RabbitMQ Management HTTP API: глубина очередей и публикация «отравленного» сообщения.
 *
 * <p>Используется только техническим сценарием SC-005: проверить, что сообщение,
 * которое consumer не может разобрать, уходит в DLQ, а не блокирует основную очередь.
 * Прикладные сценарии работают исключительно через Gateway.</p>
 */
public final class RabbitAdmin {

    public static final String TRANSACTION_EXCHANGE = "smp.transactions";

    public static final String TRANSACTION_ROUTING_KEY = "transaction.log";

    public static final String TRANSACTION_QUEUE = "transaction-log";

    public static final String TRANSACTION_DLQ = "transaction-log-dlq";

    /** Vhost по умолчанию в URL Management API кодируется как {@code %2F}. */
    private static final String DEFAULT_VHOST = "%2F";

    private RabbitAdmin() {
    }

    /**
     * Глубина очереди из Management API.
     *
     * <p>У очереди без собранной статистики поле {@code messages} отсутствует или равно null —
     * тогда глубина восстанавливается из {@code messages_ready + messages_unacknowledged},
     * а при их отсутствии считается нулём. Без этого {@code getInt} падает NPE
     * на валидном ответе 200.</p>
     */
    public static int depth(String queue) {
        Response response = given()
                .baseUri(E2eConfig.rabbitManagementUrl())
                .auth().preemptive().basic(E2eConfig.rabbitUser(), E2eConfig.rabbitPassword())
                .urlEncodingEnabled(false)
                .get("/api/queues/" + DEFAULT_VHOST + "/" + queue);
        if (response.getStatusCode() != 200) {
            throw new IllegalStateException("RabbitMQ Management API недоступен: " + response.asString());
        }
        Integer messages = response.jsonPath().get("messages");
        if (messages != null) {
            return messages;
        }
        Integer ready = response.jsonPath().get("messages_ready");
        Integer unacknowledged = response.jsonPath().get("messages_unacknowledged");
        return (ready == null ? 0 : ready) + (unacknowledged == null ? 0 : unacknowledged);
    }

    /**
     * Публикует тело как есть (в обход Java-клиента) — так воспроизводится poison message.
     *
     * <p>{@code content_type=application/json} обязателен: с ним consumer пытается
     * разобрать тело Jackson-конвертером и падает с {@code MessageConversionException}.
     * Ошибка конвертации в Spring AMQP не повторяется (сообщение отклоняется без
     * постановки в очередь), поэтому оно сразу уходит в DLX → DLQ, а не крутится
     * в основной очереди.</p>
     */
    public static void publishRaw(String routingKey, String payload) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("content_type", "application/json");
        properties.put("delivery_mode", 2);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("properties", properties);
        body.put("routing_key", routingKey);
        body.put("payload", payload);
        body.put("payload_encoding", "string");

        Response response = given()
                .baseUri(E2eConfig.rabbitManagementUrl())
                .auth().preemptive().basic(E2eConfig.rabbitUser(), E2eConfig.rabbitPassword())
                .urlEncodingEnabled(false)
                .contentType("application/json")
                .body(body)
                .post("/api/exchanges/" + DEFAULT_VHOST + "/" + TRANSACTION_EXCHANGE + "/publish");
        if (response.getStatusCode() != 200 || !response.jsonPath().getBoolean("routed")) {
            throw new IllegalStateException("Сообщение не опубликовано: " + response.asString());
        }
    }
}
