package com.zifang.z.dms.core.explorer;

import java.util.ArrayList;
import java.util.List;

/**
 * SQL 脚本拆分：把导入的多语句脚本按顶层分号切成单条语句。
 *
 * <p>会正确跳过字符串字面量（'' 与反斜杠转义）、双引号 / 反引号标识符、行注释
 * （-- 与 #）、块注释（/* ... *&#47;）以及 PostgreSQL 的美元引号（$$ ... $$ / $tag$ ... $tag$）
 * 里的分号；只含注释 / 空白的片段直接丢弃。
 */
public final class SqlScriptSplitter {

    private SqlScriptSplitter() {
    }

    public static List<String> split(String script) {
        List<String> out = new ArrayList<>();
        if (script == null || script.trim().isEmpty()) {
            return out;
        }
        int n = script.length();
        int start = 0;
        int i = 0;
        while (i < n) {
            char c = script.charAt(i);
            // 单 / 双引号字符串、反引号标识符
            if (c == '\'' || c == '"' || c == '`') {
                i = skipQuoted(script, i, c);
                continue;
            }
            // 行注释 -- 与 #
            if (c == '#'
                    || (c == '-' && i + 1 < n && script.charAt(i + 1) == '-')) {
                while (i < n && script.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            // 块注释
            if (c == '/' && i + 1 < n && script.charAt(i + 1) == '*') {
                int end = script.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                continue;
            }
            // PostgreSQL 美元引号
            if (c == '$') {
                String tag = dollarTag(script, i);
                if (tag != null) {
                    int end = script.indexOf(tag, i + tag.length());
                    i = end < 0 ? n : end + tag.length();
                    continue;
                }
            }
            if (c == ';') {
                addSegment(out, script.substring(start, i));
                start = i + 1;
            }
            i++;
        }
        if (start < n) {
            addSegment(out, script.substring(start));
        }
        return out;
    }

    private static void addSegment(List<String> out, String segment) {
        String trimmed = segment.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        if (SqlStatementGuard.stripCommentsAndLiterals(trimmed).trim().isEmpty()) {
            return;
        }
        out.add(trimmed);
    }

    private static int skipQuoted(String s, int start, char quote) {
        int n = s.length();
        int i = start + 1;
        while (i < n) {
            char t = s.charAt(i);
            if (t == '\\' && quote != '`' && i + 1 < n) {
                i += 2;
                continue;
            }
            if (t == quote) {
                if (i + 1 < n && s.charAt(i + 1) == quote) {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        return n;
    }

    private static String dollarTag(String s, int start) {
        int n = s.length();
        int i = start + 1;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '$') {
                return s.substring(start, i + 1);
            }
            if (!(Character.isLetterOrDigit(c) || c == '_')) {
                return null;
            }
            i++;
        }
        return null;
    }
}
