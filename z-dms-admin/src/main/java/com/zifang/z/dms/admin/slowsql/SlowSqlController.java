package com.zifang.z.dms.admin.slowsql;

import com.zifang.z.dms.admin.auth.DmsPermissionPoint;
import com.zifang.z.dms.admin.auth.DmsPermissionService;
import com.zifang.z.dms.admin.web.dto.ApiResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 慢 SQL 审计接口：记录列表、统计与阈值配置。
 */
@RestController
@RequestMapping("/api/dms/slow-sql")
@ConditionalOnProperty(prefix = "z.dms", name = "store-enabled", havingValue = "true")
public class SlowSqlController {

    private final SlowSqlService slowSqlService;
    private final DmsPermissionService permissionService;

    public SlowSqlController(SlowSqlService slowSqlService, DmsPermissionService permissionService) {
        this.slowSqlService = slowSqlService;
        this.permissionService = permissionService;
    }

    @GetMapping("/capabilities")
    public ApiResult<Map<String, Object>> capabilities(HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_SLOW_SQL_VIEW, DmsPermissionPoint.DMS_SLOW_SQL_CONFIG);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", slowSqlService.isEnabled());
        out.put("thresholdMs", slowSqlService.getThresholdMs());
        out.put("canConfigure", permissionService.hasAny(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_SLOW_SQL_CONFIG));
        return ApiResult.ok(out);
    }

    @GetMapping("/records")
    public ApiResult<List<SlowSqlRecord>> records(
            @RequestParam(value = "datasourceId", required = false) String datasourceId,
            @RequestParam(value = "limit", defaultValue = "50") int limit,
            HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_SLOW_SQL_VIEW);
        return ApiResult.ok(slowSqlService.list(datasourceId, limit));
    }

    @GetMapping("/stats")
    public ApiResult<Map<String, Object>> stats(HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_SLOW_SQL_VIEW);
        return ApiResult.ok(slowSqlService.stats());
    }

    @PutMapping("/config")
    public ApiResult<Map<String, Object>> config(@RequestBody Map<String, Object> body,
                                                 HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_SLOW_SQL_CONFIG);
        Object raw = body == null ? null : body.get("thresholdMs");
        if (!(raw instanceof Number)) {
            throw new IllegalArgumentException("thresholdMs 必须是数字（毫秒）");
        }
        long value = slowSqlService.setThresholdMs(((Number) raw).longValue());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("thresholdMs", value);
        return ApiResult.ok(out);
    }
}
