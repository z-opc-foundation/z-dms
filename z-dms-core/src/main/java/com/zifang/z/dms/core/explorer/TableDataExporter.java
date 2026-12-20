package com.zifang.z.dms.core.explorer;

import java.sql.Blob;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import com.zifang.util.core.lang.ExceptionUtil;

/**
 * 表数据导出：CSV / JSON / SQL INSERT 脚本。
 *
 * <p>过滤与排序复用 {@link TableDataReader} 的白名单逻辑（表名 / 字段名经元数据校验，
 * 值走占位符），导出结果有服务端行数上限，避免一把拖垮管理端。
 */
public class TableDataExporter {

    public static final String FORMAT_CSV = "csv";
    public static final String FORMAT_JSON = "json";
    public static final String FORMAT_SQL = "sql";

    private static final int DEFAULT_MAX_ROWS = 50_000;
    private static final int HARD_MAX_ROWS = 200_000;

    private final DmsConnectionProvider connectionProvider;
    private final SchemaExplorer schemaExplorer;
    private final TableDataReader reader;
    private int queryTimeoutSeconds = 60;

    public TableDataExporter(DmsConnectionProvider connectionProvider, SchemaExplorer schemaExplorer) {
        this.connectionProvider = connectionProvider;
        this.schemaExplorer = schemaExplorer;
        this.reader = new TableDataReader(connectionProvider, schemaExplorer);
    }

    public void setQueryTimeoutSeconds(int queryTimeoutSeconds) {
        this.queryTimeoutSeconds = queryTimeoutSeconds;
    }

    public String export(String sourceId, TableQuery query, String format, int maxRows) {
        if (query == null || query.getTable() == null || query.getTable().trim().isEmpty()) {
            throw new IllegalArgumentException("表名不能为空");
        }
        String fmt = format == null || format.trim().isEmpty()
                ? FORMAT_CSV : format.trim().toLowerCase(Locale.ROOT);
        if (!FORMAT_CSV.equals(fmt) && !FORMAT_JSON.equals(fmt) && !FORMAT_SQL.equals(fmt)) {
            throw new IllegalArgumentException("不支持的导出格式: " + format + "（支持 csv / json / sql）");
        }
        int limit = maxRows <= 0 ? DEFAULT_MAX_ROWS : Math.min(maxRows, HARD_MAX_ROWS);
        try (Connection conn = connectionProvider.acquire(sourceId)) {
            SchemaExplorer.ResolvedTable rt =
                    schemaExplorer.requireTable(conn, query.getSchema(), query.getTable());
            List<ColumnMeta> columns = schemaExplorer.readColumns(conn.getMetaData(), rt);
            Set<String> realColumns = new HashSet<>();
            for (ColumnMeta c : columns) {
                realColumns.add(c.getName().toLowerCase(Locale.ROOT));
            }
            TableDataReader.Where where = reader.buildWhere(conn, query, columns, realColumns);
            String orderBy = reader.buildOrderBy(conn, query, columns, realColumns);
            String base = "SELECT * FROM " + reader.qualify(conn, rt) + where.clause() + orderBy;
            String sql = TableDataReader.paginate(conn, base, orderBy.isEmpty(), limit, 0);

            List<String> colNames = new ArrayList<>();
            List<List<String>> stringRows = new ArrayList<>();
            List<List<Object>> rawRows = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setQueryTimeout(queryTimeoutSeconds);
                where.bind(ps, 1);
                try (ResultSet rs = ps.executeQuery()) {
                    ResultSetMetaData meta = rs.getMetaData();
                    int count = meta.getColumnCount();
                    for (int i = 1; i <= count; i++) {
                        colNames.add(meta.getColumnLabel(i));
                    }
                    while (rs.next()) {
                        if (FORMAT_SQL.equals(fmt)) {
                            List<Object> raw = new ArrayList<>(count);
                            for (int i = 1; i <= count; i++) {
                                raw.add(rs.getObject(i));
                            }
                            rawRows.add(raw);
                        } else {
                            List<String> row = new ArrayList<>(count);
                            for (int i = 1; i <= count; i++) {
                                row.add(exportValue(rs.getObject(i)));
                            }
                            stringRows.add(row);
                        }
                    }
                }
            }
            if (FORMAT_CSV.equals(fmt)) {
                return toCsv(colNames, stringRows);
            }
            if (FORMAT_JSON.equals(fmt)) {
                return toJson(colNames, stringRows);
            }
            return toSql(conn, rt, colNames, rawRows);
        } catch (SQLException e) {
            throw new IllegalStateException("导出表数据失败: " + ExceptionUtil.rootMessage(e), e);
        }
    }

    private static String exportValue(Object v) throws SQLException {
        if (v == null) {
            return null;
        }
        if (v instanceof byte[]) {
            return Base64.getEncoder().encodeToString((byte[]) v);
        }
        if (v instanceof Clob) {
            Clob clob = (Clob) v;
            long len = clob.length();
            return clob.getSubString(1, (int) Math.min(len, 1_000_000L));
        }
        if (v instanceof Blob) {
            return "<blob " + ((Blob) v).length() + "B>";
        }
        return String.valueOf(v);
    }

    private static String toCsv(List<String> cols, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cols.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(csvCell(cols.get(i)));
        }
        sb.append("\r\n");
        for (List<String> row : rows) {
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                String v = row.get(i);
                sb.append(v == null ? "" : csvCell(v));
            }
            sb.append("\r\n");
        }
        return sb.toString();
    }

    private static String csvCell(String v) {
        if (v == null) {
            return "";
        }
        boolean needQuote = v.indexOf(',') >= 0 || v.indexOf('"') >= 0
                || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0;
        if (!needQuote) {
            return v;
        }
        return '"' + v.replace("\"", "\"\"") + '"';
    }

    private static String toJson(List<String> cols, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder("[");
        for (int r = 0; r < rows.size(); r++) {
            if (r > 0) {
                sb.append(',');
            }
            sb.append('{');
            List<String> row = rows.get(r);
            for (int i = 0; i < cols.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(jsonString(cols.get(i))).append(':');
                String v = i < row.size() ? row.get(i) : null;
                sb.append(v == null ? "null" : jsonString(v));
            }
            sb.append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    private static String jsonString(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 2);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private String toSql(Connection conn, SchemaExplorer.ResolvedTable rt, List<String> cols,
                         List<List<Object>> rows) throws SQLException {
        StringBuilder sb = new StringBuilder();
        String target = reader.qualify(conn, rt) + " (";
        for (int i = 0; i < cols.size(); i++) {
            if (i > 0) {
                target += ", ";
            }
            target += reader.quoteIdentifier(conn, cols.get(i));
        }
        target += ") VALUES (";
        for (List<Object> row : rows) {
            sb.append("INSERT INTO ").append(target);
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(sqlLiteral(row.get(i)));
            }
            sb.append(");\n");
        }
        return sb.toString();
    }

    private static String sqlLiteral(Object v) throws SQLException {
        if (v == null) {
            return "NULL";
        }
        if (v instanceof Number || v instanceof Boolean) {
            return String.valueOf(v);
        }
        if (v instanceof byte[]) {
            return "'" + Base64.getEncoder().encodeToString((byte[]) v) + "'";
        }
        String s;
        if (v instanceof Clob) {
            Clob clob = (Clob) v;
            s = clob.getSubString(1, (int) Math.min(clob.length(), 1_000_000L));
        } else if (v instanceof Blob) {
            s = "<blob>";
        } else {
            s = String.valueOf(v);
        }
        return "'" + s.replace("'", "''") + "'";
    }
}
