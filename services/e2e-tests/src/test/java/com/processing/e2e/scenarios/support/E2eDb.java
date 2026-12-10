package com.processing.e2e.scenarios.support;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Read-only запросы в PostgreSQL стенда: снимок состояния для второго звена проверки
 * (резервы, счётчики лимитов, записи логгера, уведомления).
 *
 * <p>Состояние читается напрямую из БД, потому что часть данных (например {@code limit_usage},
 * {@code reservations}) не отдаётся публичным API. Сценарий при этом идёт через Gateway —
 * БД используется только как источник доказательств.</p>
 */
public final class E2eDb {

    private E2eDb() {
    }

    /** {@code SELECT COUNT(*)} или любое число из первой колонки первой строки. */
    public static long count(String sql, Object... params) {
        Object value = single(sql, params);
        return value == null ? 0L : ((Number) value).longValue();
    }

    /** Первая колонка первой строки как {@link BigDecimal}; {@code null} если строки нет. */
    public static BigDecimal decimal(String sql, Object... params) {
        Object value = single(sql, params);
        return value == null ? null : (BigDecimal) value;
    }

    /** Первая колонка первой строки как строка; {@code null} если строки нет. */
    public static String text(String sql, Object... params) {
        Object value = single(sql, params);
        return value == null ? null : String.valueOf(value);
    }

    /** Первая колонка первой строки; {@code null} если строки нет. */
    public static Object single(String sql, Object... params) {
        try (Connection connection = DriverManager.getConnection(
                E2eConfig.dbUrl(), E2eConfig.dbUser(), E2eConfig.dbPassword());
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < params.length; index++) {
                statement.setObject(index + 1, params[index]);
            }
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getObject(1) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("SQL не выполнен: " + sql, e);
        }
    }
}
