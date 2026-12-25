package com.cmacgm.gbs.rst.api.admin.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Small JDBC and quoting helpers for database backup and restore.
 */
final class DatabaseSql {

    static final String PUBLIC = "public";
    static final String HISTORY = "flyway_schema_history";

    private static final String TABLES = """
            SELECT c.relname
            FROM pg_catalog.pg_class c
            JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = ? AND c.relkind IN ('r', 'p') AND NOT c.relispartition
            ORDER BY c.relname
            """;

    private static final String COLUMNS = """
            SELECT a.attname
            FROM pg_catalog.pg_attribute a
            JOIN pg_catalog.pg_class c ON c.oid = a.attrelid
            JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = ? AND c.relname = ? AND c.relkind IN ('r', 'p')
              AND a.attnum > 0 AND NOT a.attisdropped AND a.attgenerated = ''
            ORDER BY a.attnum
            """;

    private DatabaseSql() {
    }

    static boolean isPostgreSQL(String product) {
        return product != null && product.toLowerCase(Locale.ROOT).contains("postgresql");
    }

    static String quoteIdent(String name) {
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    static String quoteLiteral(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    static String qualified(String schema, String table) {
        return schema + "." + quoteIdent(table);
    }

    static String columnList(List<String> columns) {
        return columns.stream().map(DatabaseSql::quoteIdent).collect(Collectors.joining(", "));
    }

    /**
     * @return tables in the schema, including the Flyway history
     */
    static List<String> tables(Connection connection, String schema) throws SQLException {
        return strings(connection, TABLES, schema);
    }

    /**
     * @return stored columns in table order, without generated ones
     */
    static List<String> columns(Connection connection, String schema, String table) throws SQLException {
        return strings(connection, COLUMNS, schema, table);
    }

    static List<String> strings(Connection connection, String sql, String... parameters) throws SQLException {
        List<String> values = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setString(i + 1, parameters[i]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    values.add(rows.getString(1));
                }
            }
        }
        return values;
    }

    static long number(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            row.next();
            return row.getLong(1);
        }
    }

    static boolean schemaExists(Connection connection, String schema) throws SQLException {
        return !strings(connection, "SELECT nspname FROM pg_catalog.pg_namespace WHERE nspname = ?", schema).isEmpty();
    }

    static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
