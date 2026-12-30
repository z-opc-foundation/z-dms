package com.zifang.z.dms.admin.masked;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 脱敏查询台配置面（前缀 {@code z.dms.masked}）。 */
@ConfigurationProperties(prefix = "z.dms.masked")
public class DmsMaskedQueryProperties {

    /** 单次脱敏查询最多返回行数（服务端上限）。 */
    private int maxRows = 200;

    /** 单条 SQL 最大长度（字符）。 */
    private int maxSqlLength = 10000;

    /** 查询超时（秒）。 */
    private int timeoutSeconds = 30;

    public int getMaxRows() { return maxRows; }
    public void setMaxRows(int maxRows) { this.maxRows = maxRows; }
    public int getMaxSqlLength() { return maxSqlLength; }
    public void setMaxSqlLength(int maxSqlLength) { this.maxSqlLength = maxSqlLength; }
    public int getTimeoutSeconds() { return timeoutSeconds; }
    public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
}
