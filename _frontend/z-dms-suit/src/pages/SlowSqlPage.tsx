import { useCallback, useEffect, useState } from 'react'
import {
  Alert,
  App as AntdApp,
  Button,
  Card,
  Col,
  InputNumber,
  Row,
  Select,
  Space,
  Statistic,
  Table,
  Tag,
  Typography,
} from 'antd'
import type { TableColumnsType } from 'antd'
import { ReloadOutlined, SettingOutlined } from '@ant-design/icons'
import {
  listSlowSql,
  listSources,
  slowSqlCapabilities,
  slowSqlStats,
  updateSlowSqlThreshold,
} from '../api'
import type { SlowSqlCapabilities, SlowSqlRecord, SlowSqlStat, SlowSqlStats } from '../types'

const SOURCE_META: Record<string, { color: string; label: string }> = {
  CONSOLE: { color: 'blue', label: 'SQL 控制台' },
  WORKORDER: { color: 'purple', label: '审批工单' },
  MASKED: { color: 'cyan', label: '脱敏查询' },
}

/**
 * 慢 SQL 审计页：记录列表 / 统计总览 / 阈值配置。
 *
 * 记录来自 SQL 控制台、审批工单执行与脱敏查询三条入口（服务端 `recordIfSlow` 统一落库）；
 * 阈值运行期可调（内存值，重启回到 `z.dms.slow-sql.threshold-ms`）。
 */
