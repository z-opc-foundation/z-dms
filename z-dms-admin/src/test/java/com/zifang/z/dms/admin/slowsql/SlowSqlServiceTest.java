package com.zifang.z.dms.admin.slowsql;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 慢 SQL 审计服务：阈值判定、落库、统计与阈值配置边界。
 */
class SlowSqlServiceTest {

    private JdbcSlowSqlStore store;
    private SlowSqlService service;

    @BeforeEach
    void setUp() throws Exception {
        Connection conn = DriverManager.getConnection(
                "jdbc:h2:mem:slowsqltest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        try (Statement st = conn.createStatement()) {
            st.execute("DROP TABLE IF EXISTS z_dms_slow_sql");
            st.execute("CREATE TABLE z_dms_slow_sql ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "datasource_id VARCHAR(128) NOT NULL,"
                    + "operator VARCHAR(128),"
                    + "source VARCHAR(32),"
                    + "sql_digest VARCHAR(512),"
                    + "sql_text VARCHAR(4000),"
                    + "latency_ms BIGINT NOT NULL,"
                    + "row_count BIGINT NOT NULL DEFAULT 0,"
                    + "threshold_ms BIGINT NOT NULL,"
                    + "success TINYINT NOT NULL DEFAULT 1,"
                    + "occurred_at TIMESTAMP NOT NULL)");
        }
        javax.sql.DataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:slowsqltest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa");
        store = new JdbcSlowSqlStore(ds, 500);
        DmsSlowSqlProperties props = new DmsSlowSqlProperties();
        props.setThresholdMs(1000);
        props.setEnabled(true);
        service = new SlowSqlService(props, store);
    }

    @Test
    void 超过阈值才记录并按数据源统计() {
        service.recordIfSlow("ds-1", "alice", "CONSOLE", "SELECT * FROM a WHERE id = 1",
                "SELECT * FROM a WHERE id = ?", 1500, 3, true);
        service.recordIfSlow("ds-1", "bob", "MASKED", "SELECT * FROM a", null, 200, 1, true);
        service.recordIfSlow("ds-2", "bob", "WORKORDER", "UPDATE a SET x = 1", null, 2500, 5, true);

        List<SlowSqlRecord> records = service.list(null, 50);
        assertEquals(2, records.size(), "只有达到阈值的两条应落库");
        assertTrue(records.stream().anyMatch(r -> "ds-2".equals(r.getDatasourceId())));
        assertFalse(records.stream().anyMatch(r -> "MASKED".equals(r.getSource())));

        Map<String, Object> stats = service.stats();
        assertEquals(2L, stats.get("total"));
        assertEquals(2500L, stats.get("maxLatencyMs"));
        assertEquals(2000L, stats.get("avgLatencyMs"));
    }

    @Test
    void 阈值配置有边界校验且运行期生效() {
        assertThrows(IllegalArgumentException.class, () -> service.setThresholdMs(0));
        assertThrows(IllegalArgumentException.class, () -> service.setThresholdMs(3_600_001L));
        assertEquals(300L, service.setThresholdMs(300));
        assertEquals(300L, service.getThresholdMs());
        service.recordIfSlow("ds-1", "alice", "CONSOLE", "SELECT 1", null, 300, 1, true);
        assertEquals(1, service.list(null, 10).size());
    }

    private static class DriverManagerDataSource implements javax.sql.DataSource {
        private final String url;
        private final String user;

        DriverManagerDataSource(String url, String user) {
            this.url = url;
            this.user = user;
        }

        @Override public Connection getConnection() throws SQLException {
            return DriverManager.getConnection(url, user, "");
        }
        @Override public Connection getConnection(String u, String p) throws SQLException {
            return DriverManager.getConnection(url, u, p);
        }
        @Override public java.io.PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(java.io.PrintWriter out) { }
        @Override public void setLoginTimeout(int seconds) { }
        @Override public int getLoginTimeout() { return 0; }
        @Override public java.util.logging.Logger getParentLogger() { return java.util.logging.Logger.getGlobal(); }
        @Override public <T> T unwrap(Class<T> iface) throws SQLException { throw new SQLException(); }
        @Override public boolean isWrapperFor(Class<?> iface) { return false; }
    }
}
