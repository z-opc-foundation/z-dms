package com.zifang.z.dms.admin.workorder;

import com.zifang.z.dms.admin.audit.AuditTrailService;
import com.zifang.z.dms.admin.auth.DmsCurrentUser;
import com.zifang.z.dms.admin.auth.DmsPermissionPoint;
import com.zifang.z.dms.admin.auth.DmsPermissionService;
import com.zifang.z.dms.admin.web.dto.ApiResult;
import com.zifang.z.dms.core.service.DataSourceService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SQL 审批工单接口（复用 z-wf 2.x 审批引擎）。
 */
@RestController
@RequestMapping("/api/dms/workorders")
@ConditionalOnProperty(prefix = "z.dms", name = "store-enabled", havingValue = "true")
public class WorkOrderController {

    private final WorkOrderService workOrderService;
    private final DataSourceService dataSourceService;
    private final DmsPermissionService permissionService;
    private final AuditTrailService auditTrailService;

    public WorkOrderController(WorkOrderService workOrderService,
                               DataSourceService dataSourceService,
                               DmsPermissionService permissionService,
                               AuditTrailService auditTrailService) {
        this.workOrderService = workOrderService;
        this.dataSourceService = dataSourceService;
        this.permissionService = permissionService;
        this.auditTrailService = auditTrailService;
    }

    @GetMapping("/capabilities")
    public ApiResult<Map<String, Object>> capabilities(HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_WORKORDER_VIEW,
                DmsPermissionPoint.DMS_WORKORDER_SUBMIT);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("canSubmit", permissionService.hasAny(user, DmsPermissionPoint.DMS_WORKORDER_SUBMIT));
        out.put("canApprove", permissionService.hasAny(user, DmsPermissionPoint.DMS_WORKORDER_APPROVE));
        out.put("executeOnApprove", true);
        return ApiResult.ok(out);
    }

    @GetMapping
    public ApiResult<List<WorkOrderRecord>> list(
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "datasourceId", required = false) String datasourceId,
            @RequestParam(value = "limit", defaultValue = "50") int limit,
            HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_WORKORDER_VIEW);
        return ApiResult.ok(workOrderService.list(status, datasourceId, limit));
    }

    @GetMapping("/{id}")
    public ApiResult<WorkOrderRecord> detail(@PathVariable("id") long id, HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_WORKORDER_VIEW);
        return ApiResult.ok(workOrderService.find(id));
    }

    @GetMapping("/{id}/trace")
    public ApiResult<Map<String, Object>> trace(@PathVariable("id") long id, HttpServletRequest request) {
        permissionService.require(permissionService.currentUser(request),
                DmsPermissionPoint.DMS_WORKORDER_VIEW);
        return ApiResult.ok(workOrderService.trace(id));
    }

    @PostMapping
    public ApiResult<WorkOrderRecord> submit(@RequestBody SubmitRequest body, HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_WORKORDER_SUBMIT);
        if (body == null || body.getSourceId() == null
                || dataSourceService.find(body.getSourceId()) == null) {
            throw new IllegalArgumentException("数据源未登记: " + (body == null ? null : body.getSourceId()));
        }
        if (body.getSql() == null || body.getSql().trim().isEmpty()) {
            throw new IllegalArgumentException("SQL 不能为空");
        }
        String operator = permissionService.operatorOf(request);
        String applicant = user.isAuthenticated() && user.getUserId() != null
                ? String.valueOf(user.getUserId()) : operator;
        WorkOrderRecord r = workOrderService.submit(body.getTitle(), body.getSourceId(),
                body.getSql(), applicant, operator);
        auditTrailService.recordUsage(body.getSourceId(), "WORKORDER_SUBMIT", operator, true,
                "workorder#" + r.getId() + " " + r.getSqlDigest(), null);
        return ApiResult.ok(r);
    }

    @PostMapping("/{id}/approve")
    public ApiResult<WorkOrderRecord> approve(@PathVariable("id") long id,
                                              @RequestBody ApproveRequest body,
                                              HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_WORKORDER_APPROVE);
        String operator = permissionService.operatorOf(request);
        boolean approved = body == null || body.getApproved() == null || body.getApproved();
        String comment = body == null ? null : body.getComment();
        WorkOrderRecord r = workOrderService.approve(id, approved, comment, operator);
        auditTrailService.recordUsage(r.getDatasourceId(),
                approved ? "WORKORDER_APPROVE" : "WORKORDER_REJECT", operator, true,
                "workorder#" + id + " status=" + r.getStatus(), null);
        return ApiResult.ok(r);
    }

    @PostMapping("/{id}/cancel")
    public ApiResult<WorkOrderRecord> cancel(@PathVariable("id") long id,
                                             @RequestBody(required = false) CancelRequest body,
                                             HttpServletRequest request) {
        DmsCurrentUser user = permissionService.currentUser(request);
        permissionService.require(user, DmsPermissionPoint.DMS_WORKORDER_SUBMIT);
        String operator = permissionService.operatorOf(request);
        WorkOrderRecord r = workOrderService.cancel(id, body == null ? null : body.getReason(), operator);
        auditTrailService.recordUsage(r.getDatasourceId(), "WORKORDER_CANCEL", operator, true,
                "workorder#" + id, null);
        return ApiResult.ok(r);
    }

    public static class SubmitRequest {
        private String title;
        private String sourceId;
        private String sql;

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getSourceId() { return sourceId; }
        public void setSourceId(String sourceId) { this.sourceId = sourceId; }
        public String getSql() { return sql; }
        public void setSql(String sql) { this.sql = sql; }
    }

    public static class ApproveRequest {
        private Boolean approved;
        private String comment;

        public Boolean getApproved() { return approved; }
        public void setApproved(Boolean approved) { this.approved = approved; }
        public String getComment() { return comment; }
        public void setComment(String comment) { this.comment = comment; }
    }

    public static class CancelRequest {
        private String reason;

        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }
    }
}
