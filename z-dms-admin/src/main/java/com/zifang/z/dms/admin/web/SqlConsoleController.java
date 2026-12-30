package com.zifang.z.dms.admin.web;

import com.zifang.z.dms.admin.audit.AuditTrailService;
import com.zifang.z.dms.admin.auth.DmsCurrentUser;
import com.zifang.z.dms.admin.auth.DmsPermissionDeniedException;
import com.zifang.z.dms.admin.auth.DmsPermissionPoint;
import com.zifang.z.dms.admin.auth.DmsPermissionService;
import com.zifang.z.dms.admin.console.DmsConsoleProperties;
import com.zifang.z.dms.admin.slowsql.SlowSqlService;
import com.zifang.z.dms.admin.store.JdbcSqlHistoryStore;
import com.zifang.z.dms.admin.store.JdbcSqlHistoryStore.SqlHistoryRecord;
import com.zifang.z.dms.admin.web.dto.ApiResult;
import com.zifang.z.dms.core.explorer.SqlExecutionResult;
import com.zifang.z.dms.core.explorer.SqlExecutor;
import com.zifang.z.dms.core.explorer.SqlScriptSplitter;
import com.zifang.z.dms.core.explorer.SqlStatementGuard;
import com.zifang.z.dms.core.service.DataSourceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SQL 控制台（真执行，不是回显）。
 *
 * <p><b>权限分离</b>：
 * <ul>
 *   <li>查询语句 → {@code DMS_SQL_EXECUTE}；</li>
 *   <li>写语句 → {@code DMS_SQL_EXECUTE} + {@code DMS_SQL_WRITE}，
 *       且服务端 {@code z.dms.console.write-enabled=true}（默认关）——
 *       两道闸少一道都过不去。</li>
 * </ul>
 *
 * <p><b>审计双落</b>：每次执行都写使用流水（z_dms_datasource_usage_log，digest 摘要）
 * 与执行历史（z_dms_sql_history，原文 + 结论），失败也留痕（根因 + 耗时）。
 */
@RestController
@RequestMapping("/api/dms/console")
@ConditionalOnProperty(prefix = "z.dms", name = "store-enabled", havingValue = "true")
public class SqlConsoleController {

    private final DataSourceService dataSourceService;
    private final SqlExecutor sqlExecutor;
    private final SqlStatementGuard guard;
    private final DmsConsoleProperties consoleProps;
    private final DmsPermissionService permissionService;
    private final JdbcSqlHistoryStore historyStore;
    private final AuditTrailService auditTrailService;
    private final SlowSqlService slowSqlService;

    public SqlConsoleController(DataSourceService dataSourceService,
                                SqlExecutor sqlExecutor,
                                SqlStatementGuard guard,
                                DmsConsoleProperties consoleProps,
                                DmsPermissionService permissionService,
                                JdbcSqlHistoryStore historyStore,
                                AuditTrailService auditTrailService,
                                SlowSqlService slowSqlService) {
        this.dataSourceService = dataSourceService;
        this.sqlExecutor = sqlExecutor;
        this.guard = guard;
        this.consoleProps = consoleProps;
        this.permissionService = permissionService;
        this.historyStore = historyStore;
        this.auditTrailService = auditTrailService;
        this.slowSqlService = slowSqlService;
    }

    /** 控制台能力位（前端决定编辑器上方提示与按钮显隐）。 */
    @GetMapping("/capabilities")
    public ApiResult<Map<String, Object>> capabilities(HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("writeEnabled", consoleProps.isWriteEnabled());
        out.put("canWrite", consoleProps.isWriteEnabled()
                && permissionService.hasAny(user, DmsPermissionPoint.DMS_SQL_WRITE));
        out.put("maxRows", consoleProps.getMaxRows());
        out.put("maxSqlLength", consoleProps.getMaxSqlLength());
        out.put("timeoutSeconds", consoleProps.getTimeoutSeconds());
        out.put("maxImportStatements", consoleProps.getMaxImportStatements());
        return ApiResult.ok(out);
    }

