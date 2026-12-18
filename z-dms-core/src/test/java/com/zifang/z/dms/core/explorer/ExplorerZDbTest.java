package com.zifang.z.dms.core.explorer;

import com.zifang.z.dms.core.cache.DataSourceDefinitionCache;
import com.zifang.z.dms.core.health.DataSourceHealthProber;
import com.zifang.z.dms.core.model.Credential;
import com.zifang.z.dms.core.model.DataSourceDef;
import com.zifang.z.dms.core.model.DataSourceType;
import com.zifang.z.dms.core.pool.DbDialect;
import com.zifang.z.dms.core.pool.DefaultDataSourcePoolFactory;
import com.zifang.z.dms.core.pool.DruidDataSourcePool;
import com.zifang.z.dms.core.registry.DataSourceRegistry;
import com.zifang.z.dms.core.service.DataSourceService;
import com.zifang.z.dms.core.service.RegistrationResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** z-dms 对 z-db 的全链路支持：方言 / 建池 / 探活 / 登记 / 结构 / 数据 / 导出 / SQL 控制台。 */
class ExplorerZDbTest {

    @TempDir
    Path dir;

    private String url;
    private DataSourceService service;
    private SchemaExplorer explorer;
    private TableDataReader reader;
    private TableDataEditor editor;
    private TableDataExporter exporter;

    @BeforeEach
    void setUp() throws Exception {
        url = "jdbc:zdb:file:" + dir;
        try (Connection conn = DriverManager.getConnection(url);
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE users (id BIGINT PRIMARY KEY, name VARCHAR(64) NOT NULL, age INT, note VARCHAR(200))");
            st.execute("CREATE INDEX idx_users_age ON users (age)");
            st.execute("CREATE TABLE logs (msg VARCHAR(100))");
            st.execute("INSERT INTO users (id, name, age, note) VALUES (1, 'alice', 30, NULL)");
            st.execute("INSERT INTO users (id, name, age, note) VALUES (2, 'bob, jr', 25, 'line1\nline2')");
        }
        Map<String, String> props = new LinkedHashMap<>();
        props.put("db-type", "zdb");
        props.put("database", dir.toString());
        props.put("initial-size", "1");
        DataSourceDef def = new DataSourceDef("zdb1", "zdb1", DataSourceType.JDBC, "zdb/creds", props);
        service = new DataSourceService(
                new DataSourceRegistry(),
                new DefaultDataSourcePoolFactory(ref -> Credential.of("", "")),
                new DataSourceHealthProber(3000L),
                new DataSourceDefinitionCache(),
                null, null);
        RegistrationResult result = service.register(def);
        assertTrue(result.isUp(), String.valueOf(result.getProbe()));
        DmsConnectionProvider provider = new DataSourceServiceConnectionProvider(service);
        explorer = new SchemaExplorer(provider);
        reader = new TableDataReader(provider, explorer);
        editor = new TableDataEditor(provider, explorer);
        exporter = new TableDataExporter(provider, explorer);
    }

    @AfterEach
    void tearDown() {
        if (service != null) {
            service.remove("zdb1");
        }
    }

    @Test
    void 方言解析与URL拼装() {
        assertEquals(DbDialect.ZDB, DbDialect.resolve(single("db-type", "zdb")));
        assertEquals(DbDialect.ZDB, DbDialect.resolve(single("db-type", "z-db")));
        assertEquals(DbDialect.ZDB, DbDialect.resolve(single("jdbc-url", url)));
        assertEquals(DbDialect.ZDB, DbDialect.resolve(single("driver-class-name", "com.zifang.z.db.jdbc.ZDbDriver")));
        assertEquals(DbDialect.ZDB, DbDialect.fromJdbcUrl("jdbc:zdb:mem:demo"));
        assertTrue(DbDialect.ZDB.isEmbedded());
        assertEquals("jdbc:zdb:/tmp/demo", DbDialect.ZDB.buildUrl(null, 0, "/tmp/demo"));
        assertEquals("jdbc:zdb:file:/tmp/demo", DbDialect.ZDB.buildUrl(null, 0, "jdbc:zdb:file:/tmp/demo"));
        assertNull(DruidDataSourcePool.driverUrlMismatch("com.zifang.z.db.jdbc.ZDbDriver", url));
        assertNotNull(DruidDataSourcePool.driverUrlMismatch("org.h2.Driver", url));
        assertEquals("jdbc:zdb:" + dir, DruidDataSourcePool.resolveUrl(props("zdb", dir.toString())));
        assertEquals(url, DruidDataSourcePool.resolveUrl(single("jdbc-url", url)));
        assertEquals("jdbc:zdb:mem:demo", DbDialect.ZDB.buildUrl(null, 0, "mem:demo"));
    }

