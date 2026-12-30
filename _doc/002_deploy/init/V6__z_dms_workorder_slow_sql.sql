-- =====================================================================================
-- V6: SQL 审批工单 + 慢 SQL 审计（z-dms 形态 B）
-- 幂等：CREATE TABLE IF NOT EXISTS。工单表只存提交的 SQL 文本与审批结论，
-- 流程实例本体由 z-wf 的 ZWF_* 表承载（process_instance_id 关联）。
-- 慢 SQL 表只存脱字面量摘要 + 原语句（不含连接凭据）。
-- =====================================================================================

CREATE TABLE IF NOT EXISTS z_dms_workorder (
    id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    title               VARCHAR(200)  NOT NULL COMMENT '工单标题',
    datasource_id       VARCHAR(128)  NOT NULL COMMENT '目标数据源 id',
    sql_text            TEXT          NOT NULL COMMENT '提交审批的 SQL',
    sql_digest          VARCHAR(512)  NULL     COMMENT '语句摘要（字面量抹除）',
    statement_kind      VARCHAR(16)   NOT NULL COMMENT 'READ / WRITE',
    status              VARCHAR(32)   NOT NULL COMMENT 'PENDING_APPROVAL / APPROVED / REJECTED / EXECUTED / EXECUTE_FAILED / CANCELLED',
    applicant           VARCHAR(128)  NOT NULL COMMENT '提交人',
    approver            VARCHAR(128)  NULL     COMMENT '审批人',
    approve_comment     VARCHAR(1024) NULL     COMMENT '审批意见',
    process_instance_id VARCHAR(128)  NULL     COMMENT 'z-wf 流程实例 id',
    result_message      VARCHAR(1024) NULL     COMMENT '执行结果 / 失败原因',
    update_count        BIGINT        NULL     COMMENT '批准执行后的影响行数',
    row_count           BIGINT        NULL     COMMENT '批准执行后的结果行数',
    created_at          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    executed_at         DATETIME      NULL,
    PRIMARY KEY (id),
    KEY idx_zdms_workorder_status_time (status, created_at),
    KEY idx_zdms_workorder_ds_time (datasource_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'z-dms SQL 审批工单';

CREATE TABLE IF NOT EXISTS z_dms_slow_sql (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    datasource_id VARCHAR(128) NOT NULL COMMENT '目标数据源 id',
    operator     VARCHAR(128) NOT NULL COMMENT '操作人',
    source       VARCHAR(32)  NOT NULL COMMENT '入口：CONSOLE / WORKORDER / MASKED',
    sql_digest   VARCHAR(512) NULL     COMMENT '语句摘要（字面量抹除）',
    sql_text     TEXT         NOT NULL COMMENT '原始语句',
    latency_ms   BIGINT       NOT NULL COMMENT '执行耗时（毫秒）',
    row_count    BIGINT       NOT NULL DEFAULT 0 COMMENT '结果行数或影响行数',
    threshold_ms BIGINT       NOT NULL COMMENT '当次判定阈值（毫秒）',
    success      TINYINT      NOT NULL DEFAULT 1 COMMENT '1=成功 0=失败',
    occurred_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_zdms_slow_sql_time (occurred_at),
    KEY idx_zdms_slow_sql_ds_time (datasource_id, occurred_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'z-dms 慢 SQL 审计记录';