    /**
     * 执行一条 SQL（单语句；查询/写权限分离见类注释）。
     */
    @PostMapping("/execute")
    public ApiResult<Map<String, Object>> execute(@RequestBody ExecuteRequest body,
                                                  HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_SQL_EXECUTE);
        if (dataSourceService.find(body.getSourceId()) == null) {
            throw new IllegalArgumentException("数据源未登记: " + body.getSourceId());
        }
        SqlStatementGuard.Kind kind = guard.classify(guard.check(body.getSql(), true));
        boolean allowWrite = kind == SqlStatementGuard.Kind.WRITE;
        if (allowWrite) {
            if (!consoleProps.isWriteEnabled()) {
                throw new DmsPermissionDeniedException(
                        "服务端未开启写执行（z.dms.console.write-enabled=false）");
            }
            permissionService.require(user, DmsPermissionPoint.DMS_SQL_WRITE);
        }
        String operator = permissionService.operatorOf(request);
        SqlExecutionResult result;
        long start = System.currentTimeMillis();
        try {
            result = sqlExecutor.execute(body.getSourceId(), body.getSql(), body.getMaxRows(), allowWrite);
            record(body, kind.name(), operator, true, result, null);
            auditTrailService.recordUsage(body.getSourceId(), "SQL_EXECUTE", operator, true,
                    kind.name() + " " + result.getDigest(), result.getLatencyMs());
            long rowCount = result.isHasResultSet() ? result.getRows().size()
                    : Math.max(0, result.getUpdateCount());
            slowSqlService.recordIfSlow(body.getSourceId(), operator, "CONSOLE", body.getSql(),
                    result.getDigest(), result.getLatencyMs(), rowCount, true);
        } catch (RuntimeException e) {
            long latency = System.currentTimeMillis() - start;
            record(body, kind.name(), operator, false, null,
                    e.getClass().getSimpleName() + ": " + e.getMessage());
            auditTrailService.recordUsage(body.getSourceId(), "SQL_EXECUTE", operator, false,
                    kind.name() + " " + trim(e.getMessage()), latency);
            slowSqlService.recordIfSlow(body.getSourceId(), operator, "CONSOLE", body.getSql(),
                    SqlStatementGuard.digest(body.getSql(), 300), latency, 0, false);
            throw e;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sourceId", result.getSourceId());
        out.put("digest", result.getDigest());
        out.put("columns", result.getColumns());
        out.put("rows", result.getRows());
        out.put("hasResultSet", result.isHasResultSet());
        out.put("updateCount", result.getUpdateCount());
        out.put("truncated", result.isTruncated());
        out.put("latencyMs", result.getLatencyMs());
        out.put("statementKind", kind.name());
        return ApiResult.ok(out);
    }

