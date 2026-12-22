import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  Alert,
  App as AntdApp,
  Button,
  Card,
  Input,
  Modal,
  Select,
  Space,
  Table,
  Tabs,
  Tag,
  Typography,
} from 'antd'
import type { TableColumnsType } from 'antd'
import {
  CaretRightOutlined,
  DownloadOutlined,
  HistoryOutlined,
  PlusOutlined,
  UploadOutlined,
} from '@ant-design/icons'
import { useLocation } from 'react-router-dom'
import { ZCodeEditor } from '@yuku123/z-frontend-common/code'
import {
  consoleCapabilities,
  executeSql,
  importSql,
  listExplorerSources,
  listSqlHistory,
} from '../api'
import type {
  ConsoleCapabilities,
  ExplorerSource,
  SqlExecutionView,
  SqlHistoryRecord,
  SqlImportItem,
  SqlImportResult,
} from '../types'

interface QueryTab {
  key: string
  title: string
  sql: string
  result: SqlExecutionView | null
}

const HISTORY_BASE_COLUMNS: TableColumnsType<SqlHistoryRecord> = [
  {
    title: '时间',
    key: 'executedAt',
    width: 160,
    render: (_: unknown, r) => new Date(r.executedAt).toLocaleString(),
  },
  { title: '数据源', dataIndex: 'datasourceId', key: 'datasourceId', width: 140, ellipsis: true },
  { title: '操作人', dataIndex: 'operator', key: 'operator', width: 120, ellipsis: true },
  {
    title: '类型',
    dataIndex: 'statementKind',
    key: 'statementKind',
    width: 80,
    render: (k: string) => (k === 'WRITE' ? <Tag color="orange">写</Tag> : <Tag color="blue">读</Tag>),
  },
  { title: '语句', dataIndex: 'sqlText', key: 'sqlText', ellipsis: true },
  {
    title: '结果',
    key: 'success',
    width: 90,
    render: (_: unknown, r) => (r.success ? <Tag color="green">成功</Tag> : <Tag color="red">失败</Tag>),
  },
  { title: '耗时', key: 'latency', width: 90, render: (_: unknown, r) => (r.latencyMs != null ? `${r.latencyMs} ms` : '-') },
]

const IMPORT_COLUMNS: TableColumnsType<SqlImportItem> = [
  { title: '#', dataIndex: 'index', key: 'index', width: 50 },
  {
    title: '类型',
    dataIndex: 'statementKind',
    key: 'statementKind',
    width: 70,
    render: (k: string) => (k === 'WRITE' ? <Tag color="orange">写</Tag> : <Tag color="blue">读</Tag>),
  },
  { title: '语句摘要', dataIndex: 'digest', key: 'digest', ellipsis: true },
  {
    title: '结果',
    key: 'result',
    width: 130,
    render: (_: unknown, r) => (r.hasResultSet ? `${r.rowCount} 行` : `影响 ${r.updateCount} 行`),
  },
  { title: '耗时', key: 'latency', width: 90, render: (_: unknown, r) => `${r.latencyMs} ms` },
]

