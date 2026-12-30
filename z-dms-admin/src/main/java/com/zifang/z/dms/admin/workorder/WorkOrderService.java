package com.zifang.z.dms.admin.workorder;

import com.zifang.z.dms.admin.audit.AuditTrailService;
import com.zifang.z.dms.admin.slowsql.SlowSqlService;
import com.zifang.z.dms.core.explorer.SqlExecutionResult;
import com.zifang.z.dms.core.explorer.SqlExecutor;
import com.zifang.z.dms.core.explorer.SqlStatementGuard;
import com.zifang.z.wf.core.definition.WfDefinition;
import com.zifang.z.wf.core.definition.WfDefinitionException;
import com.zifang.z.wf.core.model.WfActivityInstance;
import com.zifang.z.wf.core.model.WfComment;
import com.zifang.z.wf.core.model.WfProcessInstance;
import com.zifang.z.wf.core.model.WfProcessStatus;
import com.zifang.z.wf.core.model.WfTask;
import com.zifang.z.wf.core.service.WfRepositoryService;
import com.zifang.z.wf.core.service.WfRuntimeService;
import com.zifang.z.wf.core.service.WfTaskService;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SQL 审批工单服务：提交 → z-wf 审批流 → 批准后执行。
 *
 * <p>流程定义（{@value #PROCESS_KEY}）在首次使用时幂等部署：已存在且源码一致则不重复部署（避免每次重启新增版本号）。
 */
public class WorkOrderService {

    private static final Logger log = LoggerFactory.getLogger(WorkOrderService.class);

    public static final String PROCESS_KEY = "dmsSqlApproval";

    public static final String BPMN_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\"\n"
            + "             xmlns:zifang=\"http://zifang.com/wf/bpmn/ext\"\n"
            + "             id=\"dmsSqlApprovalDefinitions\"\n"
            + "             targetNamespace=\"http://zifang.com/dms/workorder\">\n"
            + "    <process id=\"dmsSqlApproval\" name=\"SQL 审批工单\" isExecutable=\"true\" zifang:category=\"z-dms\">\n"
            + "        <startEvent id=\"start\" name=\"提交工单\"/>\n"
            + "        <userTask id=\"taskApprove\" name=\"SQL 审批\" zifang:category=\"审批\"/>\n"
            + "        <exclusiveGateway id=\"gwDecision\" name=\"审批结论\"/>\n"
            + "        <endEvent id=\"endApproved\" name=\"已批准\" zifang:resultExpression=\"'approved'\"/>\n"
            + "        <endEvent id=\"endRejected\" name=\"已驳回\" zifang:resultExpression=\"'rejected'\"/>\n"
            + "        <sequenceFlow id=\"f0\" sourceRef=\"start\" targetRef=\"taskApprove\"/>\n"
            + "        <sequenceFlow id=\"f1\" sourceRef=\"taskApprove\" targetRef=\"gwDecision\"/>\n"
            + "        <sequenceFlow id=\"f2\" sourceRef=\"gwDecision\" targetRef=\"endApproved\">\n"
            + "            <conditionExpression>approved == true</conditionExpression>\n"
            + "        </sequenceFlow>\n"
            + "        <sequenceFlow id=\"f3\" sourceRef=\"gwDecision\" targetRef=\"endRejected\" zifang:defaultFlow=\"true\"/>\n"
            + "    </process>\n"
            + "</definitions>\n";

    private final DmsWorkorderProperties props;
    private final JdbcWorkOrderStore store;
    private final WfRepositoryService repositoryService;
    private final WfRuntimeService runtimeService;
    private final WfTaskService taskService;
    private final SqlExecutor sqlExecutor;
    private final SqlStatementGuard guard;
    private final AuditTrailService auditTrailService;
    private final SlowSqlService slowSqlService;

    public WorkOrderService(DmsWorkorderProperties props,
                            JdbcWorkOrderStore store,
                            WfRepositoryService repositoryService,
                            WfRuntimeService runtimeService,
                            WfTaskService taskService,
                            SqlExecutor sqlExecutor,
                            SqlStatementGuard guard,
                            AuditTrailService auditTrailService,
                            SlowSqlService slowSqlService) {
        this.props = props;
        this.store = store;
        this.repositoryService = repositoryService;
        this.runtimeService = runtimeService;
        this.taskService = taskService;
        this.sqlExecutor = sqlExecutor;
        this.guard = guard;
        this.auditTrailService = auditTrailService;
        this.slowSqlService = slowSqlService;
    }

    @PostConstruct
    public void ensureProcessDeployed() {
        String key = props.getProcessKey();
        try {
            WfDefinition latest = repositoryService.getLatestDefinition(key);
            if (BPMN_XML.equals(latest.getSourceXml())) {
                return;
            }
        } catch (WfDefinitionException notFound) {
            // 首次部署
        }
        WfDefinition deployed = repositoryService.deployXml(BPMN_XML, key);
        log.info("z-dms 工单审批流程已部署: key={}, version={}", deployed.getKey(), deployed.getVersion());
    }

    /** 提交工单并启动 z-wf 审批流程。 */
    public WorkOrderRecord submit(String title, String datasourceId, String sql,
                                  String applicant, String operator) {
        String stripped = guard.check(sql, true);
        SqlStatementGuard.Kind kind = guard.classify(stripped);
        WorkOrderRecord r = new WorkOrderRecord();
        r.setTitle(trim(title, 200));
        r.setDatasourceId(datasourceId);
        r.setSqlText(sql);
        r.setSqlDigest(SqlStatementGuard.digest(sql, 300));
        r.setStatementKind(kind.name());
        r.setStatus(WorkOrderRecord.STATUS_PENDING);
        r.setApplicant(operator);
        long now = System.currentTimeMillis();
        r.setCreatedAt(now);
        r.setUpdatedAt(now);
        store.insert(r);

        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("workorderId", r.getId());
        vars.put("datasourceId", datasourceId);
        vars.put("statementKind", kind.name());
        vars.put("applicant", operator);
        vars.put("approved", Boolean.FALSE);
        String pid = runtimeService.startProcessInstance(props.getProcessKey(),
                "workorder-" + r.getId(), applicant == null ? operator : applicant, vars);
        if (pid == null) {
            throw new IllegalStateException("工单审批流程启动被否决（process=" + props.getProcessKey() + "）");
        }
        store.updateProcessInstanceId(r.getId(), pid);
        r.setProcessInstanceId(pid);
        return r;
    }

    /** 审批工单：批准后按配置自动执行 SQL；驳回则结束。 */
    public WorkOrderRecord approve(long id, boolean approved, String comment, String operator) {
        WorkOrderRecord r = requirePending(id, "审批");
        WfProcessInstance instance = runtimeService.getProcessInstance(r.getProcessInstanceId());
        if (instance == null || instance.getStatus() != WfProcessStatus.ACTIVE) {
            throw new IllegalStateException("工单流程不在进行中，无法审批");
        }
        WfTask task = firstOpenTask(r.getProcessInstanceId());
        if (task == null) {
            throw new IllegalStateException("工单没有待办的审批任务");
        }
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("approved", approved);
        runtimeService.completeTask(task.getId(), operator, comment, vars);

        WfProcessInstance done = runtimeService.getProcessInstance(r.getProcessInstanceId());
        String result = done == null ? null : done.getResult();
        if (approved && "approved".equals(result)) {
            store.updateApproval(r.getId(), WorkOrderRecord.STATUS_APPROVED, operator, comment);
            r.setStatus(WorkOrderRecord.STATUS_APPROVED);
            r.setApprover(operator);
            r.setApproveComment(comment);
            if (props.isExecuteOnApprove()) {
                return execute(r, operator);
            }
            return r;
        }
        store.updateApproval(r.getId(), WorkOrderRecord.STATUS_REJECTED, operator, comment);
        r.setStatus(WorkOrderRecord.STATUS_REJECTED);
        r.setApprover(operator);
        r.setApproveComment(comment);
        return r;
    }

    /** 执行已批准工单里的 SQL（写语句由审批授权放行）。 */
    private WorkOrderRecord execute(WorkOrderRecord r, String operator) {
        boolean isWrite = "WRITE".equals(r.getStatementKind());
        boolean allowWrite = isWrite && props.isAllowWriteExecution();
        if (isWrite && !allowWrite) {
            store.updateExecution(r.getId(), WorkOrderRecord.STATUS_EXECUTE_FAILED,
                    "工单写执行已关闭（z.dms.workorder.allow-write-execution=false）", null, null,
                    System.currentTimeMillis());
            r.setStatus(WorkOrderRecord.STATUS_EXECUTE_FAILED);
            r.setResultMessage("工单写执行已关闭（z.dms.workorder.allow-write-execution=false）");
            return r;
        }
        long start = System.currentTimeMillis();
        try {
            SqlExecutionResult result = sqlExecutor.execute(r.getDatasourceId(), r.getSqlText(), null, allowWrite);
            long rowCount = result.isHasResultSet()
                    ? result.getRows().size() : Math.max(0, result.getUpdateCount());
            String msg = "OK " + result.getDigest()
                    + (result.isHasResultSet() ? " rows=" + rowCount : " updated=" + rowCount);
            store.updateExecution(r.getId(), WorkOrderRecord.STATUS_EXECUTED, trim(msg, 1000),
                    result.isHasResultSet() ? null : result.getUpdateCount(),
                    result.isHasResultSet() ? (long) result.getRows().size() : null,
                    System.currentTimeMillis());
            r.setStatus(WorkOrderRecord.STATUS_EXECUTED);
            r.setResultMessage(trim(msg, 1000));
            if (result.isHasResultSet()) {
                r.setRowCount((long) result.getRows().size());
            } else {
                r.setUpdateCount(result.getUpdateCount());
            }
            r.setExecutedAt(System.currentTimeMillis());
            auditTrailService.recordUsage(r.getDatasourceId(), "WORKORDER_EXECUTE", operator, true,
                    r.getSqlDigest() + " " + msg, result.getLatencyMs());
            slowSqlService.recordIfSlow(r.getDatasourceId(), operator, "WORKORDER", r.getSqlText(),
                    result.getDigest(), result.getLatencyMs(), rowCount, true);
            return r;
        } catch (RuntimeException e) {
            long latency = System.currentTimeMillis() - start;
            String msg = trim(e.getClass().getSimpleName() + ": " + e.getMessage(), 1000);
            store.updateExecution(r.getId(), WorkOrderRecord.STATUS_EXECUTE_FAILED, msg, null, null,
                    System.currentTimeMillis());
            r.setStatus(WorkOrderRecord.STATUS_EXECUTE_FAILED);
            r.setResultMessage(msg);
            r.setExecutedAt(System.currentTimeMillis());
            auditTrailService.recordUsage(r.getDatasourceId(), "WORKORDER_EXECUTE", operator, false,
                    msg, latency);
            slowSqlService.recordIfSlow(r.getDatasourceId(), operator, "WORKORDER", r.getSqlText(),
                    r.getSqlDigest(), latency, 0, false);
            return r;
        }
    }

    /** 取消待审批工单（终止流程实例）。 */
    public WorkOrderRecord cancel(long id, String reason, String operator) {
        WorkOrderRecord r = requirePending(id, "取消");
        runtimeService.terminate(r.getProcessInstanceId(),
                reason == null || reason.trim().isEmpty() ? "工单取消" : reason);
        store.updateStatus(r.getId(), WorkOrderRecord.STATUS_CANCELLED, trim(reason, 1000));
        r.setStatus(WorkOrderRecord.STATUS_CANCELLED);
        r.setResultMessage(trim(reason, 1000));
        return r;
    }

    public WorkOrderRecord find(long id) {
        WorkOrderRecord r = store.find(id);
        if (r == null) {
            throw new IllegalArgumentException("工单不存在: " + id);
        }
        return r;
    }

    public List<WorkOrderRecord> list(String status, String datasourceId, int limit) {
        int capped = Math.min(Math.max(limit, 1), Math.max(1, props.getMaxListLimit()));
        return store.list(status, datasourceId, capped);
    }

    /** 审批轨迹（流程图活动）+ 评论（审批意见）。 */
    public Map<String, Object> trace(long id) {
        WorkOrderRecord r = find(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("workorderId", r.getId());
        out.put("processInstanceId", r.getProcessInstanceId());
        if (r.getProcessInstanceId() == null || r.getProcessInstanceId().trim().isEmpty()) {
            out.put("activities", Collections.emptyList());
            out.put("comments", Collections.emptyList());
            return out;
        }
        List<Map<String, Object>> activities = new ArrayList<>();
        for (WfActivityInstance a : runtimeService.getTrail(r.getProcessInstanceId())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("activityId", a.getActivityId());
            m.put("activityName", a.getActivityName());
            m.put("activityType", a.getActivityType());
            m.put("assignee", a.getAssignee());
            m.put("startTime", a.getStartTime() == null ? null : a.getStartTime().getTime());
            m.put("endTime", a.getEndTime() == null ? null : a.getEndTime().getTime());
            m.put("durationMillis", a.getDurationMillis());
            m.put("outcome", a.getOutcome());
            m.put("detail", a.getDetail());
            activities.add(m);
        }
        List<Map<String, Object>> comments = new ArrayList<>();
        for (WfComment c : runtimeService.getComments(r.getProcessInstanceId())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("taskId", c.getTaskId());
            m.put("userId", c.getUserId());
            m.put("type", c.getType());
            m.put("content", c.getContent());
            m.put("time", c.getTime() == null ? null : c.getTime().getTime());
            comments.add(m);
        }
        out.put("activities", activities);
        out.put("comments", comments);
        return out;
    }

    private WorkOrderRecord requirePending(long id, String action) {
        WorkOrderRecord r = find(id);
        if (!WorkOrderRecord.STATUS_PENDING.equals(r.getStatus())) {
            throw new IllegalStateException("工单当前状态为 " + r.getStatus() + "，不能" + action);
        }
        return r;
    }

    private WfTask firstOpenTask(String processInstanceId) {
        List<WfTask> open = taskService.getOpenTasks(processInstanceId);
        return open == null || open.isEmpty() ? null : open.get(0);
    }

    private static String trim(String v, int max) {
        if (v == null) {
            return null;
        }
        String flat = v.replace('\n', ' ').replace('\r', ' ').trim();
        return flat.length() <= max ? flat : flat.substring(0, max);
    }
}
