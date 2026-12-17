package com.zifang.z.dms.admin.web;

import com.zifang.z.dms.admin.audit.AuditTrailService;
import com.zifang.z.dms.admin.auth.DmsCurrentUser;
import com.zifang.z.dms.admin.auth.DmsPermissionDeniedException;
import com.zifang.z.dms.admin.auth.DmsPermissionPoint;
import com.zifang.z.dms.admin.auth.DmsPermissionService;
import com.zifang.z.dms.admin.console.DmsConsoleProperties;
import com.zifang.z.dms.admin.web.dto.ApiResult;
import com.zifang.z.dms.core.explorer.RowMutation;
import com.zifang.z.dms.core.explorer.RowMutationResult;
import com.zifang.z.dms.core.explorer.SchemaExplorer;
import com.zifang.z.dms.core.explorer.SchemaObject;
import com.zifang.z.dms.core.explorer.TableDataEditor;
import com.zifang.z.dms.core.explorer.TableDataExporter;
import com.zifang.z.dms.core.explorer.TableDataReader;
import com.zifang.z.dms.core.explorer.TableQuery;
import com.zifang.z.dms.core.model.DataSourceDef;
import com.zifang.z.dms.core.service.DataSourceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
 * 数据浏览（phpMyAdmin / Adminer 的「结构 + 内容」两屏的后端）。
 *
 * <p><b>权限口径</b>：
 * <ul>
 *   <li>结构（库 / 表 / 字段 / DDL）→ {@code DMS_SCHEMA_VIEW}；</li>
 *   <li>表数据分页 → {@code DMS_DATA_VIEW}；</li>
 *   <li>数据源候选清单 → {@code DMS_SCHEMA_VIEW}（DATA_VIEW 单权限的用户也要能选库浏览，
 *       所以这里返回<b>最小视图</b>：id / name / type，不带 credentialRef 与连接属性）。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/dms/explorer")
public class ExplorerController {

    private final DataSourceService dataSourceService;
    private final SchemaExplorer schemaExplorer;
    private final TableDataReader tableDataReader;
    private final TableDataEditor tableDataEditor;
    private final TableDataExporter tableDataExporter;
    private final DmsConsoleProperties consoleProps;
    private final AuditTrailService auditTrailService;
    private final DmsPermissionService permissionService;

    public ExplorerController(DataSourceService dataSourceService,
                              SchemaExplorer schemaExplorer,
                              TableDataReader tableDataReader,
                              TableDataEditor tableDataEditor,
                              TableDataExporter tableDataExporter,
                              DmsConsoleProperties consoleProps,
                              AuditTrailService auditTrailService,
                              DmsPermissionService permissionService) {
        this.dataSourceService = dataSourceService;
        this.schemaExplorer = schemaExplorer;
        this.tableDataReader = tableDataReader;
        this.tableDataEditor = tableDataEditor;
        this.tableDataExporter = tableDataExporter;
        this.consoleProps = consoleProps;
        this.auditTrailService = auditTrailService;
        this.permissionService = permissionService;
    }

    /** 浏览页能力位：前端据此决定是否显示行编辑 / 导入导出按钮。 */
    @GetMapping("/capabilities")
    public ApiResult<Map<String, Object>> capabilities(HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("writeEnabled", consoleProps.isWriteEnabled());
        out.put("canWrite", consoleProps.isWriteEnabled()
                && permissionService.hasAny(user, DmsPermissionPoint.DMS_SQL_WRITE));
        out.put("maxPageSize", consoleProps.getMaxPageSize());
        return ApiResult.ok(out);
    }

    /** 可浏览的数据源清单（最小视图：id / name / type，没有凭据引用与连接属性）。 */
    @GetMapping("/sources")
    public ApiResult<List<Map<String, Object>>> sources(HttpServletRequest request) {
        permissionService.require(currentUser(request), DmsPermissionPoint.DMS_SCHEMA_VIEW);
        List<Map<String, Object>> out = new ArrayList<>();
        for (DataSourceDef def : dataSourceService.list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", def.getId());
            m.put("name", def.getName());
            m.put("type", def.getType() == null ? null : def.getType().name());
            out.add(m);
        }
        return ApiResult.ok(out);
    }

