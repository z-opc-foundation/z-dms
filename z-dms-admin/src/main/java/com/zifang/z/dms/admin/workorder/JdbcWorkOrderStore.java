package com.zifang.z.dms.admin.workorder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * SQL 审批工单持久化（表 {@code z_dms_workorder}，V6 DDL）。
 */
public class JdbcWorkOrderStore {

    public static final String TABLE = "z_dms_workorder";

    private final DataSource dataSource;

    public JdbcWorkOrderStore(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** 插入并回填自增 id。 */
    public long insert(WorkOrderRecord r) {
        String sql = "INSERT INTO " + TABLE
                + " (title, datasource_id, sql_text, sql_digest, statement_kind, status, applicant,"
                + " process_instance_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, r.getTitle());
            ps.setString(2, r.getDatasourceId());
            ps.setString(3, r.getSqlText());
            ps.setString(4, r.getSqlDigest());
            ps.setString(5, r.getStatementKind());
            ps.setString(6, r.getStatus());
            ps.setString(7, r.getApplicant());
            ps.setString(8, r.getProcessInstanceId());
            ps.setTimestamp(9, new Timestamp(r.getCreatedAt() > 0 ? r.getCreatedAt() : System.currentTimeMillis()));
            ps.setTimestamp(10, new Timestamp(r.getUpdatedAt() > 0 ? r.getUpdatedAt() : System.currentTimeMillis()));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    long id = keys.getLong(1);
                    r.setId(id);
                    return id;
                }
            }
            throw new IllegalStateException("写入 " + TABLE + " 未返回自增主键");
        } catch (SQLException e) {
            throw new IllegalStateException("写入 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    /** 把流程实例 id 回填到工单。 */
    public void updateProcessInstanceId(long id, String processInstanceId) {
        String sql = "UPDATE " + TABLE + " SET process_instance_id = ?, updated_at = ? WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, processInstanceId);
            ps.setTimestamp(2, new Timestamp(System.currentTimeMillis()));
            ps.setLong(3, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("更新 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    /** 审批结论落库。 */
    public void updateApproval(long id, String status, String approver, String comment) {
        String sql = "UPDATE " + TABLE
                + " SET status = ?, approver = ?, approve_comment = ?, updated_at = ? WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, approver);
            ps.setString(3, comment);
            ps.setTimestamp(4, new Timestamp(System.currentTimeMillis()));
            ps.setLong(5, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("更新 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    /** 执行结果落库。 */
    public void updateExecution(long id, String status, String resultMessage,
                                Long updateCount, Long rowCount, Long executedAt) {
        String sql = "UPDATE " + TABLE
                + " SET status = ?, result_message = ?, update_count = ?, row_count = ?,"
                + " executed_at = ?, updated_at = ? WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, resultMessage);
            if (updateCount == null) {
                ps.setNull(3, Types.BIGINT);
            } else {
                ps.setLong(3, updateCount);
            }
            if (rowCount == null) {
                ps.setNull(4, Types.BIGINT);
            } else {
                ps.setLong(4, rowCount);
            }
            if (executedAt == null) {
                ps.setNull(5, Types.TIMESTAMP);
            } else {
                ps.setTimestamp(5, new Timestamp(executedAt));
            }
            ps.setTimestamp(6, new Timestamp(System.currentTimeMillis()));
            ps.setLong(7, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("更新 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    /** 状态流转（取消）。 */
    public void updateStatus(long id, String status, String resultMessage) {
        String sql = "UPDATE " + TABLE
                + " SET status = ?, result_message = ?, updated_at = ? WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, resultMessage);
            ps.setTimestamp(3, new Timestamp(System.currentTimeMillis()));
            ps.setLong(4, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("更新 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    public WorkOrderRecord find(long id) {
        String sql = "SELECT " + COLUMNS + " FROM " + TABLE + " WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    /** 工单列表（按创建时间倒序；status / datasourceId 为 null 时不过滤）。 */
    public List<WorkOrderRecord> list(String status, String datasourceId, int limit) {
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM " + TABLE + " WHERE 1=1");
        if (status != null && !status.trim().isEmpty()) {
            sql.append(" AND status = ?");
        }
        if (datasourceId != null && !datasourceId.trim().isEmpty()) {
            sql.append(" AND datasource_id = ?");
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
        List<WorkOrderRecord> out = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            if (status != null && !status.trim().isEmpty()) {
                ps.setString(idx++, status.trim());
            }
            if (datasourceId != null && !datasourceId.trim().isEmpty()) {
                ps.setString(idx++, datasourceId.trim());
            }
            ps.setInt(idx, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(map(rs));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new IllegalStateException("读取 " + TABLE + " 失败: " + e.getMessage(), e);
        }
    }

    private static final String COLUMNS = "id, title, datasource_id, sql_text, sql_digest, statement_kind,"
            + " status, applicant, approver, approve_comment, process_instance_id, result_message,"
            + " update_count, row_count, created_at, updated_at, executed_at";

    private static WorkOrderRecord map(ResultSet rs) throws SQLException {
        WorkOrderRecord r = new WorkOrderRecord();
        r.setId(rs.getLong("id"));
        r.setTitle(rs.getString("title"));
        r.setDatasourceId(rs.getString("datasource_id"));
        r.setSqlText(rs.getString("sql_text"));
        r.setSqlDigest(rs.getString("sql_digest"));
        r.setStatementKind(rs.getString("statement_kind"));
        r.setStatus(rs.getString("status"));
        r.setApplicant(rs.getString("applicant"));
        r.setApprover(rs.getString("approver"));
        r.setApproveComment(rs.getString("approve_comment"));
        r.setProcessInstanceId(rs.getString("process_instance_id"));
        r.setResultMessage(rs.getString("result_message"));
        long uc = rs.getLong("update_count");
        r.setUpdateCount(rs.wasNull() ? null : uc);
        long rc = rs.getLong("row_count");
        r.setRowCount(rs.wasNull() ? null : rc);
        Timestamp ct = rs.getTimestamp("created_at");
        r.setCreatedAt(ct == null ? 0L : ct.getTime());
        Timestamp ut = rs.getTimestamp("updated_at");
        r.setUpdatedAt(ut == null ? 0L : ut.getTime());
        Timestamp et = rs.getTimestamp("executed_at");
        r.setExecutedAt(et == null ? null : et.getTime());
        return r;
    }
}
