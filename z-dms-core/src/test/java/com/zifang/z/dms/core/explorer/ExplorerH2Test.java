package com.zifang.z.dms.core.explorer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 用 H2 内存库端到端验证跨库浏览 / 行编辑 / 导出（不依赖外部数据库）。 */
class ExplorerH2Test {

    private String url;
    private DmsConnectionProvider provider;
    private SchemaExplorer explorer;
    private TableDataReader reader;
    private TableDataEditor editor;
    private TableDataExporter exporter;

    @BeforeEach
    void setUp() throws Exception {
        url = "jdbc:h2:mem:zdb_" + UUID.randomUUID().toString().replace("-", "")
                + ";DB_CLOSE_DELAY=-1";
        try (Connection conn = DriverManager.getConnection(url, "sa", "");
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE users (id BIGINT PRIMARY KEY, name VARCHAR(64) NOT NULL, age INT, note VARCHAR(200))");
            st.execute("CREATE TABLE logs (msg VARCHAR(100))");
            st.execute("INSERT INTO users (id, name, age, note) VALUES (1, 'alice', 30, NULL)");
            st.execute("INSERT INTO users (id, name, age, note) VALUES (2, 'bob, jr', 25, 'line1\nline2')");
        }
        provider = sourceId -> DriverManager.getConnection(url, "sa", "");
        explorer = new SchemaExplorer(provider);
        reader = new TableDataReader(provider, explorer);
        editor = new TableDataEditor(provider, explorer);
        exporter = new TableDataExporter(provider, explorer);
    }

    @Test
    void 浏览表清单字段与跨库DDL() {
        List<SchemaObject> tables = explorer.listTables("s", "PUBLIC", "TABLE");
        assertTrue(tables.stream().anyMatch(t -> "USERS".equalsIgnoreCase(t.getName())));
        TableDetail detail = explorer.describeTable("s", "PUBLIC", "USERS");
        assertEquals(4, detail.getColumns().size());
        assertTrue(detail.getColumns().stream().anyMatch(c -> c.getName().equalsIgnoreCase("id") && c.isPrimaryKey()));
        assertNotNull(detail.getDdl());
        assertTrue(detail.getDdl().startsWith("CREATE TABLE"), detail.getDdl());
        assertTrue(detail.getDdl().contains("PRIMARY KEY"), detail.getDdl());
    }

    @Test
    void 分页过滤按类型绑定() {
        TableQuery q = new TableQuery();
        q.setSchema("PUBLIC");
        q.setTable("users");
        q.setSortColumn("id");
        q.setSortOrder("DESC");
        TableFilter f = new TableFilter();
        f.setColumn("age");
        f.setOp(TableFilter.OP_GT);
        f.setValue("20");
        q.getFilters().add(f);
        TablePage page = reader.read("s", q);
        assertEquals(2L, page.getTotal());
        assertEquals(2, page.getRows().size());
        assertEquals("2", page.getRows().get(0).get(0));
        assertEquals("1", page.getRows().get(1).get(0));
    }

    @Test
    void 行新增修改删除全链路() {
        RowMutation insert = new RowMutation();
        insert.setSchema("PUBLIC");
        insert.setTable("users");
        insert.setValues(map("id", "3", "name", "carol", "age", "41", "note", null));
        assertEquals(1, editor.insert("s", insert).getAffected());

        RowMutation update = new RowMutation();
        update.setSchema("PUBLIC");
        update.setTable("users");
        update.setKey(map("id", "3"));
        update.setValues(map("name", "carol2", "note", null));
        assertEquals(1, editor.update("s", update).getAffected());

        TableQuery q = new TableQuery();
        q.setSchema("PUBLIC");
        q.setTable("users");
        TableFilter f = new TableFilter();
        f.setColumn("id");
        f.setOp(TableFilter.OP_EQ);
        f.setValue("3");
        q.getFilters().add(f);
        TablePage page = reader.read("s", q);
        assertEquals(1, page.getRows().size());
        assertEquals("carol2", page.getRows().get(0).get(1));
        assertEquals(null, page.getRows().get(0).get(3));

        RowMutation delete = new RowMutation();
        delete.setSchema("PUBLIC");
        delete.setTable("users");
        delete.setKey(map("id", "3"));
        assertEquals(1, editor.delete("s", delete).getAffected());
    }

    @Test
    void 行写守卫_非法字段无主键缺主键() {
        RowMutation badColumn = new RowMutation();
        badColumn.setSchema("PUBLIC");
        badColumn.setTable("users");
        badColumn.setValues(map("nope", "x"));
        assertThrows(IllegalArgumentException.class, () -> editor.insert("s", badColumn));

        RowMutation noPk = new RowMutation();
        noPk.setSchema("PUBLIC");
        noPk.setTable("logs");
        noPk.setKey(map("msg", "a"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> editor.delete("s", noPk));
        assertTrue(e.getMessage().contains("没有主键"), e.getMessage());

        RowMutation missingPk = new RowMutation();
        missingPk.setSchema("PUBLIC");
        missingPk.setTable("users");
        missingPk.setKey(new LinkedHashMap<>());
        missingPk.setValues(map("name", "x"));
        assertThrows(IllegalArgumentException.class, () -> editor.update("s", missingPk));
    }

    @Test
    void 导出CSV_JSON_SQL() {
        TableQuery q = new TableQuery();
        q.setSchema("PUBLIC");
        q.setTable("users");
        q.setSortColumn("id");
        q.setSortOrder("ASC");

        String csv = exporter.export("s", q, "csv", 100);
        assertTrue(csv.startsWith("ID,NAME,AGE,NOTE"), csv);
        assertTrue(csv.contains("\"bob, jr\""), csv);
        assertTrue(csv.contains("\"line1\nline2\""), csv);

        String json = exporter.export("s", q, "json", 100);
        assertTrue(json.startsWith("["), json);
        assertTrue(json.contains("\"NAME\":\"alice\""), json);
        assertTrue(json.contains("\"NOTE\":null"), json);

        String sql = exporter.export("s", q, "sql", 100);
        assertTrue(sql.contains("INSERT INTO"), sql);
        assertTrue(sql.contains("'bob, jr'"), sql);
        assertTrue(sql.contains("NULL"), sql);
    }

    private static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }
}
