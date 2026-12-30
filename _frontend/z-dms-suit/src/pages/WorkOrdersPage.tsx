import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Alert,
  App as AntdApp,
  Button,
  Card,
  Drawer,
  Empty,
  Form,
  Input,
  Modal,
  Popconfirm,
  Select,
  Space,
  Table,
  Tag,
  Timeline,
  Typography,
} from 'antd'
import type { TableColumnsType } from 'antd'
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons'
import {
  approveWorkOrder,
  cancelWorkOrder,
  listExplorerSources,
  listWorkOrders,
  submitWorkOrder,
  workOrderCapabilities,
  workOrderTrace,
} from '../api'
import type {
  ExplorerSource,
  WorkOrderCapabilities,
  WorkOrderRecord,
  WorkOrderTrace,
} from '../types'

const STATUS_META: Record<string, { color: string; label: string }> = {
  PENDING_APPROVAL: { color: 'gold', label: '待审批' },
  APPROVED: { color: 'blue', label: '已批准' },
  REJECTED: { color: 'red', label: '已驳回' },
  EXECUTED: { color: 'green', label: '已执行' },
  EXECUTE_FAILED: { color: 'volcano', label: '执行失败' },
  CANCELLED: { color: 'default', label: '已取消' },
}

const KIND_TAG = (k: string) => (k === 'WRITE' ? <Tag color="orange">写</Tag> : <Tag color="blue">读</Tag>)

interface SubmitFormValues {
  title?: string
  sourceId: string
  sql: string
}

/**
 * SQL 审批工单页：提交 → z-wf 审批流 → 批准后自动执行。
 *
 * 服务端护栏：提交与审批都需要对应权限点；写语句批准后执行仍受
 * `z.dms.workorder.allow-write-execution` 开关约束；全流程写使用流水与审批轨迹。
 */