    /** 某数据源的库清单。 */
    @GetMapping("/{id}/schemas")
    public ApiResult<List<SchemaObject>> schemas(@PathVariable("id") String id,
                                                 HttpServletRequest request) {
        permissionService.require(currentUser(request), DmsPermissionPoint.DMS_SCHEMA_VIEW);
        requireRegistered(id);
        return ApiResult.ok(schemaExplorer.listSchemas(id));
    }

    /** 某库下的表 / 视图清单。 */
    @GetMapping("/{id}/tables")
    public ApiResult<List<SchemaObject>> tables(@PathVariable("id") String id,
                                                @RequestParam(value = "schema", required = false) String schema,
                                                @RequestParam(value = "kind", required = false) String kind,
                                                HttpServletRequest request) {
        permissionService.require(currentUser(request), DmsPermissionPoint.DMS_SCHEMA_VIEW);
        requireRegistered(id);
        return ApiResult.ok(schemaExplorer.listTables(id, schema, kind));
    }

    /** 表结构（字段 + 索引 + 建表语句）。 */
    @GetMapping("/{id}/table")
    public ApiResult<?> tableDetail(@PathVariable("id") String id,
                                    @RequestParam("schema") String schema,
                                    @RequestParam("table") String table,
                                    HttpServletRequest request) {
        permissionService.require(currentUser(request), DmsPermissionPoint.DMS_SCHEMA_VIEW);
        requireRegistered(id);
        return ApiResult.ok(schemaExplorer.describeTable(id, schema, table));
    }

    /**
     * 表数据分页（筛选 + 排序；防注入三件套：表名元数据解析、列名白名单、参数化过滤值）。
     */
    @PostMapping("/{id}/rows")
    public ApiResult<?> rows(@PathVariable("id") String id,
                             @RequestBody TableQuery query,
                             HttpServletRequest request) {
        permissionService.require(currentUser(request), DmsPermissionPoint.DMS_DATA_VIEW);
        requireRegistered(id);
        return ApiResult.ok(tableDataReader.read(id, query));
    }

    /** 表数据导出（CSV / JSON / SQL INSERT 脚本）；过滤与排序口径同分页查询。 */
    @PostMapping("/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable("id") String id,
                                         @RequestBody ExportRequest body,
                                         HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_DATA_VIEW);
        requireRegistered(id);
        TableQuery query = body == null ? null : body.getQuery();
        String format = body == null || body.getFormat() == null ? TableDataExporter.FORMAT_CSV
                : body.getFormat().trim().toLowerCase();
        String operator = permissionService.operatorOf(request);
        long start = System.currentTimeMillis();
        String content;
        try {
            content = tableDataExporter.export(id, query, format, body == null || body.getMaxRows() == null
                    ? 0 : body.getMaxRows());
            auditTrailService.recordUsage(id, "EXPORT_TABLE", operator, true,
                    describe(query) + " format=" + format, System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            auditTrailService.recordUsage(id, "EXPORT_TABLE", operator, false,
                    trim(e.getMessage()), System.currentTimeMillis() - start);
            throw e;
        }
        String safeTable = query == null || query.getTable() == null ? "table"
                : query.getTable().replaceAll("[^A-Za-z0-9_.-]", "_");
        if (safeTable.isEmpty()) {
            safeTable = "table";
        }
        byte[] bytes = content.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        MediaType mediaType;
        if (TableDataExporter.FORMAT_CSV.equals(format)) {
            mediaType = MediaType.parseMediaType("text/csv;charset=UTF-8");
            byte[] withBom = new byte[bytes.length + 3];
            withBom[0] = (byte) 0xEF;
            withBom[1] = (byte) 0xBB;
            withBom[2] = (byte) 0xBF;
            System.arraycopy(bytes, 0, withBom, 3, bytes.length);
            bytes = withBom;
        } else if (TableDataExporter.FORMAT_JSON.equals(format)) {
            mediaType = MediaType.parseMediaType("application/json;charset=UTF-8");
        } else {
            mediaType = MediaType.parseMediaType("text/plain;charset=UTF-8");
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(mediaType);
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + safeTable + "." + format + "\"");
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    /** 新增一行（行级写入：写闸关时拒绝；需 DMS_DATA_VIEW + DMS_SQL_WRITE）。 */
    @PostMapping("/{id}/rows/insert")
    public ApiResult<RowMutationResult> insertRow(@PathVariable("id") String id,
                                                  @RequestBody RowMutation mutation,
                                                  HttpServletRequest request) {
        requireRowWrite(id, request);
        return mutate(id, mutation, "ROW_INSERT", request, true);
    }

    /** 按主键修改一行。 */
    @PostMapping("/{id}/rows/update")
    public ApiResult<RowMutationResult> updateRow(@PathVariable("id") String id,
                                                  @RequestBody RowMutation mutation,
                                                  HttpServletRequest request) {
        requireRowWrite(id, request);
        return mutate(id, mutation, "ROW_UPDATE", request, false);
    }

    /** 按主键删除一行。 */
    @PostMapping("/{id}/rows/delete")
    public ApiResult<RowMutationResult> deleteRow(@PathVariable("id") String id,
                                                  @RequestBody RowMutation mutation,
                                                  HttpServletRequest request) {
        requireRowWrite(id, request);
        return mutate(id, mutation, "ROW_DELETE", request, null);
    }

    private void requireRowWrite(String id, HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_DATA_VIEW);
        permissionService.require(user, DmsPermissionPoint.DMS_SQL_WRITE);
        if (!consoleProps.isWriteEnabled()) {
            throw new DmsPermissionDeniedException(
                    "服务端未开启写执行（z.dms.console.write-enabled=false）");
        }
        requireRegistered(id);
    }

