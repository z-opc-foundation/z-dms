import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  App as AntdApp,
  Button,
  Card,
  Checkbox,
  Dropdown,
  Empty,
  Form,
  Input,
  Modal,
  Pagination,
  Popconfirm,
  Segmented,
  Select,
  Space,
  Spin,
  Table,
  Tabs,
  Typography,
} from 'antd'
import type { TableColumnsType } from 'antd'
import {
  CodeOutlined,
  DeleteOutlined,
  DownloadOutlined,
  EditOutlined,
  PlusOutlined,
  ReloadOutlined,
  SearchOutlined,
} from '@ant-design/icons'
import { useNavigate } from 'react-router-dom'
import {
  deleteRow,
  explorerCapabilities,
  exportTable,
  insertRow,
  listExplorerSources,
  listSchemas,
  listTables,
  tableDetail,
  tableRows,
  updateRow,
} from '../api'
import type {
  ColumnMeta,
  ExplorerCapabilities,
  ExplorerSource,
  IndexMeta,
  RowMutation,
  SchemaNode,
  TableDetail,
  TableFilter,
  TableQuery,
} from '../types'

const PAGE_SIZES = [20, 50, 100, 200]

const FILTER_OPS: { value: TableFilter['op']; label: string }[] = [
  { value: 'EQ', label: '=' },
  { value: 'NE', label: '≠' },
  { value: 'LIKE', label: '包含' },
  { value: 'GT', label: '>' },
  { value: 'GE', label: '≥' },
  { value: 'LT', label: '<' },
  { value: 'LE', label: '≤' },
  { value: 'IS_NULL', label: '为空' },
  { value: 'IS_NOT_NULL', label: '不为空' },
]

/**
 * 数据浏览页：选库 → 搜索 / 选表 → 看数据 / 结构 / 行编辑 / 导出。
 *
 * 后端按端点闸权限：结构 DMS_SCHEMA_VIEW、数据与导出 DMS_DATA_VIEW；
 * 行编辑额外要求服务端写开关 + DMS_SQL_WRITE。
 */
