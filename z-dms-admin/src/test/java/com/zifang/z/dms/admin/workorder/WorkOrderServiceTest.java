package com.zifang.z.dms.admin.workorder;

import com.zifang.z.dms.admin.audit.AuditTrailService;
import com.zifang.z.dms.admin.slowsql.DmsSlowSqlProperties;
import com.zifang.z.dms.admin.slowsql.JdbcSlowSqlStore;
import com.zifang.z.dms.admin.slowsql.SlowSqlService;
import com.zifang.z.dms.admin.store.JdbcChangeLogStore;
import com.zifang.z.dms.admin.store.JdbcUsageLogStore;
import com.zifang.z.dms.core.explorer.DmsConnectionProvider;
import com.zifang.z.dms.core.explorer.SqlExecutor;
import com.zifang.z.dms.core.explorer.SqlStatementGuard;
import com.zifang.z.wf.core.config.WfProperties;
import com.zifang.z.wf.core.engine.WfEngine;
import com.zifang.z.wf.core.engine.WfHistoryLevel;
import com.zifang.z.wf.core.engine.WfIdGenerator;
import com.zifang.z.wf.core.hook.WfHookDispatcher;
import com.zifang.z.wf.core.persistence.InMemoryWorkflowPersistence;
import com.zifang.z.wf.core.service.WfRepositoryService;
import com.zifang.z.wf.core.service.WfRuntimeService;
import com.zifang.z.wf.core.service.WfTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SQL 审批工单：提交 → z-wf 审批 → 批准自动执行 / 驳回不执行 / 取消。
 */
class WorkOrderServiceTest {

    private WorkOrderService service;
    private Connection keepAlive;

    @BeforeEach
    void setUp() throws Exception {
        String url = "jdbc:h2:mem:workordertest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        keepAlive = DriverManager.getConnection(url, "sa", "");
        try (Statement st = keepAlive.createStatement()) {
            st.execute("DROP ALL OBJECTS");
            st.execute("CREATE TABLE fixture_item (id INT PRIMARY KEY, name VARCHAR(64))");
            st.execute("INSERT INTO fixture_item VALUES (1, 'alpha')");
            st.execute("CREATE TABLE z_dms_workorder ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "title VARCHAR(200),"
                    + "datasource_id VARCHAR(128),"
                    + "sql_text VARCHAR(4000),"
                    + "sql_digest VARCHAR(512),"
                    + "statement_kind VARCHAR(16),"
                    + "status VARCHAR(32),"
                    + "applicant VARCHAR(128),"
                    + "approver VARCHAR(128),"
                    + "approve_comment VARCHAR(1024),"
                    + "process_instance_id VARCHAR(128),"
                    + "result_message VARCHAR(1024),"
                    + "update_count BIGINT,"
                    + "row_count BIGINT,"
                    + "created_at TIMESTAMP,"
                    + "updated_at TIMESTAMP,"
                    + "executed_at TIMESTAMP)");
            st.execute("CREATE TABLE z_dms_datasource_change_log ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, datasource_id VARCHAR(64),"
                    + "change_type VARCHAR(16), credential_ref VARCHAR(255), operator VARCHAR(64),"
                    + "detail VARCHAR(512), before_value CLOB, after_value CLOB, changed_at TIMESTAMP)");
            st.execute("CREATE TABLE z_dms_datasource_usage_log ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, datasource_id VARCHAR(64),"
                    + "action VARCHAR(32), operator VARCHAR(64), success TINYINT,"
                    + "detail VARCHAR(512), latency_ms BIGINT, used_at TIMESTAMP)");
            st.execute("CREATE TABLE z_dms_slow_sql ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, datasource_id VARCHAR(128),"
                    + "operator VARCHAR(128), source VARCHAR(32), sql_digest VARCHAR(512),"
                    + "sql_text VARCHAR(4000), latency_ms BIGINT, row_count BIGINT,"
                    + "threshold_ms BIGINT, success TINYINT, occurred_at TIMESTAMP)");
        }
        DataSource ds = new DriverManagerDataSource(url, "sa");
        DmsConnectionProvider provider = sourceId -> DriverManager.getConnection(url, "sa", "");

        InMemoryWorkflowPersistence persistence = new InMemoryWorkflowPersistence();
        persistence.initialize();
        WfRepositoryService repository = new WfRepositoryService(persistence);
        WfEngine engine = new WfEngine();
        WfHookDispatcher hooks = new WfHookDispatcher();
        WfRuntimeService runtime = new WfRuntimeService(repository, persistence, engine, hooks,
                new WfIdGenerator.DefaultWfIdGenerator(), WfHistoryLevel.FULL);
        WfTaskService tasks = new WfTaskService(repository, persistence, runtime, hooks);

        DmsWorkorderProperties workorderProps = new DmsWorkorderProperties();
        JdbcWorkOrderStore store = new JdbcWorkOrderStore(ds);
        SqlStatementGuard guard = new SqlStatementGuard(true, 10000, 1000);
        SqlExecutor executor = new SqlExecutor(provider, guard);
        executor.setTimeoutSeconds(10);
        AuditTrailService audit = new AuditTrailService(
                new JdbcChangeLogStore(ds), new JdbcUsageLogStore(ds));
        DmsSlowSqlProperties slowProps = new DmsSlowSqlProperties();
        slowProps.setEnabled(false);
        SlowSqlService slowSql = new SlowSqlService(slowProps, new JdbcSlowSqlStore(ds, 50));
        service = new WorkOrderService(workorderProps, store, repository, runtime, tasks,
                executor, guard, audit, slowSql);
        service.ensureProcessDeployed();
    }

