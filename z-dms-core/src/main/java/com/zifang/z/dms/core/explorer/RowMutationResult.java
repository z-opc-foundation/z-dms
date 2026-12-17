package com.zifang.z.dms.core.explorer;

/**
 * 行级写结果：受影响行数 + 落库的真实表名。
 */
public class RowMutationResult {

    private String action;
    private String schema;
    private String table;
    private int affected;

    public RowMutationResult() {
    }

    public RowMutationResult(String action, String schema, String table, int affected) {
        this.action = action;
        this.schema = schema;
        this.table = table;
        this.affected = affected;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public String getSchema() {
        return schema;
    }

    public void setSchema(String schema) {
        this.schema = schema;
    }

    public String getTable() {
        return table;
    }

    public void setTable(String table) {
        this.table = table;
    }

    public int getAffected() {
        return affected;
    }

    public void setAffected(int affected) {
        this.affected = affected;
    }
}