    private ApiResult<RowMutationResult> mutate(String id, RowMutation mutation, String usageAction,
                                                HttpServletRequest request, Boolean insert) {
        String operator = permissionService.operatorOf(request);
        long start = System.currentTimeMillis();
        try {
            RowMutationResult result;
            if (insert != null && insert) {
                result = tableDataEditor.insert(id, mutation);
            } else if (insert != null) {
                result = tableDataEditor.update(id, mutation);
            } else {
                result = tableDataEditor.delete(id, mutation);
            }
            auditTrailService.recordUsage(id, usageAction, operator, true,
                    describeMutation(mutation, result), System.currentTimeMillis() - start);
            return ApiResult.ok(result);
        } catch (RuntimeException e) {
            auditTrailService.recordUsage(id, usageAction, operator, false,
                    trim((mutation == null ? "" : (mutation.getSchema() + "." + mutation.getTable() + " "))
                            + e.getMessage()), System.currentTimeMillis() - start);
            throw e;
        }
    }

    private static String describe(TableQuery query) {
        if (query == null) {
            return "table=?";
        }
        return query.getSchema() + "." + query.getTable();
    }

    private static String describeMutation(RowMutation m, RowMutationResult r) {
        String table = r == null ? (m == null ? "?" : m.getSchema() + "." + m.getTable())
                : r.getSchema() + "." + r.getTable();
        return table + " affected=" + (r == null ? 0 : r.getAffected());
    }

    private static String trim(String v) {
        if (v == null) {
            return null;
        }
        String flat = v.replace('\n', ' ').replace('\r', ' ').trim();
        return flat.length() <= 1000 ? flat : flat.substring(0, 1000);
    }

    private DmsCurrentUser currentUser(HttpServletRequest request) {
        return permissionService.currentUser(request);
    }

    private void requireRegistered(String id) {
        if (dataSourceService.find(id) == null) {
            throw new IllegalArgumentException("数据源未登记: " + id);
        }
    }

    /** 导出请求体。 */
    public static class ExportRequest {
        private TableQuery query;
        private String format;
        private Integer maxRows;

        public TableQuery getQuery() {
            return query;
        }

        public void setQuery(TableQuery query) {
            this.query = query;
        }

        public String getFormat() {
            return format;
        }

        public void setFormat(String format) {
            this.format = format;
        }

        public Integer getMaxRows() {
            return maxRows;
        }

        public void setMaxRows(Integer maxRows) {
            this.maxRows = maxRows;
        }
    }
}
