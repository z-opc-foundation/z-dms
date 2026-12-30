package com.zifang.z.dms.admin.slowsql;

/** 一条慢 SQL 审计记录。 */
public class SlowSqlRecord {
    private Long id;
    private String datasourceId;
    private String operator;
    /** 入口：CONSOLE / WORKORDER / MASKED */
    private String source;
    private String sqlDigest;
    private String sqlText;
    private long latencyMs;
    private long rowCount;
    private long thresholdMs;
    private boolean success;
    private long occurredAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getDatasourceId() { return datasourceId; }
    public void setDatasourceId(String datasourceId) { this.datasourceId = datasourceId; }
    public String getOperator() { return operator; }
    public void setOperator(String operator) { this.operator = operator; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getSqlDigest() { return sqlDigest; }
    public void setSqlDigest(String sqlDigest) { this.sqlDigest = sqlDigest; }
    public String getSqlText() { return sqlText; }
    public void setSqlText(String sqlText) { this.sqlText = sqlText; }
    public long getLatencyMs() { return latencyMs; }
    public void setLatencyMs(long latencyMs) { this.latencyMs = latencyMs; }
    public long getRowCount() { return rowCount; }
    public void setRowCount(long rowCount) { this.rowCount = rowCount; }
    public long getThresholdMs() { return thresholdMs; }
    public void setThresholdMs(long thresholdMs) { this.thresholdMs = thresholdMs; }
    public boolean isSuccess() { return success; }
    public void setSuccess(boolean success) { this.success = success; }
    public long getOccurredAt() { return occurredAt; }
    public void setOccurredAt(long occurredAt) { this.occurredAt = occurredAt; }
}