    @Test
    void 批准后自动执行写语句并更新状态() {
        WorkOrderRecord submitted = service.submit("改名字", "fixture-source",
                "UPDATE fixture_item SET name = 'beta' WHERE id = 1", "alice", "alice");
        assertNotNull(submitted.getId());
        assertEquals(WorkOrderRecord.STATUS_PENDING, submitted.getStatus());
        assertEquals("WRITE", submitted.getStatementKind());
        assertNotNull(submitted.getProcessInstanceId());

        WorkOrderRecord approved = service.approve(submitted.getId(), true, "同意执行", "boss");
        assertEquals(WorkOrderRecord.STATUS_EXECUTED, approved.getStatus());
        assertEquals("boss", approved.getApprover());
        assertEquals(1L, approved.getUpdateCount());

        WorkOrderRecord reloaded = service.find(submitted.getId());
        assertEquals(WorkOrderRecord.STATUS_EXECUTED, reloaded.getStatus());
        assertEquals(1L, reloaded.getUpdateCount());
        assertNotNull(reloaded.getExecutedAt());

        Map<String, Object> trace = service.trace(submitted.getId());
        assertEquals(submitted.getProcessInstanceId(), trace.get("processInstanceId"));
        assertTrue(((List<?>) trace.get("activities")).size() >= 2, "应有活动轨迹");
    }

    @Test
    void 驳回不执行且状态为REJECTED() {
        WorkOrderRecord submitted = service.submit("删除数据", "fixture-source",
                "DELETE FROM fixture_item WHERE id = 1", "alice", "alice");
        WorkOrderRecord rejected = service.approve(submitted.getId(), false, "不同意", "boss");
        assertEquals(WorkOrderRecord.STATUS_REJECTED, rejected.getStatus());
        assertEquals(null, rejected.getUpdateCount());
        // 已驳回的工单不能再审批
        assertThrows(IllegalStateException.class,
                () -> service.approve(submitted.getId(), true, "再试", "boss"));
        // 目标行仍在
        WorkOrderRecord reloaded = service.find(submitted.getId());
        assertEquals(WorkOrderRecord.STATUS_REJECTED, reloaded.getStatus());
    }

    @Test
    void 取消待审批工单不可再审批() {
        WorkOrderRecord submitted = service.submit("查询", "fixture-source",
                "SELECT * FROM fixture_item", "alice", "alice");
        WorkOrderRecord cancelled = service.cancel(submitted.getId(), "不需要了", "alice");
        assertEquals(WorkOrderRecord.STATUS_CANCELLED, cancelled.getStatus());
        assertThrows(IllegalStateException.class,
                () -> service.approve(submitted.getId(), true, "晚了", "boss"));
    }

    @Test
    void 列表按状态过滤() {
        service.submit("一", "fixture-source", "SELECT * FROM fixture_item", "alice", "alice");
        WorkOrderRecord second = service.submit("二", "fixture-source",
                "SELECT * FROM fixture_item", "alice", "alice");
        service.cancel(second.getId(), "取消", "alice");
        List<WorkOrderRecord> pending = service.list(WorkOrderRecord.STATUS_PENDING, null, 50);
        assertEquals(1, pending.size());
        assertEquals("一", pending.get(0).getTitle());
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
