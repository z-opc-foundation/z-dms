package com.zifang.z.dms.core.explorer;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlScriptSplitterTest {

    @Test
    void 按顶层分号拆分并跳过字符串与注释里的分号() {
        String script = "-- header comment\n"
                + "CREATE TABLE t (id INT, note VARCHAR(20));\n"
                + "INSERT INTO t VALUES (1, 'a;b'); /* block ; comment */\n"
                + "UPDATE t SET note = 'it''s;ok' WHERE id = 1;\n"
                + "SELECT $$ dollar ; quote $$;";
        List<String> parts = SqlScriptSplitter.split(script);
        assertEquals(4, parts.size(), parts.toString());
        assertTrue(parts.get(0).contains("CREATE TABLE t"));
        assertTrue(parts.get(1).contains("'a;b'"));
        assertTrue(parts.get(2).contains("it''s;ok"));
        assertTrue(parts.get(3).contains("dollar ; quote"));
    }

    @Test
    void 丢弃空片段与纯注释片段() {
        List<String> parts = SqlScriptSplitter.split(" ; -- only comment\n /* x */ ; SELECT 1; ");
        assertEquals(1, parts.size());
        assertEquals("SELECT 1", parts.get(0));
    }
}
