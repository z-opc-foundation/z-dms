package com.zifang.z.dms.admin.workorder;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** SQL 审批工单配置面（前缀 {@code z.dms.workorder}）。 */
@ConfigurationProperties(prefix = "z.dms.workorder")
public class DmsWorkorderProperties {

    /** 是否启用 SQL 审批工单。 */
    private boolean enabled = true;

    /** z-wf 审批流程定义 key（启动时自动幂等部署）。 */
    private String processKey = "dmsSqlApproval";

    /** 批准后是否自动执行 SQL。 */
    private boolean executeOnApprove = true;

    /** 工单执行 SQL 时允许写语句（批准即授权；关掉后只允许执行只读语句）。 */
    private boolean allowWriteExecution = true;

    /** 列表单次最大条数。 */
    private int maxListLimit = 200;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getProcessKey() { return processKey; }
    public void setProcessKey(String processKey) { this.processKey = processKey; }
    public boolean isExecuteOnApprove() { return executeOnApprove; }
    public void setExecuteOnApprove(boolean executeOnApprove) { this.executeOnApprove = executeOnApprove; }
    public boolean isAllowWriteExecution() { return allowWriteExecution; }
    public void setAllowWriteExecution(boolean allowWriteExecution) { this.allowWriteExecution = allowWriteExecution; }
    public int getMaxListLimit() { return maxListLimit; }
    public void setMaxListLimit(int maxListLimit) { this.maxListLimit = maxListLimit; }
}