    /**
     * SQL 脚本导入：按顶层分号拆成多条语句顺序执行（DDL / DML 脚本）。
     * 写通道与单条写语句同闸：write-enabled + DMS_SQL_WRITE；任一条失败即停并回报位置。
     */
    @PostMapping("/import")
    public ApiResult<Map<String, Object>> importScript(@RequestBody ExecuteRequest body,
                                                       HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_SQL_EXECUTE);
        permissionService.require(user, DmsPermissionPoint.DMS_SQL_WRITE);
        if (!consoleProps.isWriteEnabled()) {
            throw new DmsPermissionDeniedException(
                    "服务端未开启写执行（z.dms.console.write-enabled=false）");
        }
        if (body == null || body.getSourceId() == null || dataSourceService.find(body.getSourceId()) == null) {
            throw new IllegalArgumentException("数据源未登记: " + (body == null ? null : body.getSourceId()));
        }
        String script = body.getSql();
        if (script == null || script.trim().isEmpty()) {
            throw new IllegalArgumentException("SQL 脚本不能为空");
        }
        if (script.length() > consoleProps.getMaxImportLength()) {
            throw new IllegalArgumentException("SQL 脚本长度 " + script.length()
                    + " 超过上限 " + consoleProps.getMaxImportLength() + " 字符");
        }
        List<String> statements = SqlScriptSplitter.split(script);
        if (statements.isEmpty()) {
            throw new IllegalArgumentException("脚本里没有可执行语句");
        }
        if (statements.size() > consoleProps.getMaxImportStatements()) {
            throw new IllegalArgumentException("脚本包含 " + statements.size()
                    + " 条语句，超过单次导入上限 " + consoleProps.getMaxImportStatements());
        }
        String operator = permissionService.operatorOf(request);
        List<Map<String, Object>> results = new ArrayList<>();
        long totalStart = System.currentTimeMillis();
        long totalUpdated = 0;
        int succeeded = 0;
        for (int i = 0; i < statements.size(); i++) {
            String stmt = statements.get(i);
            int index = i + 1;
            String kindName;
            try {
                kindName = guard.classify(guard.check(stmt, true)).name();
            } catch (RuntimeException e) {
                recordStatement(body.getSourceId(), stmt, "WRITE", operator, false, null,
                        e.getClass().getSimpleName() + ": " + e.getMessage());
                auditTrailService.recordUsage(body.getSourceId(), "SQL_IMPORT", operator, false,
                        "第 " + index + " 条校验失败: " + trim(e.getMessage()),
                        System.currentTimeMillis() - totalStart);
                throw new IllegalArgumentException("第 " + index + " 条语句校验失败（前 " + succeeded
                        + " 条已成功）: " + e.getMessage(), e);
            }
            boolean allowWrite = "WRITE".equals(kindName);
            try {
                SqlExecutionResult result = sqlExecutor.execute(body.getSourceId(), stmt,
                        body.getMaxRows(), allowWrite);
                recordStatement(body.getSourceId(), stmt, kindName, operator, true, result, null);
                auditTrailService.recordUsage(body.getSourceId(), "SQL_IMPORT", operator, true,
                        "第 " + index + " 条 " + kindName + " " + result.getDigest(), result.getLatencyMs());
                slowSqlService.recordIfSlow(body.getSourceId(), operator, "CONSOLE", stmt,
                        result.getDigest(), result.getLatencyMs(),
                        result.isHasResultSet() ? result.getRows().size()
                                : Math.max(0, result.getUpdateCount()), true);
                succeeded++;
                if (!result.isHasResultSet()) {
                    totalUpdated += Math.max(0, result.getUpdateCount());
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("index", index);
                item.put("digest", result.getDigest());
                item.put("statementKind", kindName);
                item.put("hasResultSet", result.isHasResultSet());
                item.put("updateCount", result.getUpdateCount());
                item.put("rowCount", result.isHasResultSet() ? result.getRows().size() : result.getUpdateCount());
                item.put("truncated", result.isTruncated());
                item.put("latencyMs", result.getLatencyMs());
                results.add(item);
            } catch (RuntimeException e) {
                long stmtStart = System.currentTimeMillis();
                recordStatement(body.getSourceId(), stmt, kindName, operator, false, null,
                        e.getClass().getSimpleName() + ": " + e.getMessage());
                auditTrailService.recordUsage(body.getSourceId(), "SQL_IMPORT", operator, false,
                        "第 " + index + " 条执行失败: " + trim(e.getMessage()),
                        System.currentTimeMillis() - totalStart);
                slowSqlService.recordIfSlow(body.getSourceId(), operator, "CONSOLE", stmt,
                        SqlStatementGuard.digest(stmt, 300),
                        System.currentTimeMillis() - stmtStart, 0, false);
                throw new IllegalStateException("第 " + index + " 条语句执行失败（前 " + succeeded
                        + " 条已成功）: " + e.getMessage(), e);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sourceId", body.getSourceId());
        out.put("total", statements.size());
        out.put("succeeded", succeeded);
        out.put("totalUpdateCount", totalUpdated);
        out.put("totalLatencyMs", System.currentTimeMillis() - totalStart);
        out.put("results", results);
        return ApiResult.ok(out);
    }

    /** 执行历史（谁的、何时、执行了什么、成败与耗时）。 */
    @GetMapping("/history")
    public ApiResult<?> history(@RequestParam(value = "datasourceId", required = false) String datasourceId,
                                @RequestParam(value = "limit", defaultValue = "50") int limit,
                                HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_AUDIT_VIEW);
        return ApiResult.ok(historyStore.list(datasourceId, Math.min(Math.max(limit, 1), 200)));
    }

    private void record(ExecuteRequest body, String kindName, String operator, boolean success,
                        SqlExecutionResult result, String error) {
        recordStatement(body.getSourceId(), body.getSql(), kindName, operator, success, result, error);
    }

    private void recordStatement(String sourceId, String sql, String kindName, String operator,
                                 boolean success, SqlExecutionResult result, String error) {
        SqlHistoryRecord r = new SqlHistoryRecord();
        r.setDatasourceId(sourceId);
        r.setOperator(operator);
        r.setSqlDigest(SqlStatementGuard.digest(sql, 300));
        r.setSqlText(sql);
        r.setStatementKind(kindName);
        r.setSuccess(success);
        if (result != null) {
            r.setRowCount(result.isHasResultSet() ? result.getRows().size() : result.getUpdateCount());
            r.setLatencyMs(result.getLatencyMs());
        } else {
            r.setRowCount(0);
        }
        r.setErrorMessage(error == null ? null : trim(error));
        r.setExecutedAt(System.currentTimeMillis());
        historyStore.save(r);
    }

    private static String trim(String v) {
        if (v == null) {
            return null;
        }
        String flat = v.replace('\n', ' ').replace('\r', ' ').trim();
        return flat.length() <= 1000 ? flat : flat.substring(0, 1000);
    }

    /** 执行请求体。 */
    public static class ExecuteRequest {
        private String sourceId;
        private String sql;
        private Integer maxRows;

        public String getSourceId() {
            return sourceId;
        }

        public void setSourceId(String sourceId) {
            this.sourceId = sourceId;
        }

        public String getSql() {
            return sql;
        }

        public void setSql(String sql) {
            this.sql = sql;
        }

        public Integer getMaxRows() {
            return maxRows;
        }

        public void setMaxRows(Integer maxRows) {
            this.maxRows = maxRows;
        }
    }
}
