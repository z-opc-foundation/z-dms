package com.zifang.z.dms.core;

import com.zifang.z.dms.core.model.Credential;
import com.zifang.z.dms.core.model.DataSourceDef;
import com.zifang.z.dms.core.model.DataSourceType;
import com.zifang.z.dms.core.pool.DbDialect;
import com.zifang.z.dms.core.pool.DruidDataSourcePool;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DbDialectTest {

    @Test
    void 各数据库方言的URL拼装() {
        assertEquals("jdbc:mysql://h:3306/db" + DruidDataSourcePool.URL_PARAMS,
                DruidDataSourcePool.resolveUrl(props("mysql", "h", "3306", "db")));
        assertEquals("jdbc:mariadb://h:3306/db" + DruidDataSourcePool.URL_PARAMS,
                DruidDataSourcePool.resolveUrl(props("mariadb", "h", "3306", "db")));
        assertEquals("jdbc:postgresql://h:5432/db",
                DruidDataSourcePool.resolveUrl(props("postgresql", "h", "5432", "db")));
        assertEquals("jdbc:sqlserver://h:1433;databaseName=db",
                DruidDataSourcePool.resolveUrl(props("sqlserver", "h", "1433", "db")));
        assertEquals("jdbc:oracle:thin:@//h:1521/orcl",
                DruidDataSourcePool.resolveUrl(props("oracle", "h", "1521", "orcl")));
        assertEquals("jdbc:sqlite:/tmp/demo.db",
                DruidDataSourcePool.resolveUrl(props("sqlite", null, null, "/tmp/demo.db")));
        assertEquals("jdbc:h2:mem:demo;DB_CLOSE_DELAY=-1",
                DruidDataSourcePool.resolveUrl(props("h2", null, null, "mem:demo;DB_CLOSE_DELAY=-1")));
    }

    @Test
    void 未显式dbType时按URL与驱动推断() {
        assertEquals(DbDialect.POSTGRESQL, DbDialect.resolve(
                single("jdbc-url", "jdbc:postgresql://h:5432/d")));
        assertEquals(DbDialect.SQLITE, DbDialect.resolve(
                single("driver-class-name", "org.sqlite.JDBC")));
        assertEquals(DbDialect.MYSQL, DbDialect.resolve(new LinkedHashMap<>()));
        Map<String, String> bad = new LinkedHashMap<>();
        bad.put("db-type", "nope");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> DbDialect.resolve(bad));
        assertTrue(e.getMessage().contains("不支持的数据库方言"), e.getMessage());
    }

    @Test
    void 驱动配套判定覆盖多方言() {
        assertNull(DruidDataSourcePool.driverUrlMismatch("org.postgresql.Driver",
                "jdbc:postgresql://h:5432/d"));
        assertNotNull(DruidDataSourcePool.driverUrlMismatch("com.mysql.cj.jdbc.Driver",
                "jdbc:postgresql://h:5432/d"));
        assertNotNull(DruidDataSourcePool.driverUrlMismatch("org.mariadb.jdbc.Driver",
                "jdbc:mysql://h:3306/d"));
        assertNull(DruidDataSourcePool.driverUrlMismatch("org.mariadb.jdbc.Driver",
                "jdbc:mariadb://h:3306/d"));
        assertNull(DruidDataSourcePool.driverUrlMismatch("org.h2.Driver", "jdbc:h2:mem:x"));
        assertNull(DruidDataSourcePool.driverUrlMismatch("org.sqlite.JDBC", "jdbc:sqlite:/tmp/a.db"));
    }

    @Test
    void H2嵌入模式可建池并执行查询() throws Exception {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("db-type", "h2");
        p.put("database", "mem:z_dms_dialect_test;DB_CLOSE_DELAY=-1");
        DataSourceDef def = new DataSourceDef("h2", "h2", DataSourceType.JDBC, "g/k", p);
        DruidDataSourcePool pool = new DruidDataSourcePool(def, Credential.of("sa", ""));
        try (Connection conn = pool.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT 1")) {
            assertTrue(rs.next());
            assertEquals(1, rs.getInt(1));
        } finally {
            pool.close();
        }
    }

    private static Map<String, String> props(String type, String host, String port, String database) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("db-type", type);
        if (host != null) {
            p.put("host", host);
        }
        if (port != null) {
            p.put("port", port);
        }
        p.put("database", database);
        return p;
    }

    private static Map<String, String> single(String k, String v) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put(k, v);
        return p;
    }
}
