package com.zifang.z.dms.core.explorer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.zifang.util.core.lang.ExceptionUtil;

/**
 * 表数据行编辑（Adminer / pgAdmin 的「编辑行」）：新增、按主键修改、按主键删除。
 *
 * <p>注入防线与 {@link TableDataReader} 同源：表名经元数据解析成真实拼写，字段名只认该表
 * 真实字段（大小写不敏感映射），值全部走占位符。UPDATE / DELETE 必须命中完整主键，
 * 无主键表直接拒绝，避免误改多行。
 */
public class TableDataEditor {

    private static final Logger log = LoggerFactory.getLogger(TableDataEditor.class);

    private final DmsConnectionProvider connectionProvider;
    private final SchemaExplorer schemaExplorer;
    private final TableDataReader reader;
    private int queryTimeoutSeconds = 30;

    public TableDataEditor(DmsConnectionProvider connectionProvider, SchemaExplorer schemaExplorer) {
        this.connectionProvider = connectionProvider;
        this.schemaExplorer = schemaExplorer;
        this.reader = new TableDataReader(connectionProvider, schemaExplorer);
    }

    public void setQueryTimeoutSeconds(int queryTimeoutSeconds) {
        this.queryTimeoutSeconds = queryTimeoutSeconds;
    }

    public RowMutationResult insert(String sourceId, RowMutation m) {
        if (m == null) {
            throw new IllegalArgumentException("写请求不能为空");
        }
        try (Connection conn = connectionProvider.acquire(sourceId)) {
            SchemaExplorer.ResolvedTable rt =
                    schemaExplorer.requireTable(conn, m.getSchema(), m.getTable());
            requireWritableTable(rt);
            List<ColumnMeta> columns = schemaExplorer.readColumns(conn.getMetaData(), rt);
            Map<String, ColumnMeta> byName = indexByName(columns);
            Map<ColumnMeta, String> assigned = resolveValues(m.getValues(), byName);

            StringBuilder sql = new StringBuilder("INSERT INTO ").append(reader.qualify(conn, rt));
            List<ColumnMeta> ordered = new ArrayList<>();
            List<String> values = new ArrayList<>();
            for (ColumnMeta c : columns) {
                if (assigned.containsKey(c)) {
                    ordered.add(c);
                    values.add(assigned.get(c));
                }
            }
            if (ordered.isEmpty()) {
                sql.append(defaultValuesClause(conn));
            } else {
                sql.append(" (");
                for (int i = 0; i < ordered.size(); i++) {
                    if (i > 0) {
                        sql.append(", ");
                    }
                    sql.append(reader.quoteIdentifier(conn, ordered.get(i).getName()));
                }
                sql.append(") VALUES (");
                for (int i = 0; i < ordered.size(); i++) {
                    sql.append(i > 0 ? ", ?" : "?");
                }
                sql.append(')');
            }
            try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                ps.setQueryTimeout(queryTimeoutSeconds);
                for (int i = 0; i < ordered.size(); i++) {
                    bindValue(ps, i + 1, values.get(i), ordered.get(i));
                }
                int affected = ps.executeUpdate();
                return new RowMutationResult("INSERT", rt.schema, rt.table, affected);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("新增行失败: " + ExceptionUtil.rootMessage(e), e);
        }
    }