    @Test
    void 浏览表清单字段主键索引与DDL() {
        List<SchemaObject> schemas = explorer.listSchemas("zdb1");
        assertEquals(List.of("main"), schemas.stream().map(SchemaObject::getName).toList());

        List<SchemaObject> tables = explorer.listTables("zdb1", "main", "TABLE");
        assertTrue(tables.stream().anyMatch(t -> "users".equals(t.getName())));
        assertTrue(tables.stream().anyMatch(t -> "logs".equals(t.getName())));

        TableDetail detail = explorer.describeTable("zdb1", "main", "users");
        assertEquals(4, detail.getColumns().size());
        ColumnMeta id = detail.getColumns().stream().filter(c -> "id".equals(c.getName())).findFirst().orElseThrow();
        assertTrue(id.isPrimaryKey());
        ColumnMeta name = detail.getColumns().stream().filter(c -> "name".equals(c.getName())).findFirst().orElseThrow();
        assertFalse(name.isNullable());
        assertEquals(64, name.getPrecision());
        assertNotNull(detail.getDdl());
        assertTrue(detail.getDdl().startsWith("CREATE TABLE"), detail.getDdl());
        assertTrue(detail.getDdl().contains("PRIMARY KEY"), detail.getDdl());
        assertTrue(detail.getIndexes().stream().anyMatch(i -> "idx_users_age".equals(i.getName())),
                String.valueOf(detail.getIndexes()));
    }

    @Test
    void 分页排序过滤与计数() {
        TableQuery q = new TableQuery();
        q.setSchema("main");
        q.setTable("users");
        q.setSortColumn("id");
        q.setSortOrder("DESC");
        TableFilter f = new TableFilter();
        f.setColumn("age");
        f.setOp(TableFilter.OP_GT);
        f.setValue("20");
        q.getFilters().add(f);
        TablePage page = reader.read("zdb1", q);
        assertEquals(2L, page.getTotal());
        assertEquals(2, page.getRows().size());
        assertEquals("2", page.getRows().get(0).get(0));
        assertEquals("1", page.getRows().get(1).get(0));

        TableQuery paged = new TableQuery();
        paged.setSchema("main");
        paged.setTable("users");
        paged.setSortColumn("id");
        paged.setPage(2);
        paged.setSize(1);
        TablePage p2 = reader.read("zdb1", paged);
        assertEquals(2L, p2.getTotal());
        assertEquals(1, p2.getRows().size());
        assertEquals("2", p2.getRows().get(0).get(0));
    }

