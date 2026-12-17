package com.zifang.z.dms.core.explorer;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 行级写请求：新增 / 修改 / 删除共用。
 *
 * <p>{@code values} 是 INSERT 或 UPDATE 的字段值（键为字段名，null 明确表示 SQL NULL）；
 * {@code key} 是 UPDATE / DELETE 的定位主键（必须覆盖表的主键列，缺一不可）。
 */
public class RowMutation {

    private String schema;
    private String table;
    private Map<String, String> values = new LinkedHashMap<>();
    private Map<String, String> key = new LinkedHashMap<>();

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

    public Map<String, String> getValues() {
        return values;
    }

    public void setValues(Map<String, String> values) {
        this.values = values == null ? new LinkedHashMap<String, String>() : values;
    }

    public Map<String, String> getKey() {
        return key;
    }

    public void setKey(Map<String, String> key) {
        this.key = key == null ? new LinkedHashMap<String, String>() : key;
    }
}