    public RowMutationResult update(String sourceId, RowMutation m) {
        if (m == null) {
            throw new IllegalArgumentException("写请求不能为空");
        }
        try (Connection conn = connectionProvider.acquire(sourceId)) {
            SchemaExplorer.ResolvedTable rt =
                    schemaExplorer.requireTable(conn, m.getSchema(), m.getTable());
            requireWritableTable(rt);
            List<ColumnMeta> columns = schemaExplorer.readColumns(conn.getMetaData(), rt);
            Map<String, ColumnMeta> byName = indexByName(columns);
            Map<ColumnMeta, String> assigned = resolveValues(m.getValues(), byName);
            if (assigned.isEmpty()) {
                throw new IllegalArgumentException("没有要修改的字段");
            }
            List<ColumnMeta> pk = primaryKeys(columns);

            StringBuilder sql = new StringBuilder("UPDATE ").append(reader.qualify(conn, rt))
                    .append(" SET ");
            List<ColumnMeta> setColumns = new ArrayList<>(assigned.keySet());
            List<String> setValues = new ArrayList<>();
            for (int i = 0; i < setColumns.size(); i++) {
                ColumnMeta c = setColumns.get(i);
                if (i > 0) {
                    sql.append(", ");
                }
                sql.append(reader.quoteIdentifier(conn, c.getName())).append(" = ?");
                setValues.add(assigned.get(c));
            }
            Map<ColumnMeta, String> keyValues = resolveKey(m.getKey(), byName, pk);
            appendKeyWhere(conn, sql, reader, pk);
            try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                ps.setQueryTimeout(queryTimeoutSeconds);
                int idx = 1;
                for (int i = 0; i < setColumns.size(); i++) {
                    bindValue(ps, idx++, setValues.get(i), setColumns.get(i));
                }
                for (ColumnMeta c : pk) {
                    bindValue(ps, idx++, keyValues.get(c), c);
                }
                int affected = ps.executeUpdate();
                return new RowMutationResult("UPDATE", rt.schema, rt.table, affected);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("修改行失败: " + ExceptionUtil.rootMessage(e), e);
        }
    }

    public RowMutationResult delete(String sourceId, RowMutation m) {
        if (m == null) {
            throw new IllegalArgumentException("写请求不能为空");
        }
        try (Connection conn = connectionProvider.acquire(sourceId)) {
            SchemaExplorer.ResolvedTable rt =
                    schemaExplorer.requireTable(conn, m.getSchema(), m.getTable());
            requireWritableTable(rt);
            List<ColumnMeta> columns = schemaExplorer.readColumns(conn.getMetaData(), rt);
            Map<String, ColumnMeta> byName = indexByName(columns);
            List<ColumnMeta> pk = primaryKeys(columns);
            Map<ColumnMeta, String> keyValues = resolveKey(m.getKey(), byName, pk);
            StringBuilder sql = new StringBuilder("DELETE FROM ").append(reader.qualify(conn, rt));
            appendKeyWhere(conn, sql, reader, pk);
            try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                ps.setQueryTimeout(queryTimeoutSeconds);
                int idx = 1;
                for (ColumnMeta c : pk) {
                    bindValue(ps, idx++, keyValues.get(c), c);
                }
                int affected = ps.executeUpdate();
                return new RowMutationResult("DELETE", rt.schema, rt.table, affected);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("删除行失败: " + ExceptionUtil.rootMessage(e), e);
        }
    }

    // ------------------------------------------------------------ 内部工具

    private void requireWritableTable(SchemaExplorer.ResolvedTable rt) {
        if (!SchemaObject.KIND_TABLE.equals(rt.kind)) {
            throw new IllegalArgumentException("视图不支持行编辑: " + rt.schema + "." + rt.table);
        }
    }

    private static Map<String, ColumnMeta> indexByName(List<ColumnMeta> columns) {
        Map<String, ColumnMeta> map = new LinkedHashMap<>();
        for (ColumnMeta c : columns) {
            if (c.getName() != null) {
                map.put(c.getName().toLowerCase(Locale.ROOT), c);
            }
        }
        return map;
    }

    private static Map<ColumnMeta, String> resolveValues(Map<String, String> input,
                                                         Map<String, ColumnMeta> byName) {
        Map<ColumnMeta, String> out = new LinkedHashMap<>();
        if (input == null) {
            return out;
        }
        for (Map.Entry<String, String> e : input.entrySet()) {
            if (e.getKey() == null || e.getKey().trim().isEmpty()) {
                continue;
            }
            ColumnMeta c = byName.get(e.getKey().trim().toLowerCase(Locale.ROOT));
            if (c == null) {
                throw new IllegalArgumentException("字段不是该表的字段: " + e.getKey());
            }
            out.put(c, e.getValue());
        }
        return out;
    }

