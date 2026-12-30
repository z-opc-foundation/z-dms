package com.zifang.z.dms.admin.masked;

import com.zifang.z.dms.core.explorer.DmsConnectionProvider;
import com.zifang.z.dms.core.explorer.SqlExecutionResult;
import com.zifang.z.dms.core.explorer.SqlExecutor;
import com.zifang.z.dms.core.explorer.SqlStatementGuard;
import com.zifang.z.security.mask.core.domain.MaskPolicy;
import com.zifang.z.security.mask.core.domain.MaskType;
import com.zifang.z.security.mask.core.service.MaskResult;
import com.zifang.z.security.mask.core.service.MaskService;
import com.zifang.z.security.mask.core.support.DefaultPolicies;
import com.zifang.z.security.sense.core.domain.SenseResult;
import com.zifang.z.security.sense.core.domain.SensitiveCategory;
import com.zifang.z.security.sense.core.domain.SensitiveLevel;
import com.zifang.z.security.sense.core.service.SenseService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 脱敏查询台：基于 z-security-sense-core 识别 + z-security-mask-core 脱敏的只读查询。
 *
 * <p><b>安全红线</b>：
 * <ul>
 *   <li>只放行只读语句（{@link SqlStatementGuard} readOnly=true）；</li>
 *   <li>结果单元格逐格脱敏后才返回，绝不返回 {@code MaskedItem.getOriginal()} /
 *       {@code SensitiveHit.snippet()} 等原始敏感值；</li>
 *   <li>默认策略表没有 {@code OTHER} 类别兜底 ⇒ 这里追加一条 {@code category=null} 的
 *       FULL 兜底策略，保证任何命中都会被遮蔽而不是原文透出。</li>
 * </ul>
 */
public class MaskedQueryService {

    public static final String FALLBACK_POLICY_ID = "fallback_full";

    private final DmsMaskedQueryProperties props;
    private final SenseService senseService;
    private final MaskService maskService;
    private final SqlStatementGuard guard;
    private final SqlExecutor executor;

    public MaskedQueryService(DmsMaskedQueryProperties props, DmsConnectionProvider connectionProvider) {
        this.props = props;
        this.senseService = new SenseService();
        List<MaskPolicy> policies = new ArrayList<>(DefaultPolicies.policies());
        policies.add(new MaskPolicy(FALLBACK_POLICY_ID, null, MaskType.FULL, SensitiveLevel.L1));
        this.maskService = new MaskService(senseService, policies);
        this.guard = new SqlStatementGuard(true, Math.max(1, props.getMaxSqlLength()), Math.max(1, props.getMaxRows()));
        this.executor = new SqlExecutor(connectionProvider, guard);
        this.executor.setTimeoutSeconds(Math.max(1, props.getTimeoutSeconds()));
    }

    public DmsMaskedQueryProperties props() {
        return props;
    }

