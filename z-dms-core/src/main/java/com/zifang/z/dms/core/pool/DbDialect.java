package com.zifang.z.dms.core.pool;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/**
 * JDBC 方言：把「host / port / database」拼成对应数据库的连接串，并给出驱动与保活口径。
 *
 * <p>选择顺序：properties 的 {@code db-type}（或 {@code dialect}）→ 显式 {@code jdbc-url} 前缀
 * → 显式 {@code driver-class-name} → 缺省 {@link #MYSQL}。
 */
public enum DbDialect {

    MYSQL("mysql", 3306, "com.mysql.cj.jdbc.Driver", "jdbc:mysql://",
            "?serverTimezone=UTC&useUnicode=true&characterEncoding=utf-8", "SELECT 1", "mysql", "mysql"),
    MARIADB("mariadb", 3306, "org.mariadb.jdbc.Driver", "jdbc:mariadb://",
            "?serverTimezone=UTC&useUnicode=true&characterEncoding=utf-8", "SELECT 1", "mariadb", "mariadb"),
    POSTGRESQL("postgresql", 5432, "org.postgresql.Driver", "jdbc:postgresql://",
            "", "SELECT 1", "postgres", "postgresql", "postgres"),
    SQLSERVER("sqlserver", 1433, "com.microsoft.sqlserver.jdbc.SQLServerDriver", "jdbc:sqlserver://",
            "", "SELECT 1", "sqlserver", "mssql", "sqlserver"),
    ORACLE("oracle", 1521, "oracle.jdbc.OracleDriver", "jdbc:oracle:thin:@//",
            "", "SELECT 1 FROM DUAL", "oracle", "oracle"),
    H2("h2", 9092, "org.h2.Driver", "jdbc:h2:",
            "", "SELECT 1", "h2", "h2"),
    SQLITE("sqlite", 0, "org.sqlite.JDBC", "jdbc:sqlite:",
            "", "SELECT 1", "sqlite", "sqlite"),
    ZDB("zdb", 0, "com.zifang.z.db.jdbc.ZDbDriver", "jdbc:zdb:",
            "", "SELECT 1", "zdb", "zdb", "z-db");

    private final String type;
    private final int defaultPort;
    private final String driverClass;
    private final String jdbcPrefix;
    private final String urlParams;
    private final String validationQuery;
    private final String driverKeyword;
    private final String[] aliases;

    DbDialect(String type, int defaultPort, String driverClass, String jdbcPrefix,
              String urlParams, String validationQuery, String driverKeyword, String... aliases) {
        this.type = type;
        this.defaultPort = defaultPort;
        this.driverClass = driverClass;
        this.jdbcPrefix = jdbcPrefix;
        this.urlParams = urlParams;
        this.validationQuery = validationQuery;
        this.driverKeyword = driverKeyword;
        this.aliases = aliases;
    }

    public String getType() {
        return type;
    }

    public int getDefaultPort() {
        return defaultPort;
    }

    public String getDriverClass() {
        return driverClass;
    }

    public String getJdbcPrefix() {
        return jdbcPrefix;
    }

    public String getValidationQuery() {
        return validationQuery;
    }

    public boolean isEmbedded() {
        return this == H2 || this == SQLITE || this == ZDB;
    }

    /** 按显式属性 / URL / 驱动推断方言；都不给时按 MySQL（兼容既有登记）。 */
    public static DbDialect resolve(Map<String, String> props) {
        if (props != null) {
            String declared = firstNonBlank(props.get("db-type"), props.get("dialect"), props.get("database-type"));
            if (declared != null) {
                DbDialect d = byName(declared);
                if (d != null) {
                    return d;
                }
                throw new IllegalStateException("不支持的数据库方言 db-type=" + declared
                        + "（支持：mysql / mariadb / postgresql / sqlserver / oracle / h2 / sqlite / zdb）");
            }
            String url = firstNonBlank(props.get("jdbc-url"), props.get("url"));
            if (url != null) {
                DbDialect d = fromJdbcUrl(url);
                if (d != null) {
                    return d;
                }
            }
            String driver = props.get("driver-class-name");
            if (driver != null) {
                DbDialect d = fromDriver(driver);
                if (d != null) {
                    return d;
                }
            }
        }
        return MYSQL;
    }

