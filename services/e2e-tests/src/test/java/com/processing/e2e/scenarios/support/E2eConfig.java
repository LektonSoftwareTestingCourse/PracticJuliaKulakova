package com.processing.e2e.scenarios.support;

/**
 * Адреса стенда и параметры БД.
 *
 * <p>Значения по умолчанию совпадают с {@code .env.example} и {@code docker-compose.yaml};
 * переопределяются системным свойством ({@code -Dgateway.baseUrl=...}) или переменной окружения.</p>
 */
public final class E2eConfig {

    private E2eConfig() {
    }

    public static String gatewayUrl() {
        return value("gateway.baseUrl", "GATEWAY_URL", "http://localhost:8080");
    }

    public static String notificationsUrl() {
        return value("notifications.baseUrl", "NOTIFICATION_URL", "http://localhost:8097");
    }

    public static String rabbitManagementUrl() {
        return value("rabbitmq.management.url", "RABBITMQ_MGMT_URL", "http://localhost:15672");
    }

    public static String rabbitUser() {
        return value("rabbitmq.user", "RABBITMQ_USER", "smp");
    }

    public static String rabbitPassword() {
        return value("rabbitmq.password", "RABBITMQ_PASSWORD", "smp");
    }

    public static String dbUrl() {
        return "jdbc:postgresql://" + dbHost() + ":" + dbPort() + "/" + dbName();
    }

    public static String dbUser() {
        return value("db.user", "DB_USER", "smp_user");
    }

    public static String dbPassword() {
        return value("db.password", "DB_PASSWORD", "smp_password");
    }

    private static String dbHost() {
        String host = value("db.host", "DB_HOST", "localhost");
        // DB_HOST из .env указывает на имя сервиса внутри compose-сети;
        // с хоста тот же PostgreSQL доступен через localhost.
        return "postgres".equals(host) ? "localhost" : host;
    }

    private static String dbPort() {
        return value("db.port", "DB_PORT", "5432");
    }

    private static String dbName() {
        return value("db.name", "DB_NAME", "smp_db");
    }

    private static String value(String property, String env, String defaultValue) {
        String fromProperty = System.getProperty(property);
        if (fromProperty != null && !fromProperty.isBlank()) {
            return fromProperty;
        }
        String fromEnv = System.getenv(env);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        return defaultValue;
    }
}
