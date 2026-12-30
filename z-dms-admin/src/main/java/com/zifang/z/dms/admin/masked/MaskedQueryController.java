package com.zifang.z.dms.admin.masked;

import com.zifang.z.dms.admin.audit.AuditTrailService;
import com.zifang.z.dms.admin.auth.DmsCurrentUser;
import com.zifang.z.dms.admin.auth.DmsPermissionPoint;
import com.zifang.z.dms.admin.auth.DmsPermissionService;
import com.zifang.z.dms.admin.slowsql.SlowSqlService;
import com.zifang.z.dms.admin.web.dto.ApiResult;
import com.zifang.z.dms.core.model.DataSourceDef;
import com.zifang.z.dms.core.service.DataSourceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 脱敏查询台接口：只读查询 + 敏感识别 + 脱敏结果展示。
 */
@RestController
@RequestMapping("/api/dms/masked")
@ConditionalOnProperty(prefix = "z.dms", name = "store-enabled", havingValue = "true")
public class MaskedQueryController {

    private final MaskedQueryService maskedQueryService;
    private final DataSourceService dataSourceService;
    private final DmsPermissionService permissionService;
    private final AuditTrailService auditTrailService;
    private final SlowSqlService slowSqlService;

    public MaskedQueryController(MaskedQueryService maskedQueryService,
                                 DataSourceService dataSourceService,
                                 DmsPermissionService permissionService,
                                 AuditTrailService auditTrailService,
                                 SlowSqlService slowSqlService) {
        this.maskedQueryService = maskedQueryService;
        this.dataSourceService = dataSourceService;
        this.permissionService = permissionService;
        this.auditTrailService = auditTrailService;
        this.slowSqlService = slowSqlService;
    }

    @GetMapping("/capabilities")
    public ApiResult<Map<String, Object>> capabilities(HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_MASKED_QUERY);
        DmsMaskedQueryProperties props = maskedQueryService.props();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("maxRows", props.getMaxRows());
        out.put("maxSqlLength", props.getMaxSqlLength());
        out.put("timeoutSeconds", props.getTimeoutSeconds());
        out.put("readOnly", true);
        out.put("fallbackPolicy", MaskedQueryService.FALLBACK_POLICY_ID);
        return ApiResult.ok(out);
    }

    /** 脱敏查询可用数据源（最小视图）。 */
    @GetMapping("/sources")
    public ApiResult<List<Map<String, Object>>> sources(HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_MASKED_QUERY);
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

    /** 执行只读 SQL 并返回脱敏结果。 */
    @PostMapping("/query")
    public ApiResult<MaskedQueryService.MaskedQueryResult> query(@RequestBody MaskedQueryRequest body,
                                                                 HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_MASKED_QUERY);
        if (body == null || body.getSourceId() == null
                || dataSourceService.find(body.getSourceId()) == null) {
            throw new IllegalArgumentException("数据源未登记: " + (body == null ? null : body.getSourceId()));
        }
        String operator = permissionService.operatorOf(request);
        long start = System.currentTimeMillis();
        MaskedQueryService.MaskedQueryResult result;
        try {
            result = maskedQueryService.query(body.getSourceId(), body.getSql(), body.getMaxRows());
        } catch (RuntimeException e) {
            auditTrailService.recordUsage(body.getSourceId(), "MASKED_QUERY", operator, false,
                    trim(e.getClass().getSimpleName() + ": " + e.getMessage()),
                    System.currentTimeMillis() - start);
            throw e;
        }
        auditTrailService.recordUsage(body.getSourceId(), "MASKED_QUERY", operator, true,
                "MASKED " + result.getDigest() + " rows=" + result.getRowCount()
                        + " hits=" + result.getHitCount(), result.getLatencyMs());
        slowSqlService.recordIfSlow(body.getSourceId(), operator, "MASKED", body.getSql(),
                result.getDigest(), result.getLatencyMs(), result.getRowCount(), true);
        return ApiResult.ok(result);
    }

    private static String trim(String v) {
        if (v == null) {
            return null;
        }
        String flat = v.replace('\n', ' ').replace('\r', ' ').trim();
        return flat.length() <= 1000 ? flat : flat.substring(0, 1000);
    }

    public static class MaskedQueryRequest {
        private String sourceId;
        private String sql;
        private Integer maxRows;

        public String getSourceId() { return sourceId; }
        public void setSourceId(String sourceId) { this.sourceId = sourceId; }
        public String getSql() { return sql; }
        public void setSql(String sql) { this.sql = sql; }
        public Integer getMaxRows() { return maxRows; }
        public void setMaxRows(Integer maxRows) { this.maxRows = maxRows; }
    }
}
