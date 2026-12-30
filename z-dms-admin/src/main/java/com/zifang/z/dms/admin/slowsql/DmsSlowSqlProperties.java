package com.zifang.z.dms.admin.slowsql;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 慢 SQL 审计配置面（前缀 {@code z.dms.slow-sql}）。
 */
@ConfigurationProperties(prefix = "z.dms.slow-sql")
public class DmsSlowSqlProperties {

    /** 是否记录慢 SQL（关掉后只统计阈值配置仍可读，不落新记录）。 */
    private boolean enabled = true;

    /** 默认慢查询判定阈值（毫秒）；运行期可通过阈值配置接口调整。 */
    private long thresholdMs = 1000;

    /** 慢 SQL 记录在元数据库里保留的最大条数（滚动淘汰最旧）。 */
    private int retention = 500;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getThresholdMs() {
        return thresholdMs;
    }

    public void setThresholdMs(long thresholdMs) {
        this.thresholdMs = thresholdMs;
    }

    public int getRetention() {
        return retention;
    }

    public void setRetention(int retention) {
        this.retention = retention;
    }
}