export default function BrowserPage() {
  const { message } = AntdApp.useApp()
  const navigate = useNavigate()
  const [sources, setSources] = useState<ExplorerSource[]>([])
  const [sourceId, setSourceId] = useState<string | null>(null)
  const [schemas, setSchemas] = useState<SchemaNode[]>([])
  const [schema, setSchema] = useState<string | null>(null)
  const [kind, setKind] = useState<string>('TABLE')
  const [tables, setTables] = useState<SchemaNode[]>([])
  const [tableKeyword, setTableKeyword] = useState('')
  const [table, setTable] = useState<string | null>(null)
  const [loadingTrees, setLoadingTrees] = useState(false)
  const [caps, setCaps] = useState<ExplorerCapabilities | null>(null)

  const [page, setPage] = useState<TableQuery>({
    schema: '', table: '', page: 1, size: 50, countTotal: true,
  })
  const [pageData, setPageData] = useState<Awaited<ReturnType<typeof tableRows>> | null>(null)
  const [rowsLoading, setRowsLoading] = useState(false)
  const [exporting, setExporting] = useState<string | null>(null)
  const [filterColumn, setFilterColumn] = useState<string | undefined>()
  const [filterOp, setFilterOp] = useState<TableFilter['op']>('EQ')
  const [filterValue, setFilterValue] = useState('')
  const [detail, setDetail] = useState<TableDetail | null>(null)

  const [editOpen, setEditOpen] = useState(false)
  const [editMode, setEditMode] = useState<'insert' | 'update'>('insert')
  const [editForm] = Form.useForm()
  const [editKey, setEditKey] = useState<Record<string, string | null>>({})
  const [nullFlags, setNullFlags] = useState<Record<string, boolean>>({})
  const [savingRow, setSavingRow] = useState(false)

  useEffect(() => {
    listExplorerSources()
      .then((list) => {
        setSources(list)
        if (list.length > 0) setSourceId((cur) => cur ?? list[0].id)
      })
      .catch((e: any) => message.error(e?.message || '加载数据源失败'))
    explorerCapabilities().then(setCaps).catch(() => setCaps(null))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const reloadSchemas = useCallback(async (sid: string) => {
    setLoadingTrees(true)
    try {
      const list = await listSchemas(sid)
      setSchemas(list)
      setSchema(list.length > 0 ? list[0].name : '')
    } catch (e: any) {
      message.error(e?.message || '加载库清单失败')
      setSchemas([])
      setSchema('')
    } finally {
      setLoadingTrees(false)
    }
  }, [message])

  const reloadTables = useCallback(async (sid: string, sch: string | null, k: string) => {
    if (sch === null) {
      setTables([])
      return
    }
    setLoadingTrees(true)
    try {
      setTables(await listTables(sid, sch, k === 'ALL' ? undefined : k))
    } catch (e: any) {
      message.error(e?.message || '加载表清单失败')
      setTables([])
    } finally {
      setLoadingTrees(false)
    }
  }, [message])

  useEffect(() => {
    if (sourceId) void reloadSchemas(sourceId)
  }, [sourceId, reloadSchemas])

  useEffect(() => {
    if (sourceId) void reloadTables(sourceId, schema, kind)
  }, [sourceId, schema, kind, reloadTables])

  const loadRows = useCallback(async (q: TableQuery) => {
    if (!sourceId || !q.table) return
    setRowsLoading(true)
    try {
      setPageData(await tableRows(sourceId, q))
    } catch (e: any) {
      message.error(e?.message || '读表数据失败')
      setPageData(null)
    } finally {
      setRowsLoading(false)
    }
  }, [sourceId, message])

  useEffect(() => {
    if (sourceId && table && schema !== null) {
      const q: TableQuery = { schema, table, page: 1, size: 50, countTotal: true }
      setPage(q)
      setDetail(null)
      void loadRows(q)
      tableDetail(sourceId, schema, table).then(setDetail).catch(() => setDetail(null))
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sourceId, table, schema])

  const currentColumns = useMemo(() => detail?.columns ?? [], [detail])
  const pkColumns = useMemo(() => currentColumns.filter((c) => c.primaryKey), [currentColumns])
  const canEditStructure = !!caps?.canWrite && !!detail && detail.kind !== 'VIEW' && pkColumns.length > 0
  const filteredTables = useMemo(() => {
    const kw = tableKeyword.trim().toLowerCase()
    return kw ? tables.filter((t) => t.name.toLowerCase().includes(kw)) : tables
  }, [tables, tableKeyword])

  const applyFilter = () => {
    if (!sourceId || !table || schema === null) return
    const filters: TableFilter[] = []
    if (filterColumn && (filterOp === 'IS_NULL' || filterOp === 'IS_NOT_NULL' || filterValue !== '')) {
      filters.push({ column: filterColumn, op: filterOp, value: filterValue === '' ? undefined : filterValue })
    }
    const q: TableQuery = { schema, table, page: 1, size: page.size, filters, countTotal: true }
    setPage(q)
    void loadRows(q)
  }

  const clearFilter = () => {
    setFilterColumn(undefined)
    setFilterOp('EQ')
    setFilterValue('')
    if (!sourceId || !table || schema === null) return
    const q: TableQuery = { schema, table, page: 1, size: page.size, countTotal: true }
    setPage(q)
    void loadRows(q)
  }

  const gotoPage = (n: number, size: number) => {
    if (!sourceId || !table || schema === null) return
    const q: TableQuery = { ...page, schema, table, page: n, size }
    setPage(q)
    void loadRows(q)
  }

  const sortBy = (col: string) => {
    if (!sourceId || !table || schema === null) return
    const next: TableQuery = {
      ...page, schema, table,
      sortColumn: col,
      sortOrder: page.sortColumn === col && page.sortOrder === 'ASC' ? 'DESC' : 'ASC',
    }
    setPage(next)
    void loadRows(next)
  }

  const handleExport = async (fmt: 'csv' | 'json' | 'sql') => {
    if (!sourceId || !table || schema === null) return
    setExporting(fmt)
    try {
      const blob = await exportTable(sourceId, { ...page, schema, table }, fmt)
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `${table}.${fmt}`
      document.body.appendChild(a)
      a.click()
      a.remove()
      URL.revokeObjectURL(url)
      message.success(`已导出 ${table}.${fmt}`)
    } catch (e: any) {
      message.error(e?.message || '导出失败')
    } finally {
      setExporting(null)
    }
  }

  const cellValue = (row: string[], name: string): string | null => {
    const idx = (pageData?.columns ?? []).findIndex((c) => c.toLowerCase() === name.toLowerCase())
    return idx >= 0 ? row[idx] : null
  }

  const openInsert = () => {
    setEditMode('insert')
    setEditKey({})
    setNullFlags({})
    editForm.resetFields()
    editForm.setFieldsValue({ values: {} })
    setEditOpen(true)
  }

  const openUpdate = (row: string[]) => {
    setEditMode('update')
    const key: Record<string, string | null> = {}
    const values: Record<string, string> = {}
    const flags: Record<string, boolean> = {}
    currentColumns.forEach((c) => {
      const v = cellValue(row, c.name)
      if (c.primaryKey) {
        key[c.name] = v
      } else if (v === null) {
        flags[c.name] = true
        values[c.name] = ''
      } else {
        values[c.name] = v
      }
    })
    setEditKey(key)
    setNullFlags(flags)
    editForm.resetFields()
    editForm.setFieldsValue({ values })
    setEditOpen(true)
  }

  const handleSaveRow = async () => {
    try {
      await editForm.validateFields()
    } catch {
      return
    }
    if (!sourceId || !table || schema === null) return
    const vals = editForm.getFieldsValue().values || {}
    const mutation: RowMutation = { schema, table }
    if (editMode === 'insert') {
      const out: Record<string, string | null> = {}
      currentColumns.forEach((c) => {
        if (c.autoIncrement) return
        if (nullFlags[c.name]) {
          out[c.name] = null
          return
        }
        const raw = vals[c.name]
        if (raw !== undefined && raw !== null && String(raw) !== '') {
          out[c.name] = String(raw)
        }
      })
      mutation.values = out
    } else {
      const out: Record<string, string | null> = {}
      currentColumns.filter((c) => !c.primaryKey).forEach((c) => {
        if (nullFlags[c.name]) {
          out[c.name] = null
          return
        }
        const raw = vals[c.name]
        out[c.name] = raw === undefined || raw === null ? '' : String(raw)
      })
      mutation.key = editKey
      mutation.values = out
    }
    setSavingRow(true)
    try {
      const res = editMode === 'insert'
        ? await insertRow(sourceId, mutation)
        : await updateRow(sourceId, mutation)
      message.success(`${editMode === 'insert' ? '已新增' : '已修改'}（影响 ${res.affected} 行）`)
      setEditOpen(false)
      void loadRows(page)
    } catch (e: any) {
      message.error(e?.message || '保存失败')
    } finally {
      setSavingRow(false)
    }
  }

  const handleDeleteRow = async (row: string[]) => {
    if (!sourceId || !table || schema === null) return
    const key: Record<string, string | null> = {}
    pkColumns.forEach((c) => {
      key[c.name] = cellValue(row, c.name)
    })
    try {
      const res = await deleteRow(sourceId, { schema, table, key })
      message.success(`已删除（影响 ${res.affected} 行）`)
      void loadRows(page)
    } catch (e: any) {
      message.error(e?.message || '删除失败')
    }
  }

  const dataColumns: TableColumnsType<string[]> = useMemo(() => {
    const cols: TableColumnsType<string[]> = (pageData?.columns ?? []).map((c) => ({
      title: (
        <a onClick={() => sortBy(c)} title="点击按该列排序">
          {c}
          {page.sortColumn === c ? (page.sortOrder === 'ASC' ? ' ↑' : ' ↓') : ''}
        </a>
      ),
      dataIndex: c,
      key: c,
      ellipsis: true,
      render: (_: unknown, row: string[]) => {
        const v = row[pageData!.columns.indexOf(c)]
        return v == null ? <span style={{ color: '#bbb' }}>NULL</span> : v
      },
    }))
    if (canEditStructure) {
      cols.push({
        title: '操作',
        key: '__actions',
        fixed: 'right',
        width: 130,
        render: (_: unknown, row: string[]) => (
          <Space size={4}>
            <Button size="small" type="link" icon={<EditOutlined />} onClick={() => openUpdate(row)}>
              编辑
            </Button>
            <Popconfirm
              title="确认删除这一行？"
              okText="删除"
              cancelText="取消"
              onConfirm={() => void handleDeleteRow(row)}
            >
              <Button size="small" type="link" danger icon={<DeleteOutlined />}>删除</Button>
            </Popconfirm>
          </Space>
        ),
      })
    }
    return cols
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pageData, page.sortColumn, page.sortOrder, canEditStructure])

  const columnRows: TableColumnsType<ColumnMeta> = useMemo(
    () => [
      { title: '字段', dataIndex: 'name', key: 'name' },
      { title: '类型', key: 'type', render: (_: unknown, c) => `${c.typeName}${c.precision > 0 ? `(${c.precision}${c.scale > 0 ? `,${c.scale}` : ''})` : ''}` },
      { title: '可空', key: 'nullable', render: (_: unknown, c) => (c.nullable ? 'YES' : 'NO') },
      { title: '键', key: 'pk', render: (_: unknown, c) => (c.primaryKey ? 'PK' : c.autoIncrement ? 'AI' : '') },
      { title: '默认值', dataIndex: 'defaultValue', key: 'defaultValue' },
      { title: '备注', dataIndex: 'remark', key: 'remark', ellipsis: true },
    ],
    [],
  )

  const indexRows: TableColumnsType<IndexMeta> = useMemo(
    () => [
      { title: '索引名', dataIndex: 'name', key: 'name' },
      { title: '列', dataIndex: 'columns', key: 'columns' },
      { title: '唯一', key: 'nonUnique', render: (_: unknown, i) => (i.nonUnique ? 'NO' : 'YES') },
    ],
    [],
  )

  return (
    <Space direction="vertical" style={{ width: '100%' }} size={16}>
      <Card size="small">
        <Space wrap>
          <span>数据源</span>
          <Select
            style={{ minWidth: 220 }}
            value={sourceId ?? undefined}
            onChange={(v) => { setSourceId(v); setTable(null); setPageData(null); setDetail(null) }}
            options={sources.map((s) => ({ value: s.id, label: `${s.name} (${s.id})` }))}
            placeholder="选择数据源"
          />
          <span>库</span>
          <Select
            style={{ minWidth: 180 }}
            value={schema ?? undefined}
            onChange={(v) => { setSchema(v); setTable(null) }}
            options={schemas.length > 0
              ? schemas.map((s) => ({ value: s.name, label: s.name }))
              : [{ value: '', label: '(默认库)' }]}
            placeholder="选择库"
            notFoundContent={loadingTrees ? <Spin size="small" /> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />}
          />
          <Segmented
            value={kind}
            onChange={(v) => setKind(v as string)}
            options={[
              { value: 'TABLE', label: '表' },
              { value: 'VIEW', label: '视图' },
              { value: 'ALL', label: '全部' },
            ]}
          />
        </Space>
      </Card>

      <Card
        size="small"
        title={table ? `${schema ? `${schema}.` : ''}${table}` : '选择一张表'}
        extra={
          table && (
            <Button
              icon={<ReloadOutlined />}
              size="small"
              onClick={() => pageData && void loadRows({ ...page, schema: schema ?? '', table })}
            >
              刷新
            </Button>
          )
        }
      >
        <Space direction="vertical" style={{ width: '100%' }} size={8}>
          <Input
            allowClear
            prefix={<SearchOutlined />}
            placeholder="搜索表名"
            style={{ maxWidth: 320 }}
            value={tableKeyword}
            onChange={(e) => setTableKeyword(e.target.value)}
          />
          <Table
            size="small"
            rowKey="name"
            loading={loadingTrees}
            columns={[
              { title: '名称', dataIndex: 'name', key: 'name' },
              { title: '类型', dataIndex: 'kind', key: 'kind', width: 80 },
              { title: '备注', dataIndex: 'remark', key: 'remark', ellipsis: true },
            ]}
            dataSource={filteredTables}
            pagination={{ pageSize: 15, size: 'small', hideOnSinglePage: true, showSizeChanger: true}}
            rowClassName={(r) => (r.name === table ? 'ant-table-row-selected' : '')}
            onRow={(r) => ({ onClick: () => setTable(r.name), style: { cursor: 'pointer' } })}
            locale={{ emptyText: '该库下没有表' }}
            scroll={{ y: 240 }}
          />
        </Space>
      </Card>

      {table && schema !== null && sourceId && (
        <Card size="small">
          <Tabs
            tabBarExtraContent={
              <Space>
                {caps?.canWrite && (
                  <Button
                    size="small"
                    icon={<PlusOutlined />}
                    disabled={!canEditStructure}
                    title={pkColumns.length === 0 ? '该表无主键，暂不支持行编辑' : undefined}
                    onClick={openInsert}
                  >
                    新增
                  </Button>
                )}
                <Dropdown
                  disabled={!!exporting}
                  menu={{
                    items: [
                      { key: 'csv', label: '导出 CSV' },
                      { key: 'json', label: '导出 JSON' },
                      { key: 'sql', label: '导出 SQL（INSERT）' },
                    ],
                    onClick: ({ key }) => void handleExport(key as 'csv' | 'json' | 'sql'),
                  }}
                >
                  <Button size="small" icon={<DownloadOutlined />} loading={!!exporting}>
                    导出
                  </Button>
                </Dropdown>
                <Button
                  size="small"
                  icon={<CodeOutlined />}
                  onClick={() => navigate('/z-dms/console', {
                    state: {
                      sourceId,
                      sql: `SELECT * FROM ${schema ? `${schema}.` : ''}${table}`,
                    },
                  })}
                >
                  在 SQL 控制台打开
                </Button>
              </Space>
            }
            items={[
              {
                key: 'data',
                label: '数据',
                children: (
                  <Space direction="vertical" style={{ width: '100%' }} size={12}>
                    <Space wrap>
                      <Select
                        style={{ minWidth: 140 }}
                        placeholder="筛选字段"
                        allowClear
                        value={filterColumn}
                        onChange={(v) => setFilterColumn(v)}
                        options={currentColumns.map((c) => ({ value: c.name, label: c.name }))}
                      />
                      <Select
                        style={{ width: 96 }}
                        value={filterOp}
                        onChange={(v) => setFilterOp(v)}
                        options={FILTER_OPS}
                        disabled={!filterColumn}
                      />
                      <Input
                        style={{ width: 200 }}
                        placeholder="值"
                        value={filterValue}
                        onChange={(e) => setFilterValue(e.target.value)}
                        onPressEnter={applyFilter}
                        disabled={!filterColumn || filterOp === 'IS_NULL' || filterOp === 'IS_NOT_NULL'}
                      />
                      <Button type="primary" onClick={applyFilter} disabled={!filterColumn}>筛选</Button>
                      <Button onClick={clearFilter}>清空</Button>
                    </Space>
                    <Table
                      size="small"
                      loading={rowsLoading}
                      columns={dataColumns}
                      dataSource={pageData?.rows ?? []}
                      rowKey={(_, i) => String(i)}
                      pagination={false}
                      scroll={{ x: 'max-content', y: 420 }}
                      locale={{ emptyText: '没有数据' }}
                    />
                    <Space wrap style={{ justifyContent: 'space-between', width: '100%' }}>
                      <span>
                        {pageData
                          ? `共 ${pageData.total >= 0 ? pageData.total : '?'} 行 · 本次 ${pageData.rows.length} 行 · ${pageData.latencyMs} ms`
                          : ''}
                        {pageData?.truncated ? '（超过单页上限，已截断）' : ''}
                      </span>
                      <Pagination
                        size="small"
                        current={pageData?.page ?? 1}
                        pageSize={pageData?.size ?? page.size}
                        total={pageData && pageData.total >= 0 ? pageData.total : (pageData?.rows.length ?? 0) + 1}
                        pageSizeOptions={PAGE_SIZES.map(String)}
                        showSizeChanger
                        onChange={gotoPage}
                      />
                    </Space>
                  </Space>
                ),
              },
              {
                key: 'structure',
                label: '结构',
                children: (
                  <Space direction="vertical" style={{ width: '100%' }} size={12}>
                    <Table
                      size="small"
                      rowKey="name"
                      columns={columnRows}
                      dataSource={currentColumns}
                      pagination={false}
                      locale={{ emptyText: '暂无结构信息' }}
                    />
                    <Typography.Text strong>索引</Typography.Text>
                    <Table
                      size="small"
                      rowKey="name"
                      columns={indexRows}
                      dataSource={detail?.indexes ?? []}
                      pagination={false}
                      locale={{ emptyText: '无索引' }}
                    />
                    {detail?.ddl && (
                      <>
                        <Typography.Text strong>建表语句</Typography.Text>
                        <Input.TextArea readOnly value={detail.ddl} rows={10} style={{ fontFamily: 'monospace' }} />
                      </>
                    )}
                  </Space>
                ),
              },
            ]}
          />
        </Card>
      )}

      <Modal
        open={editOpen}
        width={640}
        title={editMode === 'insert' ? `新增行 · ${schema ? `${schema}.` : ''}${table}` : `编辑行 · ${schema ? `${schema}.` : ''}${table}`}
        onCancel={() => setEditOpen(false)}
        onOk={() => void handleSaveRow()}
        okText="保存"
        cancelText="取消"
        confirmLoading={savingRow}
        destroyOnClose={false}
      >
        {editMode === 'update' && pkColumns.length > 0 && (
          <Typography.Paragraph type="secondary" style={{ marginBottom: 12 }}>
            定位主键：{pkColumns.map((c) => `${c.name}=${editKey[c.name] ?? 'NULL'}`).join('，')}
          </Typography.Paragraph>
        )}
        {editMode === 'insert' && (
          <Typography.Paragraph type="secondary" style={{ marginBottom: 12 }}>
            提示：留空使用数据库默认值 / NULL；需要显式 NULL 时勾选对应字段的 NULL。
          </Typography.Paragraph>
        )}
        <Form form={editForm} layout="vertical" size="small">
          {currentColumns
            .filter((c) => editMode === 'insert' || !c.primaryKey)
            .map((c) => (
              <Form.Item
                key={c.name}
                label={`${c.name} · ${c.typeName}${c.primaryKey ? ' (PK)' : ''}${c.autoIncrement ? ' (自增)' : ''}`}
              >
                <Space.Compact style={{ width: '100%' }}>
                  <Form.Item name={['values', c.name]} noStyle>
                    <Input
                      disabled={!!nullFlags[c.name] || (editMode === 'insert' && c.autoIncrement)}
                      placeholder={nullFlags[c.name] ? 'NULL' : c.defaultValue ? `默认：${c.defaultValue}` : ''}
                    />
                  </Form.Item>
                  {c.nullable && (
                    <Checkbox
                      checked={!!nullFlags[c.name]}
                      onChange={(e) => {
                        const checked = e.target.checked
                        setNullFlags((cur) => ({ ...cur, [c.name]: checked }))
                        if (checked) {
                          editForm.setFieldValue(['values', c.name], '')
                        }
                      }}
                    >
                      NULL
                    </Checkbox>
                  )}
                </Space.Compact>
              </Form.Item>
            ))}
        </Form>
      </Modal>
    </Space>
  )
}
