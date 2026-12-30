package com.zifang.z.dms.admin.workorder;

/** SQL 审批工单一条记录（表 z_dms_workorder）。 */
public class WorkOrderRecord {
    public static final String STATUS_PENDING = "PENDING_APPROVAL";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_EXECUTED = "EXECUTED";
    public static final String STATUS_EXECUTE_FAILED = "EXECUTE_FAILED";
    public static final String STATUS_CANCELLED = "CANCELLED";

    private Long id;
    private String title;
    private String datasourceId;
    private String sqlText;
    private String sqlDigest;
    private String statementKind;
    private String status;
    private String applicant;
    private String approver;
    private String approveComment;
    private String processInstanceId;
    private String resultMessage;
    private Long updateCount;
    private Long rowCount;
    private long createdAt;
    private long updatedAt;
    private Long executedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDatasourceId() { return datasourceId; }
    public void setDatasourceId(String datasourceId) { this.datasourceId = datasourceId; }
    public String getSqlText() { return sqlText; }
    public void setSqlText(String sqlText) { this.sqlText = sqlText; }
    public String getSqlDigest() { return sqlDigest; }
    public void setSqlDigest(String sqlDigest) { this.sqlDigest = sqlDigest; }
    public String getStatementKind() { return statementKind; }
    public void setStatementKind(String statementKind) { this.statementKind = statementKind; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getApplicant() { return applicant; }
    public void setApplicant(String applicant) { this.applicant = applicant; }
    public String getApprover() { return approver; }
    public void setApprover(String approver) { this.approver = approver; }
    public String getApproveComment() { return approveComment; }
    public void setApproveComment(String approveComment) { this.approveComment = approveComment; }
    public String getProcessInstanceId() { return processInstanceId; }
    public void setProcessInstanceId(String processInstanceId) { this.processInstanceId = processInstanceId; }
    public String getResultMessage() { return resultMessage; }
    public void setResultMessage(String resultMessage) { this.resultMessage = resultMessage; }
    public Long getUpdateCount() { return updateCount; }
    public void setUpdateCount(Long updateCount) { this.updateCount = updateCount; }
    public Long getRowCount() { return rowCount; }
    public void setRowCount(Long rowCount) { this.rowCount = rowCount; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public Long getExecutedAt() { return executedAt; }
    public void setExecutedAt(Long executedAt) { this.executedAt = executedAt; }
}