    @Test
    void 行新增修改删除与守卫() throws Exception {
        RowMutation insert = new RowMutation();
        insert.setSchema("main");
        insert.setTable("users");
        insert.setValues(map("id", "3", "name", "carol", "age", "41", "note", null));
        assertEquals(1, editor.insert("zdb1", insert).getAffected());

        RowMutation update = new RowMutation();
        update.setSchema("main");
        update.setTable("users");
        update.setKey(map("id", "3"));
        update.setValues(map("name", "carol2", "note", null));
        assertEquals(1, editor.update("zdb1", update).getAffected());

        TableQuery q = new TableQuery();
        q.setSchema("main");
        q.setTable("users");
        TableFilter f = new TableFilter();
        f.setColumn("id");
        f.setOp(TableFilter.OP_EQ);
        f.setValue("3");
        q.getFilters().add(f);
        TablePage page = reader.read("zdb1", q);
        assertEquals(1, page.getRows().size());
        assertEquals("carol2", page.getRows().get(0).get(1));
        assertNull(page.getRows().get(0).get(3));

        RowMutation delete = new RowMutation();
        delete.setSchema("main");
        delete.setTable("users");
        delete.setKey(map("id", "3"));
        assertEquals(1, editor.delete("zdb1", delete).getAffected());

        RowMutation badColumn = new RowMutation();
        badColumn.setSchema("main");
        badColumn.setTable("users");
        badColumn.setValues(map("nope", "x"));
        assertThrows(IllegalArgumentException.class, () -> editor.insert("zdb1", badColumn));

        RowMutation noPk = new RowMutation();
        noPk.setSchema("main");
        noPk.setTable("logs");
        noPk.setKey(map("msg", "a"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> editor.delete("zdb1", noPk));
        assertTrue(e.getMessage().contains("没有主键"), e.getMessage());
        assertEquals(2L, countUsers());
    }

    @Test
    void 导出CSV_JSON_SQL() {
        TableQuery q = new TableQuery();
        q.setSchema("main");
        q.setTable("users");
        q.setSortColumn("id");
        q.setSortOrder("ASC");

        String csv = exporter.export("zdb1", q, "csv", 100);
        assertTrue(csv.startsWith("id,name,age,note"), csv);
        assertTrue(csv.contains("\"bob, jr\""), csv);
        assertTrue(csv.contains("\"line1\nline2\""), csv);

        String json = exporter.export("zdb1", q, "json", 100);
        assertTrue(json.startsWith("["), json);
        assertTrue(json.contains("\"name\":\"alice\""), json);
        assertTrue(json.contains("\"note\":null"), json);

        String sql = exporter.export("zdb1", q, "sql", 100);
        assertTrue(sql.contains("INSERT INTO"), sql);
        assertTrue(sql.contains("'bob, jr'"), sql);
        assertTrue(sql.contains("NULL"), sql);
    }

    @Test
    void SQL控制台读写与zdb扩展命令() {
        SqlExecutor readOnly = new SqlExecutor(new DataSourceServiceConnectionProvider(service),
                new SqlStatementGuard(true, 4000, 10));
        SqlExecutionResult r = readOnly.execute("zdb1", "SELECT id, name FROM users ORDER BY id", null);
        assertTrue(r.isHasResultSet());
        assertEquals(List.of("id", "name"), r.getColumns());
        assertEquals(2, r.getRows().size());
        assertEquals("alice", r.getRows().get(0).get(1));
        assertThrows(IllegalArgumentException.class,
                () -> readOnly.execute("zdb1", "DELETE FROM users", null));

        SqlExecutor rw = new SqlExecutor(new DataSourceServiceConnectionProvider(service),
                new SqlStatementGuard(false, 4000, 10));
        SqlExecutionResult w = rw.execute("zdb1", "UPDATE users SET age = 31 WHERE id = 1", null);
        assertFalse(w.isHasResultSet());
        assertEquals(1L, w.getUpdateCount());

        SqlExecutionResult binlog = rw.execute("zdb1", "SHOW BINLOG LIMIT 5", null);
        assertTrue(binlog.isHasResultSet());
        assertTrue(binlog.getColumns().contains("event_type"), String.valueOf(binlog.getColumns()));
        assertTrue(binlog.getRows().size() >= 1);
        SqlExecutionResult recovery = rw.execute("zdb1", "SHOW RECOVERY", null);
        assertTrue(recovery.isHasResultSet());
        assertTrue(recovery.getRows().size() >= 1);
    }

    private long countUsers() throws Exception {
        try (Connection conn = DriverManager.getConnection(url);
             Statement st = conn.createStatement();
             java.sql.ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM users")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static Map<String, String> props(String type, String database) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("db-type", type);
        p.put("database", database);
        return p;
    }

    private static Map<String, String> single(String k, String v) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put(k, v);
        return p;
    }

    private static Map<String, String> map(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }
}