    /** 执行一条只读 SQL，返回逐格脱敏后的结果。 */
    public MaskedQueryResult query(String sourceId, String sql, Integer requestedMaxRows) {
        SqlExecutionResult raw = executor.execute(sourceId, sql, requestedMaxRows, false);
        MaskedQueryResult out = new MaskedQueryResult();
        out.setSourceId(raw.getSourceId());
        out.setDigest(raw.getDigest());
        out.setColumns(raw.getColumns());
        out.setStatementKind("READ");
        out.setTruncated(raw.isTruncated());
        out.setLatencyMs(raw.getLatencyMs());
        out.setRowCount(raw.getRows().size());

        List<List<String>> maskedRows = new ArrayList<>();
        List<List<Boolean>> maskedFlags = new ArrayList<>();
        Map<String, Integer> categoryCounts = new LinkedHashMap<>();
        int hitCount = 0;
        int maskedCellCount = 0;
        SensitiveLevel maxLevel = null;

        for (List<String> row : raw.getRows()) {
            List<String> maskedRow = new ArrayList<>(row.size());
            List<Boolean> flags = new ArrayList<>(row.size());
            for (String cell : row) {
                if (cell == null || cell.isEmpty()) {
                    maskedRow.add(cell);
                    flags.add(false);
                    continue;
                }
                SenseResult sense = senseService.detect(cell);
                MaskResult mr = maskService.mask(cell, sense);
                String maskedText = mr.getMaskedText();
                boolean masked = mr.isMasked() && sense.getHitCount() > 0;
                // 兜底：识别到敏感但脱敏结果与原文一致 ⇒ 整格用 * 覆盖，绝不透出原文
                if (sense.isSensitive() && cell.equals(maskedText)) {
                    maskedText = stars(cell.length());
                    masked = true;
                }
                maskedRow.add(maskedText);
                flags.add(masked);
                if (sense.getHitCount() > 0) {
                    hitCount += sense.getHitCount();
                    maskedCellCount++;
                    for (String category : sense.getCategoryCounts().keySet()) {
                        categoryCounts.merge(category, 1, Integer::sum);
                    }
                    SensitiveLevel lv = sense.getMaxLevel();
                    if (lv != null && (maxLevel == null || lv.getWeight() > maxLevel.getWeight())) {
                        maxLevel = lv;
                    }
                }
            }
            maskedRows.add(maskedRow);
            maskedFlags.add(flags);
        }
        out.setRows(maskedRows);
        out.setMaskedFlags(maskedFlags);
        out.setHitCount(hitCount);
        out.setMaskedCellCount(maskedCellCount);
        out.setMasked(hitCount > 0);
        out.setCategoryCounts(categoryCounts);
        out.setMaxLevel(maxLevel == null ? null : maxLevel.name());
        return out;
    }

    private static String stars(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append('*');
        }
        return sb.toString();
    }

    /** 脱敏查询结果（只含脱敏后的值）。 */
    public static class MaskedQueryResult {
        private String sourceId;
        private String digest;
        private String statementKind;
        private List<String> columns = new ArrayList<>();
        private List<List<String>> rows = new ArrayList<>();
        private List<List<Boolean>> maskedFlags = new ArrayList<>();
        private boolean truncated;
        private long latencyMs;
        private int rowCount;
        private int hitCount;
        private int maskedCellCount;
        private boolean masked;
        private Map<String, Integer> categoryCounts = new LinkedHashMap<>();
        private String maxLevel;

        public String getSourceId() { return sourceId; }
        public void setSourceId(String sourceId) { this.sourceId = sourceId; }
        public String getDigest() { return digest; }
        public void setDigest(String digest) { this.digest = digest; }
        public String getStatementKind() { return statementKind; }
        public void setStatementKind(String statementKind) { this.statementKind = statementKind; }
        public List<String> getColumns() { return columns; }
        public void setColumns(List<String> columns) { this.columns = columns; }
        public List<List<String>> getRows() { return rows; }
        public void setRows(List<List<String>> rows) { this.rows = rows; }
        public List<List<Boolean>> getMaskedFlags() { return maskedFlags; }
        public void setMaskedFlags(List<List<Boolean>> maskedFlags) { this.maskedFlags = maskedFlags; }
        public boolean isTruncated() { return truncated; }
        public void setTruncated(boolean truncated) { this.truncated = truncated; }
        public long getLatencyMs() { return latencyMs; }
        public void setLatencyMs(long latencyMs) { this.latencyMs = latencyMs; }
        public int getRowCount() { return rowCount; }
        public void setRowCount(int rowCount) { this.rowCount = rowCount; }
        public int getHitCount() { return hitCount; }
        public void setHitCount(int hitCount) { this.hitCount = hitCount; }
        public int getMaskedCellCount() { return maskedCellCount; }
        public void setMaskedCellCount(int maskedCellCount) { this.maskedCellCount = maskedCellCount; }
        public boolean isMasked() { return masked; }
        public void setMasked(boolean masked) { this.masked = masked; }
        public Map<String, Integer> getCategoryCounts() { return categoryCounts; }
        public void setCategoryCounts(Map<String, Integer> categoryCounts) { this.categoryCounts = categoryCounts; }
        public String getMaxLevel() { return maxLevel; }
        public void setMaxLevel(String maxLevel) { this.maxLevel = maxLevel; }
    }
}