export default function WorkOrdersPage() {
  const { message } = AntdApp.useApp()
  const [rows, setRows] = useState<WorkOrderRecord[]>([])
  const [sources, setSources] = useState<ExplorerSource[]>([])
  const [caps, setCaps] = useState<WorkOrderCapabilities | null>(null)
  const [loading, setLoading] = useState(false)
  const [statusFilter, setStatusFilter] = useState<string | undefined>(undefined)

  const [submitOpen, setSubmitOpen] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [form] = Form.useForm<SubmitFormValues>()

  const [decision, setDecision] = useState<{ row: WorkOrderRecord; approved: boolean } | null>(null)
  const [comment, setComment] = useState('')
  const [deciding, setDeciding] = useState(false)

  const [traceOpen, setTraceOpen] = useState(false)
  const [traceRow, setTraceRow] = useState<WorkOrderRecord | null>(null)
  const [trace, setTrace] = useState<WorkOrderTrace | null>(null)
  const [traceLoading, setTraceLoading] = useState(false)

  const reload = useCallback(async () => {
    setLoading(true)
    try {
      setRows(await listWorkOrders(statusFilter))
    } catch (e: any) {
      message.error(e?.message || '加载工单列表失败')
    } finally {
      setLoading(false)
    }
  }, [statusFilter, message])

  useEffect(() => {
    void reload()
  }, [reload])

  useEffect(() => {
    listExplorerSources().then(setSources).catch(() => setSources([]))
    workOrderCapabilities().then(setCaps).catch(() => setCaps(null))
  }, [])

  const handleSubmit = async () => {
    try {
      const values = await form.validateFields()
      setSubmitting(true)
      const created = await submitWorkOrder({
        title: values.title?.trim() || undefined,
        sourceId: values.sourceId,
        sql: values.sql,
      })
      message.success(`工单 #${created.id} 已提交，等待审批`)
      setSubmitOpen(false)
      form.resetFields()
      await reload()
    } catch (e: any) {
      if (e?.errorFields) return
      message.error(e?.message || '提交工单失败')
    } finally {
      setSubmitting(false)
    }
  }

  const handleDecide = async () => {
    if (!decision) return
    setDeciding(true)
    try {
      const updated = await approveWorkOrder(decision.row.id, decision.approved, comment.trim() || undefined)
      message.success(
        decision.approved
          ? `工单 #${updated.id} 已批准，状态：${STATUS_META[updated.status]?.label || updated.status}`
          : `工单 #${updated.id} 已驳回`,
      )
      setDecision(null)
      setComment('')
      await reload()
    } catch (e: any) {
      message.error(e?.message || '审批失败')
    } finally {
      setDeciding(false)
    }
  }

  const handleCancel = async (row: WorkOrderRecord) => {
    try {
      await cancelWorkOrder(row.id, '在控制台取消')
      message.success(`工单 #${row.id} 已取消`)
      await reload()
    } catch (e: any) {
      message.error(e?.message || '取消失败')
    }
  }

  const openTrace = async (row: WorkOrderRecord) => {
    setTraceRow(row)
    setTrace(null)
    setTraceOpen(true)
    setTraceLoading(true)
    try {
      setTrace(await workOrderTrace(row.id))
    } catch (e: any) {
      message.error(e?.message || '加载审批轨迹失败')
    } finally {
      setTraceLoading(false)
    }
  }

  const columns: TableColumnsType<WorkOrderRecord> = useMemo(
    () => [
      { title: '#', dataIndex: 'id', key: 'id', width: 64 },
      {
        title: '标题',
        dataIndex: 'title',
        key: 'title',
        width: 160,
        ellipsis: true,
        render: (v: string | null, r) => v || r.sqlDigest || '-',
      },
      { title: '数据源', dataIndex: 'datasourceId', key: 'datasourceId', width: 140, ellipsis: true },
      {
        title: '类型',
        dataIndex: 'statementKind',
        key: 'statementKind',
        width: 70,
        render: (k: string) => KIND_TAG(k),
      },
      { title: 'SQL', dataIndex: 'sqlText', key: 'sqlText', ellipsis: true },
      {
        title: '状态',
        dataIndex: 'status',
        key: 'status',
        width: 100,
        render: (s: string) => (
          <Tag color={STATUS_META[s]?.color || 'default'}>{STATUS_META[s]?.label || s}</Tag>
        ),
      },
      {
        title: '提交人',
        dataIndex: 'applicant',
        key: 'applicant',
        width: 110,
        ellipsis: true,
        render: (v: string | null) => v || '-',
      },
      {
        title: '审批人',
        dataIndex: 'approver',
        key: 'approver',
        width: 110,
        ellipsis: true,
        render: (v: string | null) => v || '-',
      },
      {
        title: '提交时间',
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 160,
        render: (v: number) => (v ? new Date(v).toLocaleString() : '-'),
      },
      {
        title: '操作',
        key: 'ops',
        width: 220,
        fixed: 'right',
        render: (_: unknown, r) => (
          <Space size={4}>
            {r.status === 'PENDING_APPROVAL' && caps?.canApprove && (
              <>
                <Button
                  size="small"
                  type="primary"
                  onClick={() => { setDecision({ row: r, approved: true }); setComment('') }}
                >
                  批准
                </Button>
                <Button
                  size="small"
                  danger
                  onClick={() => { setDecision({ row: r, approved: false }); setComment('') }}
                >
                  驳回
                </Button>
              </>
            )}
            {r.status === 'PENDING_APPROVAL' && caps?.canSubmit && (
              <Popconfirm title={`取消工单 #${r.id}？`} onConfirm={() => void handleCancel(r)}>
                <Button size="small" type="link">取消</Button>
              </Popconfirm>
            )}
            <Button size="small" type="link" onClick={() => void openTrace(r)}>轨迹</Button>
          </Space>
        ),
      },
    ],
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [caps],
  )

  const canSubmit = caps?.canSubmit !== false

  return (
    <div>
      <Card
        title="SQL 审批工单（提交 → z-wf 审批流 → 批准后执行）"
        extra={
          <Space>
            <Select
              allowClear
              style={{ width: 150 }}
              placeholder="按状态过滤"
              value={statusFilter}
              onChange={setStatusFilter}
              options={Object.entries(STATUS_META).map(([value, meta]) => ({ value, label: meta.label }))}
            />
            <Button icon={<ReloadOutlined />} onClick={() => void reload()} loading={loading}>
              刷新
            </Button>
            <Button
              type="primary"
              icon={<PlusOutlined />}
              disabled={!canSubmit}
              onClick={() => { form.setFieldsValue({ title: '', sourceId: sources[0]?.id, sql: 'SELECT 1' }); setSubmitOpen(true) }}
            >
              提交工单
            </Button>
          </Space>
        }
      >
        {caps && !caps.canSubmit && (
          <Alert
            type="info"
            showIcon
            style={{ marginBottom: 12 }}
            message="当前账号没有工单提交权限（DMS_WORKORDER_SUBMIT），仅可查看工单与审批轨迹。"
          />
        )}
        <Table<WorkOrderRecord>
          rowKey="id"
          size="small"
          columns={columns}
          dataSource={rows}
          loading={loading}
          pagination={{ pageSize: 20, showSizeChanger: true, showTotal: (t) => `共 ${t} 个工单` }}
          scroll={{ x: 1280 }}
          expandable={{
            expandedRowRender: (r) => (
              <Space direction="vertical" size={4} style={{ width: '100%' }}>
                <pre style={{ margin: 0, whiteSpace: 'pre-wrap', fontFamily: 'monospace' }}>{r.sqlText}</pre>
                {r.approveComment && <Typography.Text>审批意见：{r.approveComment}</Typography.Text>}
                {r.resultMessage && (
                  <Typography.Text type={r.status === 'EXECUTE_FAILED' ? 'danger' : undefined}>
                    执行结果：{r.resultMessage}
                  </Typography.Text>
                )}
                {r.updateCount != null && <Typography.Text>影响行数：{r.updateCount}</Typography.Text>}
                {r.rowCount != null && <Typography.Text>结果行数：{r.rowCount}</Typography.Text>}
                {r.executedAt != null && (
                  <Typography.Text type="secondary">
                    执行时间：{new Date(r.executedAt).toLocaleString()}
                  </Typography.Text>
                )}
              </Space>
            ),
            rowExpandable: () => true,
          }}
        />
      </Card>

      <Modal
        open={submitOpen}
        width={640}
        title="提交 SQL 审批工单"
        onCancel={() => setSubmitOpen(false)}
        onOk={() => void handleSubmit()}
        okText="提交审批"
        cancelText="取消"
        confirmLoading={submitting}
      >
        <Form form={form} layout="vertical">
          <Form.Item name="title" label="标题">
            <Input placeholder="例如：补正订单状态（可选）" maxLength={200} />
          </Form.Item>
          <Form.Item name="sourceId" label="数据源" rules={[{ required: true, message: '请选择数据源' }]}>
            <Select
              options={sources.map((s) => ({ value: s.id, label: `${s.name} (${s.id})` }))}
              placeholder="选择目标数据源"
            />
          </Form.Item>
          <Form.Item name="sql" label="SQL（单语句）" rules={[{ required: true, message: '请输入 SQL' }]}>
            <Input.TextArea rows={8} style={{ fontFamily: 'monospace' }} placeholder="提交一条待审批的 SQL" />
          </Form.Item>
        </Form>
      </Modal>

      <Modal
        open={!!decision}
        title={decision?.approved ? `批准工单 #${decision?.row.id}` : `驳回工单 #${decision?.row.id}`}
        onCancel={() => setDecision(null)}
        onOk={() => void handleDecide()}
        okText={decision?.approved ? '批准并执行' : '驳回'}
        okButtonProps={{ danger: !decision?.approved }}
        cancelText="取消"
        confirmLoading={deciding}
      >
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          <Alert
            type={decision?.approved ? 'warning' : 'info'}
            showIcon
            message={decision?.approved
              ? '批准后服务端会按配置自动执行该 SQL（写语句受 allow-write-execution 开关约束），执行结果会落库。'
              : '驳回后流程结束，SQL 不会执行。'}
          />
          <Input.TextArea
            rows={4}
            value={comment}
            onChange={(e) => setComment(e.target.value)}
            placeholder="审批意见（可选）"
          />
        </Space>
      </Modal>

      <Drawer
        open={traceOpen}
        onClose={() => setTraceOpen(false)}
        width={560}
        title={traceRow ? `审批轨迹 · 工单 #${traceRow.id}` : '审批轨迹'}
      >
        {traceLoading && <Typography.Text type="secondary">加载中…</Typography.Text>}
        {!traceLoading && trace && (
          <Space direction="vertical" size={16} style={{ width: '100%' }}>
            {trace.processInstanceId && (
              <Typography.Text type="secondary">流程实例：{trace.processInstanceId}</Typography.Text>
            )}
            {trace.activities.length === 0 ? (
              <Empty description="暂无活动轨迹" />
            ) : (
              <Timeline
                items={trace.activities.map((a, i) => ({
                  key: a.activityId || i,
                  color: a.endTime ? 'blue' : 'gray',
                  children: (
                    <Space direction="vertical" size={2}>
                      <Typography.Text strong>{a.activityName || a.activityId}</Typography.Text>
                      <Typography.Text type="secondary">
                        {a.activityType || '-'}
                        {a.assignee ? ` · 处理人 ${a.assignee}` : ''}
                        {a.outcome ? ` · ${a.outcome}` : ''}
                      </Typography.Text>
                      {a.startTime != null && (
                        <Typography.Text type="secondary">
                          {new Date(a.startTime).toLocaleString()}
                          {a.endTime != null ? ` → ${new Date(a.endTime).toLocaleString()}` : ' → 进行中'}
                          {a.durationMillis != null ? `（${a.durationMillis} ms）` : ''}
                        </Typography.Text>
                      )}
                      {a.detail && <Typography.Text type="secondary">{a.detail}</Typography.Text>}
                    </Space>
                  ),
                }))}
              />
            )}
            {trace.comments.length > 0 && (
              <Card size="small" title="审批意见">
                {trace.comments.map((c) => (
                  <div key={String(c.id)} style={{ marginBottom: 8 }}>
                    <Typography.Text strong>{c.userId || '-'}</Typography.Text>
                    {c.time != null && (
                      <Typography.Text type="secondary"> · {new Date(c.time).toLocaleString()}</Typography.Text>
                    )}
                    <div>{c.content || '-'}</div>
                  </div>
                ))}
              </Card>
            )}
          </Space>
        )}
      </Drawer>
    </div>
  )
}
