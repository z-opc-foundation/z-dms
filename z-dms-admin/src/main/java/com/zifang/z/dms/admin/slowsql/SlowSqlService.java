package com.zifang.z.dms.admin.slowsql;

import com.zifang.z.dms.admin.slowsql.JdbcSlowSqlStore.SlowSqlStat;
import com.zifang.z.dms.core.explorer.SqlStatementGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 慢 SQL 审计服务：阈值判定、记录与统计。
 *
 * <p>阈值运行期可调（内存值，重启回到 {@code z.dms.slow-sql.threshold-ms}）。
 * 记录失败只打 ERROR 日志，不阻断 SQL 执行主流程。
 */
public class SlowSqlService {

    private static final Logger log = LoggerFactory.getLogger(SlowSqlService.class);

    private final DmsSlowSqlProperties props;
    private final JdbcSlowSqlStore store;
    private volatile long thresholdMs;

    public SlowSqlService(DmsSlowSqlProperties props, JdbcSlowSqlStore store) {
        this.props = props;
        this.store = store;
        this.thresholdMs = Math.max(1L, props.getThresholdMs());
    }

    public boolean isEnabled() {
        return props.isEnabled();
    }

    public long getThresholdMs() {
        return thresholdMs;
    }

    public long setThresholdMs(long value) {
        if (value < 1 || value > 3600_000L) {
            throw new IllegalArgumentException("慢 SQL 阈值必须在 1 ~ 3600000 毫秒之间");
        }
        long old = this.thresholdMs;
        this.thresholdMs = value;
        log.info("慢 SQL 阈值调整: {}ms -> {}ms", old, value);
        return value;
    }

    public boolean isSlow(long latencyMs) {
        return latencyMs >= thresholdMs;
    }

    /**
     * 若执行耗时达到阈值则落一条慢 SQL 记录（异常吞掉只记日志，不阻断主流程）。
     *
     * @param source 入口标识：CONSOLE / WORKORDER / MASKED
     */
    public void recordIfSlow(String datasourceId, String operator, String source, String sql,
                             String digest, long latencyMs, long rowCount, boolean success) {
        if (!props.isEnabled() || !isSlow(latencyMs)) {
            return;
        }
        try {
            SlowSqlRecord r = new SlowSqlRecord();
            r.setDatasourceId(datasourceId);
            r.setOperator(operator);
            r.setSource(source);
            r.setSqlDigest(digest != null ? digest : SqlStatementGuard.digest(sql, 300));
            r.setSqlText(sql);
            r.setLatencyMs(latencyMs);
            r.setRowCount(rowCount);
            r.setThresholdMs(thresholdMs);
            r.setSuccess(success);
            r.setOccurredAt(System.currentTimeMillis());
            store.save(r);
        } catch (RuntimeException e) {
            log.error("z-dms 写慢 SQL 记录失败（source={}, ds={}）: {}", source, datasourceId, e.getMessage());
        }
    }

    public List<SlowSqlRecord> list(String datasourceId, int limit) {
        return store.list(datasourceId, Math.min(Math.max(limit, 1), 200));
    }

    /** 统计：总条数 + 按数据源聚合 + 全局均值/峰值。 */
    public Map<String, Object> stats() {
        List<SlowSqlStat> byDs = store.statsByDatasource();
        long total = 0;
        long max = 0;
        double weightedSum = 0;
        for (SlowSqlStat s : byDs) {
            total += s.getCount();
            max = Math.max(max, s.getMaxLatencyMs());
            weightedSum += (double) s.getAvgLatencyMs() * s.getCount();
        }
        Map<String, Object> out = new HashMap<>();
        out.put("total", total);
        out.put("avgLatencyMs", total == 0 ? 0 : Math.round(weightedSum / total));
        out.put("maxLatencyMs", max);
        out.put("thresholdMs", thresholdMs);
        byDs.sort((a, b) -> Long.compare(b.getCount(), a.getCount()));
        out.put("byDatasource", byDs);
        return out;
    }
}