export default function SlowSqlPage() {
  const { message } = AntdApp.useApp()
  const [caps, setCaps] = useState<SlowSqlCapabilities | null>(null)
  const [stats, setStats] = useState<SlowSqlStats | null>(null)
  const [rows, setRows] = useState<SlowSqlRecord[]>([])
  const [sourceIds, setSourceIds] = useState<string[]>([])
  const [datasourceId, setDatasourceId] = useState<string | undefined>(undefined)
  const [loading, setLoading] = useState(false)
  const [thresholdInput, setThresholdInput] = useState<number | null>(null)
  const [saving, setSaving] = useState(false)

  const reload = useCallback(async () => {
    setLoading(true)
    try {
      const [records, stat] = await Promise.all([
        listSlowSql(datasourceId, 100),
        slowSqlStats(),
      ])
      setRows(records)
      setStats(stat)
    } catch (e: any) {
      message.error(e?.message || '加载慢 SQL 数据失败')
    } finally {
      setLoading(false)
    }
  }, [datasourceId, message])

  useEffect(() => {
    void reload()
  }, [reload])

  useEffect(() => {
    slowSqlCapabilities()
      .then((c) => { setCaps(c); setThresholdInput(c.thresholdMs) })
      .catch(() => setCaps(null))
    listSources()
      .then((list) => setSourceIds(list.map((s) => s.id)))
      .catch(() => setSourceIds([]))
  }, [])

  const saveThreshold = async () => {
    if (thresholdInput == null || !Number.isFinite(thresholdInput)) {
      message.warning('请输入有效的阈值（毫秒）')
      return
    }
    setSaving(true)
    try {
      const updated = await updateSlowSqlThreshold(Math.round(thresholdInput))
      message.success(`慢 SQL 阈值已调整为 ${updated.thresholdMs} ms`)
      setCaps((c) => (c ? { ...c, thresholdMs: updated.thresholdMs } : c))
      setThresholdInput(updated.thresholdMs)
      await reload()
    } catch (e: any) {
      message.error(e?.message || '阈值调整失败')
    } finally {
      setSaving(false)
    }
  }

  const recordColumns: TableColumnsType<SlowSqlRecord> = [
    {
      title: '时间',
      dataIndex: 'occurredAt',
      key: 'occurredAt',
      width: 160,
      render: (v: number) => (v ? new Date(v).toLocaleString() : '-'),
    },
    { title: '数据源', dataIndex: 'datasourceId', key: 'datasourceId', width: 140, ellipsis: true },
    {
      title: '入口',
      dataIndex: 'source',
      key: 'source',
      width: 110,
      render: (s: string) => (
        <Tag color={SOURCE_META[s]?.color || 'default'}>{SOURCE_META[s]?.label || s}</Tag>
      ),
    },
    { title: '操作人', dataIndex: 'operator', key: 'operator', width: 110, ellipsis: true },
    {
      title: '耗时',
      dataIndex: 'latencyMs',
      key: 'latencyMs',
      width: 100,
      sorter: (a, b) => a.latencyMs - b.latencyMs,
      render: (v: number) => <span style={{ fontWeight: 600 }}>{v} ms</span>,
    },
    { title: '阈值', dataIndex: 'thresholdMs', key: 'thresholdMs', width: 90, render: (v: number) => `${v} ms` },
    { title: '行数', dataIndex: 'rowCount', key: 'rowCount', width: 80 },
    {
      title: '结果',
      dataIndex: 'success',
      key: 'success',
      width: 80,
      render: (v: boolean) => (v ? <Tag color="green">成功</Tag> : <Tag color="red">失败</Tag>),
    },
    { title: 'SQL', dataIndex: 'sqlText', key: 'sqlText', ellipsis: true },
  ]

  const statColumns: TableColumnsType<SlowSqlStat> = [
    { title: '数据源', dataIndex: 'datasourceId', key: 'datasourceId' },
    { title: '慢 SQL 条数', dataIndex: 'count', key: 'count', width: 120 },
    {
      title: '平均耗时',
      dataIndex: 'avgLatencyMs',
      key: 'avgLatencyMs',
      width: 120,
      render: (v: number) => `${v} ms`,
    },
    {
      title: '最大耗时',
      dataIndex: 'maxLatencyMs',
      key: 'maxLatencyMs',
      width: 120,
      render: (v: number) => `${v} ms`,
    },
  ]

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Card size="small">
        <Space wrap size={12} align="center">
          <Typography.Text strong>慢 SQL 阈值</Typography.Text>
          {caps ? (
            <>
              <Tag color={caps.enabled ? 'green' : 'default'}>
                审计{caps.enabled ? '已开启' : '已关闭'}
              </Tag>
              <Tag>当前阈值 {caps.thresholdMs} ms</Tag>
              <InputNumber
                min={1}
                max={3600000}
                step={100}
                value={thresholdInput}
                onChange={(v) => setThresholdInput(v)}
                disabled={!caps.canConfigure}
                addonAfter="ms"
                style={{ width: 180 }}
              />
              <Button
                type="primary"
                icon={<SettingOutlined />}
                loading={saving}
                disabled={!caps.canConfigure}
                onClick={() => void saveThreshold()}
              >
                调整阈值
              </Button>
              {!caps.canConfigure && <Tag color="orange">无阈值配置权限</Tag>}
            </>
          ) : (
            <Typography.Text type="secondary">能力位读取失败（可稍后刷新重试）</Typography.Text>
          )}
        </Space>
        {caps && !caps.enabled && (
          <Alert
            type="warning"
            showIcon
            style={{ marginTop: 12 }}
            message="慢 SQL 审计已关闭（z.dms.slow-sql.enabled=false），记录不会被采集。"
          />
        )}
      </Card>

      <Row gutter={[16, 16]}>
        <Col xs={12} sm={8}>
          <Card><Statistic title="慢 SQL 总数" value={stats?.total ?? '-'} /></Card>
        </Col>
        <Col xs={12} sm={8}>
          <Card><Statistic title="平均耗时（ms）" value={stats?.avgLatencyMs ?? '-'} /></Card>
        </Col>
        <Col xs={12} sm={8}>
          <Card><Statistic title="最大耗时（ms）" value={stats?.maxLatencyMs ?? '-'} /></Card>
        </Col>
      </Row>

      <Card size="small" title="按数据源统计">
        <Table<SlowSqlStat>
          rowKey="datasourceId"
          size="small"
          columns={statColumns}
          dataSource={stats?.byDatasource ?? []}
          pagination={false}
          locale={{ emptyText: '暂无慢 SQL 统计' }}
        />
      </Card>

      <Card
        size="small"
        title="慢 SQL 记录"
        extra={
          <Space>
            <Select
              allowClear
              style={{ width: 200 }}
              placeholder="按数据源过滤"
              value={datasourceId}
              onChange={setDatasourceId}
              options={sourceIds.map((id) => ({ value: id, label: id }))}
            />
            <Button icon={<ReloadOutlined />} onClick={() => void reload()} loading={loading}>
              刷新
            </Button>
          </Space>
        }
      >
        <Table<SlowSqlRecord>
          rowKey="id"
          size="small"
          columns={recordColumns}
          dataSource={rows}
          loading={loading}
          pagination={{ pageSize: 20, showSizeChanger: true, showTotal: (t) => `共 ${t} 条慢 SQL` }}
          scroll={{ x: 1200 }}
        />
      </Card>
    </Space>
  )
}