    public static DbDialect fromJdbcUrl(String url) {
        if (url == null) {
            return null;
        }
        String u = url.trim().toLowerCase(Locale.ROOT);
        if (u.startsWith("jdbc:mysql:")) {
            return MYSQL;
        }
        if (u.startsWith("jdbc:mariadb:")) {
            return MARIADB;
        }
        if (u.startsWith("jdbc:postgresql:")) {
            return POSTGRESQL;
        }
        if (u.startsWith("jdbc:sqlserver:")) {
            return SQLSERVER;
        }
        if (u.startsWith("jdbc:oracle:")) {
            return ORACLE;
        }
        if (u.startsWith("jdbc:h2:")) {
            return H2;
        }
        if (u.startsWith("jdbc:sqlite:")) {
            return SQLITE;
        }
        if (u.startsWith("jdbc:zdb:")) {
            return ZDB;
        }
        return null;
    }

    public static DbDialect fromDriver(String driverClass) {
        if (driverClass == null) {
            return null;
        }
        String d = driverClass.toLowerCase(Locale.ROOT);
        for (DbDialect dialect : values()) {
            if (d.contains(dialect.driverKeyword)) {
                return dialect;
            }
        }
        if (d.contains("mariadb")) {
            return MARIADB;
        }
        if (d.contains("mssql") || d.contains("sqlserver")) {
            return SQLSERVER;
        }
        if (d.contains("postgres")) {
            return POSTGRESQL;
        }
        return null;
    }

    public static DbDialect byName(String name) {
        if (name == null) {
            return null;
        }
        String n = name.trim().toLowerCase(Locale.ROOT);
        for (DbDialect dialect : values()) {
            if (dialect.type.equals(n)) {
                return dialect;
            }
            for (String alias : dialect.aliases) {
                if (alias.equals(n)) {
                    return dialect;
                }
            }
        }
        return null;
    }

    public boolean driverMatches(String driverClass) {
        if (driverClass == null || driverClass.trim().isEmpty()) {
            return true;
        }
        String d = driverClass.trim().toLowerCase(Locale.ROOT);
        if (this == MYSQL) {
            return d.contains("mysql") && !d.contains("mariadb");
        }
        if (this == SQLSERVER) {
            return d.contains("sqlserver") || d.contains("mssql");
        }
        if (this == POSTGRESQL) {
            return d.contains("postgres");
        }
        return d.contains(driverKeyword);
    }

    /** 用 host / port / database 拼连接串。 */
    public String buildUrl(String host, int port, String database) {
        switch (this) {
            case SQLITE:
                return jdbcPrefix + database;
            case ZDB: {
                String db = database == null ? "" : database.trim();
                if (db.startsWith(jdbcPrefix)) {
                    return db;
                }
                return jdbcPrefix + db;
            }
            case H2:
                if (host != null && !host.trim().isEmpty()) {
                    return "jdbc:h2:tcp://" + host.trim() + ":" + port + "/" + database;
                }
                return jdbcPrefix + (database.startsWith("file:") || database.startsWith("mem:")
                        || database.startsWith("tcp:") || database.startsWith("~/")
                        || database.startsWith("./") ? database : "file:" + database);
            case SQLSERVER:
                return jdbcPrefix + host + ":" + port + ";databaseName=" + database;
            case ORACLE:
                return jdbcPrefix + host + ":" + port + "/" + database;
            default:
                return jdbcPrefix + host + ":" + port + "/" + database + urlParams;
        }
    }

    @Override
    public String toString() {
        return type;
    }

    private static String firstNonBlank(String... values) {
        for (String v : Arrays.asList(values)) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }
}
