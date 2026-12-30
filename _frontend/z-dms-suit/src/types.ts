/**
 * z-dms 控制台的数据契约（与 z-dms-admin 的 web/dto 一一对应）。
 */

/** 一行数据源（含健康态）。 */
export interface SourceItem {
  id: string
  name: string
  type: string
  /** 凭据引用（<group>/<key>）；界面上只有这个，没有口令。 */
  credentialRef?: string | null
  properties: Record<string, string>
  /** UP / DOWN / UNKNOWN */
  health: string
  detail?: string | null
  latencyMs?: number | null
  checkedAt?: number | null
}

/** 测连接回执（真实发起连接后的结论）。 */
export interface ProbeResult {
  id: string
  name: string
  up: boolean
  health: string
  detail?: string | null
  latencyMs?: number | null
  checkedAt?: number | null
  /** 本次测连接的目标（host:port/database 或 jdbc-url），不含任何凭据。 */
  target?: string | null
}

/** 变更流水一条（含前后值 JSON 快照）。 */
export interface ChangeRecord {
  id: number
  datasourceId: string
  changeType: string
  credentialRef?: string | null
  operator?: string | null
  detail?: string | null
  beforeValue?: string | null
  afterValue?: string | null
  changedAt: number
}

/** 审计流水一条（变更与使用合流）。 */
export interface AuditEntry {
  category: 'CHANGE' | 'USAGE'
  datasourceId: string
  action: string
  operator?: string | null
  success: boolean
  detail?: string | null
  latencyMs?: number | null
  occurredAt: number
  beforeValue?: string | null
  afterValue?: string | null
}

/** 登记 / 编辑表单。**没有口令字段** —— 凭据面只有 credentialRef。 */
export interface SourceForm {
  id: string
  name: string
  type: string
  credentialRef?: string
  properties: Record<string, string>
}

/** 前后值快照的解析结果（定义视图）。 */
export interface DefSnapshot {
  id?: string
  name?: string
  type?: string
  credentialRef?: string
  properties?: Record<string, string>
}

/* ────────────────────────── 权限与登录态 ────────────────────────── */

/** /auth/me 回执（权限管控开关 + 我的权限点）。 */
export interface MeInfo {
  /** 权限管控是否开启（false = 免登录模式）。 */
  enabled: boolean
  authenticated: boolean
  display?: string | null
  /** 权限服务不可用被降级（按无权限处理，稍后重试）。 */
  degraded: boolean
  permissions: string[]
  /** 未登录时给的 SSO 登录跳转地址（可能为空）。 */
  loginUrl?: string | null
}

/** 权限点元数据（/auth/points）。 */
export interface PermissionPointInfo {
  code: string
  label: string
  description: string
  sortOrder: number
}

/* ────────────────────────── 数据浏览 ────────────────────────── */

/** 浏览页能力位（行编辑开关；写执行开 && 当前用户有 DMS_SQL_WRITE）。 */
export interface ExplorerCapabilities {
  writeEnabled: boolean
  canWrite: boolean
  maxPageSize: number
}

/** 行级写请求（values 用于新增/修改，key 用于按主键定位修改/删除）。 */
export interface RowMutation {
  schema: string
  table: string
  values?: Record<string, string | null>
  key?: Record<string, string | null>
}

/** 行级写回执。 */
export interface RowMutationResult {
  action: string
  schema: string
  table: string
  affected: number
}

/** 可浏览数据源的最小视图（无凭据引用、无连接属性）。 */
export interface ExplorerSource {
  id: string
  name: string
  type: string
}

/** 库 / 表 / 视图节点。 */
export interface SchemaNode {
  name: string
  kind: 'SCHEMA' | 'TABLE' | 'VIEW'
  remark?: string | null
}

/** 字段元数据。 */
export interface ColumnMeta {
  name: string
  typeName: string
  precision: number
  scale: number
  nullable: boolean
  primaryKey: boolean
  autoIncrement: boolean
  defaultValue?: string | null
  remark?: string | null
  ordinal: number
}

/** 索引元数据。 */
export interface IndexMeta {
  name: string
  columns: string
  nonUnique: boolean
}

/** 表结构（字段 + 索引 + 建表语句；DDL 不支持的库为 null）。 */
export interface TableDetail {
  schema: string
  table: string
  kind: string
  remark?: string | null
  ddl?: string | null
  columns: ColumnMeta[]
  indexes: IndexMeta[]
}

/** 浏览过滤器（值参数化，列名白名单在后端校验）。 */
export interface TableFilter {
  column: string
  op: 'EQ' | 'NE' | 'LIKE' | 'GT' | 'GE' | 'LT' | 'LE' | 'IS_NULL' | 'IS_NOT_NULL'
  value?: string
}

/** 表数据查询（分页 + 排序 + 过滤）。 */
export interface TableQuery {
  schema: string
  table: string
  page: number
  size: number
  sortColumn?: string
  sortOrder?: 'ASC' | 'DESC'
  filters?: TableFilter[]
  countTotal?: boolean
}

/** 表数据分页回执（total=-1 表示总数未知；值统一是展示字符串，二进制有占位标记）。 */
export interface TablePage {
  schema: string
  table: string
  columns: string[]
  rows: string[][]
  total: number
  page: number
  size: number
  truncated: boolean
  latencyMs: number
}