function csvCell(v: string | null): string {
  if (v === null) return ''
  if (/[",\r\n]/.test(v)) return `"${v.replace(/"/g, '""')}"`
  return v
}

function downloadText(filename: string, text: string, mime: string) {
  const blob = new Blob([text], { type: mime })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

/**
 * SQL 控制台：多标签查询 / 真执行 / 结果导出 / 脚本导入 / 执行历史。
 *
 * 服务端护栏：单语句校验（导入按顶层分号拆分并逐条校验）/ 写开关 + DMS_SQL_WRITE /
 * 超时 / 行数上限 / 长度上限；每次执行与导入都进执行历史与使用流水。
 */
export default function SqlConsolePage() {
  const { message } = AntdApp.useApp()
  const location = useLocation()
  const initialNav = (location.state as { sourceId?: string; sql?: string } | null) || null
  const [sources, setSources] = useState<ExplorerSource[]>([])
  const [sourceId, setSourceId] = useState<string | null>(initialNav?.sourceId ?? null)
  const [caps, setCaps] = useState<ConsoleCapabilities | null>(null)
  const [tabs, setTabs] = useState<QueryTab[]>(() => [{
    key: 'tab-1',
    title: '查询 1',
    sql: initialNav?.sql || 'SELECT 1',
    result: null,
  }])
  const [activeKey, setActiveKey] = useState('tab-1')
  const [running, setRunning] = useState(false)
  const [history, setHistory] = useState<SqlHistoryRecord[]>([])
  const [historyOpen, setHistoryOpen] = useState(false)

  const [importOpen, setImportOpen] = useState(false)
  const [importText, setImportText] = useState('')
  const [importing, setImporting] = useState(false)
  const [importResult, setImportResult] = useState<SqlImportResult | null>(null)

  useEffect(() => {
    listExplorerSources()
      .then((list) => {
        setSources(list)
        if (list.length > 0) {
          setSourceId((cur) => cur ?? initialNav?.sourceId ?? list[0].id)
        }
      })
      .catch((e: any) => message.error(e?.message || '加载数据源失败'))
    consoleCapabilities().then(setCaps).catch(() => setCaps(null))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const reloadHistory = useCallback(() => {
    listSqlHistory(undefined, 50)
      .then(setHistory)
      .catch(() => setHistory([]))
  }, [])

  useEffect(() => {
    if (historyOpen) reloadHistory()
  }, [historyOpen, reloadHistory])

  const activeTab = useMemo(
    () => tabs.find((t) => t.key === activeKey) ?? tabs[0],
    [tabs, activeKey],
  )
  const result = activeTab?.result ?? null

  const updateSql = (tabKey: string, sql: string) => {
    setTabs((list) => list.map((t) => (t.key === tabKey ? { ...t, sql } : t)))
  }

  const addTab = () => {
    const key = `tab-${Date.now()}`
    setTabs((list) => [...list, { key, title: `查询 ${list.length + 1}`, sql: 'SELECT 1', result: null }])
    setActiveKey(key)
  }

  const removeTab = (targetKey: string) => {
    if (tabs.length <= 1) return
    const idx = tabs.findIndex((t) => t.key === targetKey)
    const next = tabs.filter((t) => t.key !== targetKey)
    setTabs(next)
    if (activeKey === targetKey) {
      const fallback = next[Math.min(idx, next.length - 1)]
      setActiveKey(fallback.key)
    }
  }

  const run = async () => {
    if (!sourceId) {
      message.warning('先选择数据源')
      return
    }
    if (!activeTab) return
    const text = activeTab.sql.trim()
    if (!text) {
      message.warning('SQL 不能为空')
      return
    }
    const tabKey = activeTab.key
    setRunning(true)
    setTabs((list) => list.map((t) => (t.key === tabKey ? { ...t, result: null } : t)))
    try {
      const view = await executeSql(sourceId, text)
      setTabs((list) => list.map((t) => (t.key === tabKey ? { ...t, result: view } : t)))
    } catch (e: any) {
      message.error(e?.message || '执行失败')
    } finally {
      setRunning(false)
    }
  }

  const loadHistorySql = (r: SqlHistoryRecord) => {
    if (!activeTab) return
    updateSql(activeTab.key, r.sqlText)
    if (r.datasourceId && sources.some((s) => s.id === r.datasourceId)) {
      setSourceId(r.datasourceId)
    }
    message.success('已载入当前编辑器')
  }

  const canImport = !!caps?.writeEnabled && caps?.canWrite !== false

  const handleImport = async () => {
    if (!sourceId) {
      message.warning('先选择数据源')
      return
    }
    if (!importText.trim()) {
      message.warning('SQL 脚本不能为空')
      return
    }
    setImporting(true)
    try {
      const res = await importSql(sourceId, importText)
      setImportResult(res)
      message.success(`导入完成：共 ${res.total} 条，成功 ${res.succeeded} 条`)
      setImportOpen(false)
      if (historyOpen) reloadHistory()
    } catch (e: any) {
      message.error(e?.message || '导入失败')
      if (historyOpen) reloadHistory()
    } finally {
      setImporting(false)
    }
  }

  const handleReadFile = (file: File | undefined) => {
    if (!file) return
    file.text().then(setImportText).catch(() => message.error('读取文件失败'))
  }

  const exportResult = (fmt: 'csv' | 'json') => {
    if (!result || !result.hasResultSet) return
    if (fmt === 'json') {
      const objects = result.rows.map((row) => {
        const o: Record<string, string | null> = {}
        result.columns.forEach((c, i) => { o[c] = row[i] ?? null })
        return o
      })
      downloadText('result.json', JSON.stringify(objects, null, 2), 'application/json;charset=utf-8')
    } else {
      const lines = [
        result.columns.map(csvCell).join(','),
        ...result.rows.map((row) => result.columns.map((_, i) => csvCell(row[i] ?? null)).join(',')),
      ]
      downloadText('result.csv', lines.join('\r\n'), 'text/csv;charset=utf-8')
    }
  }

  const resultColumns: TableColumnsType<string[]> = useMemo(
    () =>
      (result?.columns ?? []).map((c) => ({
        title: c,
        key: c,
        dataIndex: c,
        ellipsis: true,
        render: (_: unknown, row: string[]) => {
          const v = row[result!.columns.indexOf(c)]
          return v == null ? <span style={{ color: '#bbb' }}>NULL</span> : v
        },
      })),
    [result],
  )

  const historyColumns: TableColumnsType<SqlHistoryRecord> = useMemo(
    () => [
      ...HISTORY_BASE_COLUMNS,
      {
        title: '操作',
        key: 'actions',
        width: 80,
        render: (_: unknown, r) => (
          <Button size="small" type="link" onClick={() => loadHistorySql(r)}>载入</Button>
        ),
      },
    ],
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [sources, activeTab],
  )

  return (
    <Space direction="vertical" style={{ width: '100%' }} size={16}>
      <Card size="small">
        <Space direction="vertical" style={{ width: '100%' }} size={12}>
          <Space wrap>
            <span>数据源</span>
            <Select
              style={{ minWidth: 220 }}
              value={sourceId ?? undefined}
              onChange={setSourceId}
              options={sources.map((s) => ({ value: s.id, label: `${s.name} (${s.id})` }))}
              placeholder="选择数据源"
            />
            {caps && (
              <>
                <Tag color={caps.writeEnabled ? 'green' : 'default'}>
                  写执行{caps.writeEnabled ? '已开启' : '关闭'}
                </Tag>
                {caps.canWrite === false && (
                  <Tag color="orange">无写权限</Tag>
                )}
                <Tag>行数上限 {caps.maxRows}</Tag>
                <Tag>超时 {caps.timeoutSeconds}s</Tag>
                <Tag>长度上限 {caps.maxSqlLength}</Tag>
              </>
            )}
          </Space>
          {caps && !caps.writeEnabled && (
            <Alert
              type="info"
              showIcon
              message="只读模式"
              description="服务端未开启写执行（z.dms.console.write-enabled=false），仅允许 SELECT / SHOW / DESC / EXPLAIN / WITH 查询。"
            />
          )}
          {caps && caps.writeEnabled && caps.canWrite === false && (
            <Alert
              type="warning"
              showIcon
              message="当前账号没有写权限"
              description="服务端已开启写执行，但当前账号未持有 DMS_SQL_WRITE 权限点，写语句与脚本导入会被拒绝。"
            />
          )}
          <Tabs
            type="editable-card"
            size="small"
            activeKey={activeKey}
            onChange={setActiveKey}
            onEdit={(targetKey, action) => {
              if (action === 'add') {
                addTab()
              } else if (typeof targetKey === 'string') {
                removeTab(targetKey)
              }
            }}
            addIcon={<PlusOutlined />}
            items={tabs.map((t) => ({
              key: t.key,
              label: t.title,
              children: (
                <ZCodeEditor
                  value={t.sql}
                  onChange={(v) => updateSql(t.key, v)}
                  language="sql"
                  height={220}
                  placeholder="输入一条 SQL（单语句；查询无需权限说明，写语句需要服务端开关 + 写权限点）"
                />
              ),
            }))}
          />
          <Space wrap>
            <Button type="primary" icon={<CaretRightOutlined />} loading={running} onClick={run}>
              执行
            </Button>
            <Button
              icon={<UploadOutlined />}
              disabled={!canImport}
              title={!canImport ? '需要服务端写执行开关 + DMS_SQL_WRITE 权限点' : undefined}
              onClick={() => setImportOpen(true)}
            >
              导入 SQL 脚本
            </Button>
            <Button
              icon={<HistoryOutlined />}
              onClick={() => setHistoryOpen((v) => !v)}
            >
              执行历史{historyOpen ? '（收起）' : ''}
            </Button>
            <Typography.Text type="secondary">
              执行留痕：使用流水 + 执行历史（原文与结论）
            </Typography.Text>
          </Space>
        </Space>
      </Card>

      {importResult && (
        <Card
          size="small"
          title={`脚本导入 · 共 ${importResult.total} 条 · 成功 ${importResult.succeeded} 条 · 影响 ${importResult.totalUpdateCount} 行 · ${importResult.totalLatencyMs} ms`}
          extra={<Button size="small" onClick={() => setImportResult(null)}>关闭</Button>}
        >
          <Table
            size="small"
            rowKey="index"
            columns={IMPORT_COLUMNS}
            dataSource={importResult.results}
            pagination={{ pageSize: 10, size: 'small', hideOnSinglePage: true, showSizeChanger: true}}
            locale={{ emptyText: '没有语句结果' }}
          />
        </Card>
      )}

      {result && (
        <Card
          size="small"
          title={`执行结果 · ${result.statementKind === 'WRITE' ? '写' : '读'} · ${result.latencyMs} ms`}
          extra={result.hasResultSet && (
            <Space>
              <Button size="small" icon={<DownloadOutlined />} onClick={() => exportResult('csv')}>导出 CSV</Button>
              <Button size="small" icon={<DownloadOutlined />} onClick={() => exportResult('json')}>导出 JSON</Button>
            </Space>
          )}
        >
          {result.hasResultSet ? (
            <>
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
                columns={resultColumns}
                dataSource={result.rows}
                rowKey={(_, i) => String(i)}
                pagination={{ pageSize: 50, size: 'small', hideOnSinglePage: true, showSizeChanger: true}}
                scroll={{ x: 'max-content', y: 380 }}
                locale={{ emptyText: '查询成功，0 行' }}
              />
            </>
          ) : (
            <Alert
              type="success"
              showIcon
              message={`执行成功：影响 ${result.updateCount} 行（${result.latencyMs} ms）`}
            />
          )}
        </Card>
      )}

      {historyOpen && (
        <Card size="small" title="执行历史（最近 50 条）" extra={<Button size="small" onClick={reloadHistory}>刷新</Button>}>
          <Table
            size="small"
            rowKey="id"
            columns={historyColumns}
            dataSource={history}
            pagination={{ pageSize: 10, size: 'small', hideOnSinglePage: true, showSizeChanger: true}}
            expandable={{
              expandedRowRender: (r) => (
                <div>
                  <pre style={{ margin: 0, whiteSpace: 'pre-wrap', fontFamily: 'monospace' }}>{r.sqlText}</pre>
                  {r.errorMessage && <Typography.Text type="danger">错误：{r.errorMessage}</Typography.Text>}
                </div>
              ),
              rowExpandable: () => true,
            }}
            locale={{ emptyText: '还没有执行记录' }}
          />
        </Card>
      )}

      <Modal
        open={importOpen}
        width={680}
        title="导入 SQL 脚本"
        onCancel={() => setImportOpen(false)}
        onOk={() => void handleImport()}
        okText={`执行导入${caps?.maxImportStatements ? `（最多 ${caps.maxImportStatements} 条）` : ''}`}
        cancelText="取消"
        confirmLoading={importing}
      >
        <Space direction="vertical" style={{ width: '100%' }} size={8}>
          <Alert
            type="warning"
            showIcon
            message="脚本会按顶层分号拆分为多条语句顺序执行；任一条失败即停止并回报名次。"
          />
          <input
            type="file"
            accept=".sql,.txt"
            onChange={(e) => {
              handleReadFile(e.target.files?.[0])
              e.target.value = ''
            }}
          />
          <Input.TextArea
            rows={12}
            value={importText}
            onChange={(e) => setImportText(e.target.value)}
            placeholder="粘贴或选择 .sql 文件（例如建表 / 批量 INSERT / UPDATE 脚本）"
            style={{ fontFamily: 'monospace' }}
          />
        </Space>
      </Modal>
    </Space>
  )
}