    private static List<ColumnMeta> primaryKeys(List<ColumnMeta> columns) {
        List<ColumnMeta> pk = new ArrayList<>();
        for (ColumnMeta c : columns) {
            if (c.isPrimaryKey()) {
                pk.add(c);
            }
        }
        if (pk.isEmpty()) {
            throw new IllegalArgumentException("该表没有主键，不支持按行修改 / 删除（可在 SQL 控制台显式写 WHERE）");
        }
        return pk;
    }

    private static Map<ColumnMeta, String> resolveKey(Map<String, String> input,
                                                      Map<String, ColumnMeta> byName,
                                                      List<ColumnMeta> pk) {
        Map<ColumnMeta, String> out = new LinkedHashMap<>();
        if (input != null) {
            java.util.Set<ColumnMeta> pkSet = new java.util.HashSet<>(pk);
            for (Map.Entry<String, String> e : input.entrySet()) {
                if (e.getKey() == null || e.getKey().trim().isEmpty()) {
                    continue;
                }
                ColumnMeta c = byName.get(e.getKey().trim().toLowerCase(Locale.ROOT));
                if (c == null) {
                    throw new IllegalArgumentException("主键字段不是该表的字段: " + e.getKey());
                }
                if (!pkSet.contains(c)) {
                    throw new IllegalArgumentException("定位字段不是主键列: " + e.getKey());
                }
                out.put(c, e.getValue());
            }
        }
        for (ColumnMeta c : pk) {
            if (!out.containsKey(c)) {
                throw new IllegalArgumentException("缺少主键字段: " + c.getName());
            }
            if (out.get(c) == null) {
                throw new IllegalArgumentException("主键字段不能为 NULL: " + c.getName());
            }
        }
        return out;
    }

    private static void appendKeyWhere(Connection conn, StringBuilder sql, TableDataReader reader,
                                       List<ColumnMeta> pk) throws SQLException {
        sql.append(" WHERE ");
        for (int i = 0; i < pk.size(); i++) {
            if (i > 0) {
                sql.append(" AND ");
            }
            sql.append(reader.quoteIdentifier(conn, pk.get(i).getName())).append(" = ?");
        }
    }

    private static String defaultValuesClause(Connection conn) throws SQLException {
        String product = conn.getMetaData().getDatabaseProductName();
        String p = product == null ? "" : product.toLowerCase(Locale.ROOT);
        if (p.contains("mysql") || p.contains("mariadb")) {
            return " () VALUES ()";
        }
        return " DEFAULT VALUES";
    }

    /** 按字段类型绑定参数：数字 / 布尔转成原生类型，其余按字符串；column 为空按字符串。 */
    static void bindValue(PreparedStatement ps, int index, String value, ColumnMeta column)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.NULL);
            return;
        }
        if (column == null) {
            ps.setString(index, value);
            return;
        }
        String type = column.getTypeName() == null ? "" : column.getTypeName().toLowerCase(Locale.ROOT);
        try {
            if (type.contains("bool") || type.equals("bit")) {
                String v = value.trim().toLowerCase(Locale.ROOT);
                ps.setBoolean(index, "true".equals(v) || "1".equals(v) || "yes".equals(v));
                return;
            }
            if (type.contains("int") || type.contains("serial") || type.contains("decimal")
                    || type.contains("numeric") || type.contains("number")) {
                ps.setBigDecimal(index, new BigDecimal(value.trim()));
                return;
            }
            if (type.contains("double") || type.contains("float") || type.contains("real")) {
                ps.setDouble(index, Double.parseDouble(value.trim()));
                return;
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("字段 " + column.getName() + " 的值不是合法数字: " + value);
        }
        ps.setString(index, value);
    }
}
