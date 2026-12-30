import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Alert,
  App as AntdApp,
  Button,
  Card,
  Select,
  Space,
  Table,
  Tag,
  Typography,
} from 'antd'
import type { TableColumnsType } from 'antd'
import { CaretRightOutlined, EyeInvisibleOutlined } from '@ant-design/icons'
import { ZCodeEditor } from '@yuku123/z-frontend-common/code'
import { maskedQueryCapabilities, maskedQuerySources, runMaskedQuery } from '../api'
import type {
  ExplorerSource,
  MaskedQueryCapabilities,
  MaskedQueryResult,
} from '../types'

/**
 * 数据脱敏查询台：只读查询 + 敏感识别 + 脱敏展示。
 *
 * 服务端护栏：只放行 SELECT / SHOW / DESC / EXPLAIN / WITH（只读闸），
 * 结果逐格经 z-security-sense-core 识别 + z-security-mask-core 脱敏后再返回，
 * **敏感原文不会下发到浏览器**；命中的格子带 `*` 标记。
 */
export default function MaskedQueryPage() {
  const { message } = AntdApp.useApp()
  const [sources, setSources] = useState<ExplorerSource[]>([])
  const [sourceId, setSourceId] = useState<string | null>(null)
  const [caps, setCaps] = useState<MaskedQueryCapabilities | null>(null)
  const [sql, setSql] = useState('SELECT 1')
  const [running, setRunning] = useState(false)
  const [result, setResult] = useState<MaskedQueryResult | null>(null)

  useEffect(() => {
    maskedQuerySources()
      .then((list) => {
        setSources(list)
        if (list.length > 0) setSourceId((cur) => cur ?? list[0].id)
      })
      .catch((e: any) => message.error(e?.message || '加载数据源失败'))
    maskedQueryCapabilities().then(setCaps).catch(() => setCaps(null))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const run = useCallback(async () => {
    if (!sourceId) {
      message.warning('先选择数据源')
      return
    }
    const text = sql.trim()
    if (!text) {
      message.warning('SQL 不能为空')
      return
    }
    setRunning(true)
    setResult(null)
    try {
      setResult(await runMaskedQuery(sourceId, text))
    } catch (e: any) {
      message.error(e?.message || '脱敏查询失败')
    } finally {
      setRunning(false)
    }
  }, [sourceId, sql, message])

  const categories = useMemo(() => {
    if (!result) return []
    return Object.entries(result.categoryCounts || {}).map(([name, count]) => (
      <Tag key={name} color="purple">{name} × {count}</Tag>
    ))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [result])

  const columns: TableColumnsType<string[]> = useMemo(
    () =>
      (result?.columns ?? []).map((c, colIdx) => ({
        title: c,
        key: `${c}-${colIdx}`,
        ellipsis: true,
        render: (_: unknown, row: string[], rowIdx: number) => {
          const v = row[colIdx]
          const masked = !!result?.maskedFlags?.[rowIdx]?.[colIdx]
          if (v == null) return <span style={{ color: '#bbb' }}>NULL</span>
          return (
            <Space size={4}>
              {masked && <Tag color="purple">脱敏</Tag>}
              <span>{v}</span>
            </Space>
          )
        },
      })),
    [result],
  )

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Card size="small">
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          <Space wrap>
            <span>数据源</span>
            <Select
              style={{ minWidth: 220 }}
              value={sourceId ?? undefined}
              onChange={setSourceId}
              options={sources.map((s) => ({ value: s.id, label: `${s.name} (${s.id})` }))}
              placeholder="选择数据源"
            />
            <Tag color="green">只读查询</Tag>
            {caps && (
              <>
                <Tag>行数上限 {caps.maxRows}</Tag>
                <Tag>超时 {caps.timeoutSeconds}s</Tag>
                <Tag>长度上限 {caps.maxSqlLength}</Tag>
              </>
            )}
            {result && (
              <Tag color="purple">
                命中 {result.hitCount} 处 · 脱敏 {result.maskedCellCount} 格
                {result.maxLevel ? ` · 最高 ${result.maxLevel}` : ''}
              </Tag>
            )}
          </Space>
          <Alert
            type="info"
            showIcon
            message="脱敏查询台只放行只读语句（SELECT / SHOW / DESC / EXPLAIN / WITH）；结果逐格脱敏后返回，敏感原文不会下发到浏览器。写语句请走「SQL 审批工单」。"
          />
          {result && categories.length > 0 && (
            <Space wrap size={4}>
              <Typography.Text type="secondary">识别类别：</Typography.Text>
              {categories}
            </Space>
          )}
          <ZCodeEditor
            value={sql}
            onChange={setSql}
            language="sql"
            height={200}
            placeholder="输入一条只读查询 SQL"
          />
          <Space wrap>
            <Button type="primary" icon={<CaretRightOutlined />} loading={running} onClick={() => void run()}>
              执行脱敏查询
            </Button>
            <Typography.Text type="secondary">
              <EyeInvisibleOutlined /> 每次查询都进使用流水；慢查询自动进慢 SQL 审计。
            </Typography.Text>
          </Space>
        </Space>
      </Card>

      {result && (
        <Card
          size="small"
          title={`脱敏结果 · ${result.rowCount} 行 · ${result.latencyMs} ms${result.masked ? ' · 已脱敏' : ''}`}
        >
          {result.truncated && (
            <Alert
              type="warning"
              showIcon
              style={{ marginBottom: 12 }}
              message={`结果超过上限已截断（显示 ${result.rows.length} 行）`}
            />
          )}
          <Table
            size="small"
            columns={columns}
            dataSource={result.rows}
            rowKey={(_, i) => String(i)}
            pagination={{ pageSize: 50, size: 'small', hideOnSinglePage: true, showSizeChanger: true }}
            scroll={{ x: 'max-content', y: 380 }}
            locale={{ emptyText: '查询成功，0 行' }}
          />
        </Card>
      )}
    </Space>
  )
}
