package com.zifang.z.dms.admin.masked;

import com.zifang.z.dms.core.explorer.DmsConnectionProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脱敏查询台守卫：结果单元格脱敏、敏感原文绝不返回、写语句被只读闸拦截。
 */
class MaskedQueryServiceTest {

    private static final String PHONE = "13800138000";
    private static final String ID_CARD = "110101199001011237";
    private static final String BANK_CARD = "6222021234567890128";

    private Connection keepAlive;
    private MaskedQueryService service;

    @BeforeEach
    void setUp() throws Exception {
        String url = "jdbc:h2:mem:maskedtest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        keepAlive = DriverManager.getConnection(url, "sa", "");
        try (Statement st = keepAlive.createStatement()) {
            st.execute("DROP ALL OBJECTS");
            st.execute("CREATE TABLE fixture_user (id INT, name VARCHAR(64), phone VARCHAR(32),"
                    + " id_card VARCHAR(32), bank_card VARCHAR(64), note VARCHAR(128))");
            st.execute("INSERT INTO fixture_user VALUES (1, '张三', '" + PHONE + "', '" + ID_CARD
                    + "', '" + BANK_CARD + "', 'plain note')");
        }
        DmsConnectionProvider provider = sourceId -> DriverManager.getConnection(url, "sa", "");
        DmsMaskedQueryProperties props = new DmsMaskedQueryProperties();
        props.setMaxRows(50);
        service = new MaskedQueryService(props, provider);
    }

    @AfterEach
    void tearDown() throws SQLException {
        if (keepAlive != null) {
            keepAlive.close();
        }
    }

    @Test
    void 查询结果逐格脱敏且不返回原文() {
        MaskedQueryService.MaskedQueryResult result = service.query("fixture-source",
                "SELECT id, name, phone, id_card, bank_card, note FROM fixture_user", null);

        assertNotNull(result);
        assertEquals(1, result.getRowCount());
        assertTrue(result.isMasked());
        assertTrue(result.getHitCount() > 0);
        assertTrue(result.getMaskedCellCount() > 0);
        assertTrue(result.getCategoryCounts().size() > 0);

        String flat = result.getRows().toString();
        assertFalse(flat.contains(PHONE), "返回结果里出现了手机号原文: " + flat);
        assertFalse(flat.contains(ID_CARD), "返回结果里出现了身份证原文: " + flat);
        assertFalse(flat.contains(BANK_CARD), "返回结果里出现了银行卡原文: " + flat);
        assertTrue(flat.contains("*"), "应有打码单元格: " + flat);

        // 每个含敏感命中的格子都必须有 masked 标记
        boolean phoneMasked = result.getMaskedFlags().get(0).get(2);
        boolean idCardMasked = result.getMaskedFlags().get(0).get(3);
        boolean bankCardMasked = result.getMaskedFlags().get(0).get(4);
        assertTrue(phoneMasked && idCardMasked && bankCardMasked,
                "敏感列都应标记为已脱敏: " + result.getMaskedFlags());
    }

    @Test
    void 写语句被只读闸拒绝() {
        try {
            service.query("fixture-source", "DELETE FROM fixture_user", null);
            assertFalse(true, "只读闸应拒绝写语句");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("只读"), "错误信息应提示只读拦截: " + e.getMessage());
        }
    }

    @Test
    void 多语句被拒绝() {
        try {
            service.query("fixture-source", "SELECT 1; DROP TABLE fixture_user", null);
            assertFalse(true, "多语句应被拒绝");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("一条语句"), "错误信息应提示多语句: " + e.getMessage());
        }
    }
}