/* ────────────────────────── SQL 控制台 ────────────────────────── */

/** 控制台能力位（服务端写开关、行数/超时/长度上限）。 */
export interface ConsoleCapabilities {
  writeEnabled: boolean
  /** 当前账号是否具备写权限（服务端算好的「写开关 && DMS_SQL_WRITE」）。 */
  canWrite?: boolean
  maxRows: number
  maxSqlLength: number
  timeoutSeconds: number
  maxImportStatements?: number
}

/** SQL 脚本导入结果（按语句汇总）。 */
export interface SqlImportItem {
  index: number
  digest: string
  statementKind: 'READ' | 'WRITE'
  hasResultSet: boolean
  updateCount: number
  rowCount: number
  truncated: boolean
  latencyMs: number
}

/** SQL 脚本导入回执。 */
export interface SqlImportResult {
  sourceId: string
  total: number
  succeeded: number
  totalUpdateCount: number
  totalLatencyMs: number
  results: SqlImportItem[]
}

/** SQL 执行回执（查询给 columns/rows，写给 updateCount）。 */
export interface SqlExecutionView {
  sourceId: string
  digest: string
  columns: string[]
  rows: string[][]
  hasResultSet: boolean
  updateCount: number
  truncated: boolean
  latencyMs: number
  statementKind: 'READ' | 'WRITE'
}

/** SQL 执行历史一条。 */
export interface SqlHistoryRecord {
  id: number
  datasourceId: string
  operator: string
  sqlDigest?: string | null
  sqlText: string
  statementKind: 'READ' | 'WRITE'
  success: boolean
  rowCount: number
  latencyMs?: number | null
  errorMessage?: string | null
  executedAt: number
}

/* ────────────────────────── SQL 审批工单 ────────────────────────── */

/** SQL 审批工单（提交 → z-wf 审批流 → 批准后执行）。 */
export interface WorkOrderRecord {
  id: number
  title?: string | null
  datasourceId: string
  sqlText: string
  sqlDigest?: string | null
  statementKind: 'READ' | 'WRITE'
  /** PENDING_APPROVAL / APPROVED / REJECTED / EXECUTED / EXECUTE_FAILED / CANCELLED */
  status: string
  applicant?: string | null
  approver?: string | null
  approveComment?: string | null
  processInstanceId?: string | null
  resultMessage?: string | null
  updateCount?: number | null
  rowCount?: number | null
  createdAt: number
  updatedAt: number
  executedAt?: number | null
}

/** 工单页能力位。 */
export interface WorkOrderCapabilities {
  canSubmit: boolean
  canApprove: boolean
  executeOnApprove: boolean
}

/** 审批轨迹的一个活动节点。 */
export interface WorkOrderActivity {
  activityId: string
  activityName?: string | null
  activityType?: string | null
  assignee?: string | null
  startTime?: number | null
  endTime?: number | null
  durationMillis?: number | null
  outcome?: string | null
  detail?: string | null
}

/** 审批意见一条。 */
export interface WorkOrderComment {
  id: number | string
  taskId?: string | null
  userId?: string | null
  type?: string | null
  content?: string | null
  time?: number | null
}

/** 工单审批轨迹（活动 + 评论）。 */
export interface WorkOrderTrace {
  workorderId: number
  processInstanceId?: string | null
  activities: WorkOrderActivity[]
  comments: WorkOrderComment[]
}

/* ────────────────────────── 慢 SQL 审计 ────────────────────────── */

/** 慢 SQL 审计记录一条。 */
export interface SlowSqlRecord {
  id: number
  datasourceId: string
  operator?: string | null
  /** 入口：CONSOLE / WORKORDER / MASKED */
  source: string
  sqlDigest?: string | null
  sqlText: string
  latencyMs: number
  rowCount: number
  thresholdMs: number
  success: boolean
  occurredAt: number
}

/** 按数据源聚合的慢 SQL 统计。 */
export interface SlowSqlStat {
  datasourceId: string
  count: number
  avgLatencyMs: number
  maxLatencyMs: number
}

/** 慢 SQL 统计总览。 */
export interface SlowSqlStats {
  total: number
  avgLatencyMs: number
  maxLatencyMs: number
  thresholdMs: number
  byDatasource: SlowSqlStat[]
}

/** 慢 SQL 页能力位（阈值是否可配）。 */
export interface SlowSqlCapabilities {
  enabled: boolean
  thresholdMs: number
  canConfigure: boolean
}

/* ────────────────────────── 数据脱敏查询台 ────────────────────────── */

/** 脱敏查询台能力位。 */
export interface MaskedQueryCapabilities {
  maxRows: number
  maxSqlLength: number
  timeoutSeconds: number
  readOnly: boolean
  fallbackPolicy?: string | null
}

/** 脱敏查询回执（rows 已逐格脱敏；maskedFlags 标出被脱敏的格子）。 */
export interface MaskedQueryResult {
  sourceId: string
  digest: string
  statementKind: string
  columns: string[]
  rows: string[][]
  maskedFlags: boolean[][]
  truncated: boolean
  latencyMs: number
  rowCount: number
  hitCount: number
  maskedCellCount: number
  masked: boolean
  categoryCounts: Record<string, number>
  maxLevel?: string | null
}
