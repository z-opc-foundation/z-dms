package com.zifang.z.dms.admin.slowsql;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * 慢 SQL 审计记录持久化（表 {@code z_dms_slow_sql}，V6 DDL）。
 */
public class JdbcSlowSqlStore {

    public static final String TABLE = "z_dms_slow_sql";

    private final DataSource dataSource;
    private final int retention;

    public JdbcSlowSqlStore(DataSource dataSource, int retention) {
        this.dataSource = dataSource;
        this.retention = retention;
    }

    public void save(SlowSqlRecord r) {
        String sql = "INSERT INTO " + TABLE
                + " (datasource_id, operator, source, sql_digest, sql_text, latency_ms, row_count,"
                + " threshold_ms, success, occurred_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, r.getDatasourceId());
            ps.setString(2, r.getOperator());
            ps.setString(3, r.getSource());
            ps.setString(4, r.getSqlDigest());
            ps.setString(5, r.getSqlText());
            ps.setLong(6, r.getLatencyMs());
            ps.setLong(7, r.getRowCount());
            ps.setLong(8, r.getThresholdMs());
            ps.setInt(9, r.isSuccess() ? 1 : 0);
            ps.setTimestamp(10, new Timestamp(r.getOccurredAt() > 0
                    ? r.getOccurredAt() : System.currentTimeMillis()));
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("写入 " + TABLE + " 失败: " + e.getMessage(), e);
        }
        trim();
    }

    /** 慢 SQL 记录（按时间倒序；datasourceId 为 null 时给全量）。 */
    public List<SlowSqlRecord> list(String datasourceId, int limit) {
        StringBuilder sql = new StringBuilder("SELECT id, datasource_id, operator, source, sql_digest,"
                + " sql_text, latency_ms, row_count, threshold_ms, success, occurred_at FROM " + TABLE);
        if (datasourceId != null && !datasourceId.trim().isEmpty()) {
            sql.append(" WHERE datasource_id = ?");
        }
        sql.append(" ORDER BY occurred_at DESC, id DESC LIMIT ?");
        List<SlowSqlRecord> out = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            if (datasourceId != null && !datasourceId.trim().isEmpty()) {
                ps.setString(idx++, datasourceId.trim());
            }
            ps.setInt(idx, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SlowSqlRecord r = new SlowSqlRecord();
                    r.setId(rs.getLong("id"));
                    r.setDatasourceId(rs.getString("datasource_id"));
                    r.setOperator(rs.getString("operator"));
                    r.setSource(rs.getString("source"));
                    r.setSqlDigest(rs.getString("sql_digest"));
                    r.setSqlText(rs.getString("sql_text"));
                    r.setLatencyMs(rs.getLong("latency_ms"));
                    r.setRowCount(rs.getLong("row_count"));
                    r.setThresholdMs(rs.getLong("threshold_ms"));
                    r.setSuccess(rs.getInt("success") == 1);
                    Timestamp ts = rs.getTimestamp("occurred_at");
                    r.setOccurredAt(ts == null ? 0L : ts.getTime());
                    out.add(r);
                }
            }
            return out;
        } catch (SQLException e) {
            throw new IllegalStateException("读取 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    /** 滚动统计数据（全量聚合，供统计卡与按数据源 Top 用）。 */
    public List<SlowSqlStat> statsByDatasource() {
        String sql = "SELECT datasource_id, COUNT(*) AS cnt, AVG(latency_ms) AS avg_ms,"
                + " MAX(latency_ms) AS max_ms FROM " + TABLE + " GROUP BY datasource_id";
        List<SlowSqlStat> out = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                SlowSqlStat s = new SlowSqlStat();
                s.setDatasourceId(rs.getString("datasource_id"));
                s.setCount(rs.getLong("cnt"));
                s.setAvgLatencyMs(Math.round(rs.getDouble("avg_ms")));
                s.setMaxLatencyMs(rs.getLong("max_ms"));
                out.add(s);
            }
            return out;
        } catch (SQLException e) {
            throw new IllegalStateException("统计 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    private void trim() {
        String sql = "DELETE FROM " + TABLE + " WHERE id NOT IN ("
                + "SELECT id FROM (SELECT id FROM " + TABLE
                + " ORDER BY occurred_at DESC, id DESC LIMIT ?) AS keep)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, retention);
            ps.executeUpdate();
        } catch (SQLException ignored) {
            // 裁剪失败不影响主流程
        }
    }

    /** 按数据源聚合的慢 SQL 统计行。 */
    public static class SlowSqlStat {
        private String datasourceId;
        private long count;
        private long avgLatencyMs;
        private long maxLatencyMs;

        public String getDatasourceId() { return datasourceId; }
        public void setDatasourceId(String datasourceId) { this.datasourceId = datasourceId; }
        public long getCount() { return count; }
        public void setCount(long count) { this.count = count; }
        public long getAvgLatencyMs() { return avgLatencyMs; }
        public void setAvgLatencyMs(long avgLatencyMs) { this.avgLatencyMs = avgLatencyMs; }
        public long getMaxLatencyMs() { return maxLatencyMs; }
        public void setMaxLatencyMs(long maxLatencyMs) { this.maxLatencyMs = maxLatencyMs; }
    }
}
