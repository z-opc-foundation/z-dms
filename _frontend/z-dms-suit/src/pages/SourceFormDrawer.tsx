import { useCallback, useEffect, useState } from 'react'
import {
  Alert,
  App as AntdApp,
  Button,
  Drawer,
  Form,
  Input,
  Select,
  Space,
} from 'antd'
import { DeleteOutlined, PlusOutlined } from '@ant-design/icons'
import { listCredentialRefs, registerSource, testCandidate, updateSource } from '../api'
import type { SourceForm, SourceItem } from '../types'

interface PropRow { k: string; v: string }

interface FormValues {
  id: string
  name: string
  type: string
  dbType: string
  credentialRef?: string
  properties: PropRow[]
}

interface DialectOption {
  value: string
  label: string
  port: string
  hint: string
}

/** 内置驱动覆盖的数据库方言（与 core 的 DbDialect 对齐）。 */
const DB_DIALECTS: DialectOption[] = [
  { value: 'mysql', label: 'MySQL', port: '3306', hint: 'host / port / database（默认端口 3306）' },
  { value: 'mariadb', label: 'MariaDB', port: '3306', hint: 'host / port / database（默认端口 3306）' },
  { value: 'postgresql', label: 'PostgreSQL', port: '5432', hint: 'host / port / database（默认端口 5432）' },
  { value: 'sqlserver', label: 'SQL Server', port: '1433', hint: 'host / port / database（默认端口 1433）' },
  { value: 'oracle', label: 'Oracle', port: '1521', hint: 'host / port / database（database 填服务名，默认端口 1521）' },
  { value: 'h2', label: 'H2（内嵌 / 服务）', port: '', hint: 'database 填 mem:xxx 或文件路径；host 留空走内嵌模式，填 host 走 tcp 模式' },
  { value: 'sqlite', label: 'SQLite（文件）', port: '', hint: 'database 填文件路径（如 /data/app.db）；host 可留空' },
  { value: 'zdb', label: 'z-db（内嵌 / 文件）', port: '', hint: 'database 填 jdbc:zdb:file:/dir、jdbc:zdb:mem:xxx 或库目录；host 可留空' },
]
const DEFAULT_PORTS = DB_DIALECTS.map((d) => d.port).filter(Boolean)

function inferDialect(props: Record<string, string>): string {
  const declared = (props['db-type'] || props['dialect'] || props['database-type'] || '').trim().toLowerCase()
  if (declared === 'postgres' || declared === 'pg') return 'postgresql'
  if (declared === 'mssql') return 'sqlserver'
  if (DB_DIALECTS.some((d) => d.value === declared)) return declared
  const url = (props['jdbc-url'] || props['url'] || '').trim().toLowerCase()
  if (url.startsWith('jdbc:mysql:')) return 'mysql'
  if (url.startsWith('jdbc:mariadb:')) return 'mariadb'
  if (url.startsWith('jdbc:postgresql:')) return 'postgresql'
  if (url.startsWith('jdbc:sqlserver:')) return 'sqlserver'
  if (url.startsWith('jdbc:oracle:')) return 'oracle'
  if (url.startsWith('jdbc:h2:')) return 'h2'
  if (url.startsWith('jdbc:sqlite:')) return 'sqlite'
  if (url.startsWith('jdbc:zdb:')) return 'zdb'
  const driver = (props['driver-class-name'] || '').toLowerCase()
  if (driver.includes('mariadb')) return 'mariadb'
  if (driver.includes('postgres')) return 'postgresql'
  if (driver.includes('sqlserver') || driver.includes('mssql')) return 'sqlserver'
  if (driver.includes('oracle')) return 'oracle'
  if (driver.includes('sqlite')) return 'sqlite'
  if (driver.includes('h2')) return 'h2'
  if (driver.includes('zdb') || driver.includes('z-db')) return 'zdb'
  return 'mysql'
}

/**
 * 数据源类型。
 *
 * <p>⚠️ 当前**只有 JDBC 的连接工厂落地了**（core 的 DruidDataSourcePool），
 * 其它类型（MEMORY / CSV / HTTP / SQL）的连接工厂还没写 ⇒ 这里把它们置灰，
 * 不给一个「选了必定登记失败」的假选项。
 */
const TYPE_OPTIONS = [
  { value: 'JDBC', label: 'JDBC（多数据库：MySQL / PostgreSQL / z-db / …）' },
  { value: 'MEMORY', label: 'MEMORY（连接工厂未落地）', disabled: true },
  { value: 'CSV', label: 'CSV（连接工厂未落地）', disabled: true },
  { value: 'HTTP', label: 'HTTP（连接工厂未落地）', disabled: true },
  { value: 'SQL', label: 'SQL（连接工厂未落地）', disabled: true },
]

/**
 * 登记 / 编辑抽屉。
 *
 * <p><b>凭据面只有 credentialRef 下拉选择器 —— 这里没有任何口令输入框。</b>
 * 口令由 z-mist 按引用取出，只在服务端内存里拼进连接参数（core 纪律），
 * 既不进浏览器，也不入库、不进变更历史的快照。
 *
 * <p>properties 里如果出现 password / secret 这类敏感键，<b>后端写入口会直接拒绝</b>
 * （报错只列键名、不带值），界面这边也提示一句。
 */
export default function SourceFormDrawer(props: {
  open: boolean
  editing: SourceItem | null
  onClose: () => void
  onSaved: () => void
}) {
  const { open, editing, onClose, onSaved } = props
  const { message } = AntdApp.useApp()
  const [form] = Form.useForm<FormValues>()
  const [saving, setSaving] = useState(false)
  const [testing, setTesting] = useState(false)
  const [refOptions, setRefOptions] = useState<string[]>([])
  const [dialect, setDialect] = useState('mysql')

  const loadRefs = useCallback(async () => {
    try {
      setRefOptions(await listCredentialRefs())
    } catch {
      setRefOptions([])
    }
  }, [])

  useEffect(() => {
    if (!open) return
    void loadRefs()
    if (editing) {
      const rows: PropRow[] = Object.entries(editing.properties || {}).map(([k, v]) => ({ k, v }))
      const inferred = inferDialect(editing.properties || {})
      setDialect(inferred)
      form.setFieldsValue({
        id: editing.id,
        name: editing.name,
        type: editing.type,
        dbType: inferred,
        credentialRef: editing.credentialRef ?? undefined,
        properties: rows,
      })
    } else {
      setDialect('mysql')
      form.setFieldsValue({
        id: '',
        name: '',
        type: 'JDBC',
        dbType: 'mysql',
        credentialRef: undefined,
        properties: [
          { k: 'db-type', v: 'mysql' },
          { k: 'host', v: '' },
          { k: 'port', v: '3306' },
          { k: 'database', v: '' },
        ],
      })
    }
  }, [open, editing, form, loadRefs])

  /** 表单值 → 接口入参（properties 数组 → 对象）。 */
  const toPayload = (): SourceForm => {
    const v = form.getFieldsValue()
    const properties: Record<string, string> = {}
    ;(v.properties || []).forEach((row) => {
      const k = (row?.k || '').trim()
      if (!k) return
      properties[k] = row?.v ?? ''
    })
    properties['db-type'] = v.dbType || 'mysql'
    return {
      id: (v.id || '').trim(),
      name: (v.name || '').trim(),
      type: v.type || 'JDBC',
      credentialRef: v.credentialRef,
      properties,
    }
  }

  const syncDialectProps = (next: string) => {
    setDialect(next)
    const rows: PropRow[] = [...(form.getFieldValue('properties') || [])]
    const keyIndex = (key: string) => rows.findIndex((r) => (r?.k || '').trim().toLowerCase() === key)
    const dbTypeIdx = keyIndex('db-type')
    if (dbTypeIdx >= 0) {
      rows[dbTypeIdx] = { ...rows[dbTypeIdx], v: next }
    } else {
      rows.unshift({ k: 'db-type', v: next })
    }
    const opt = DB_DIALECTS.find((d) => d.value === next)
    if (opt) {
      const portIdx = keyIndex('port')
      if (portIdx >= 0) {
        const cur = (rows[portIdx].v || '').trim()
        if (!cur || DEFAULT_PORTS.includes(cur)) {
          rows[portIdx] = { ...rows[portIdx], v: opt.port }
        }
      } else if (opt.port) {
        rows.push({ k: 'port', v: opt.port })
      }
    }
    form.setFieldValue('properties', rows)
  }

  const handleTest = async () => {
    setTesting(true)
    try {
      const payload = toPayload()
      const probe = await testCandidate(payload)
      if (probe.up) {
        message.success(`连通：${probe.detail ?? 'SELECT 1 ok'}（${probe.latencyMs ?? '-'} ms，目标 ${probe.target ?? '-'}）`)
      } else {
        message.error(`连不通：${probe.detail ?? '未知原因'}`)
      }
    } catch (e: any) {
      message.error(e?.message || '测连接失败')
    } finally {
      setTesting(false)
    }
  }

  const handleSave = async () => {
    try {
      await form.validateFields()
    } catch {
      return
    }
    setSaving(true)
    try {
      const payload = toPayload()
      if (editing) {
        await updateSource(editing.id, payload)
        message.success(`已保存 ${editing.id}`)
      } else {
        await registerSource(payload)
        message.success(`已登记 ${payload.id}`)
      }
      onSaved()
    } catch (e: any) {
      message.error(e?.message || '保存失败')
    } finally {
      setSaving(false)
    }
  }

  // 选项目录 + 当前值（编辑时当前引用未必在目录里，补进去免得被下拉吞掉）
  const options = Array.from(new Set([...(refOptions || []), ...(editing?.credentialRef ? [editing.credentialRef] : [])]))
    .filter(Boolean)
    .map((v) => ({ value: v, label: v }))

  return (
    <Drawer
      open={open}
      onClose={onClose}
      width={760}
      title={editing ? `编辑数据源 ${editing.id}` : '登记数据源'}
    >
      <Alert
        type="info"
        showIcon
        style={{ marginBottom: 16 }}
        message="凭据面只有 credentialRef 选择器"
        description="口令永远不进界面、不进浏览器、不入库：它由 z-mist 按引用取出，只在服务端内存里拼进连接参数。properties 里出现 password / secret 这类敏感键，后端写入口会直接拒绝。"
      />

      <Form form={form} layout="vertical" size="middle">
        <Space size={16} wrap style={{ display: 'flex' }} align="start">
          <Form.Item
            name="id"
            label="数据源 ID"
            style={{ width: 220 }}
            rules={[{ required: true, message: '请填写数据源 ID' }]}
            extra={editing ? 'ID 建后不复用，不可改' : '稳定标识，建后不可改'}
          >
            <Input disabled={!!editing} placeholder="例如 oc-main" />
          </Form.Item>
          <Form.Item
            name="name"
            label="名称"
            style={{ width: 220 }}
            rules={[{ required: true, message: '请填写名称' }]}
          >
            <Input placeholder="例如 中央库主库" />
          </Form.Item>
          <Form.Item name="type" label="类型" style={{ width: 200 }}>
            <Select options={TYPE_OPTIONS} />
          </Form.Item>
          <Form.Item
            name="dbType"
            label="数据库类型"
            style={{ width: 230 }}
            extra={DB_DIALECTS.find((d) => d.value === dialect)?.hint}
          >
            <Select
              options={DB_DIALECTS.map((d) => ({ value: d.value, label: d.label }))}
              onChange={syncDialectProps}
            />
          </Form.Item>
        </Space>

        <Form.Item
          name="credentialRef"
          label="凭据引用（credentialRef）"
          style={{ maxWidth: 460 }}
          extra="形如 <group>/<key>，指向 z-mist 里的键名。JDBC 源必填。"
        >
          <Select
            allowClear
            showSearch
            placeholder="选择凭据引用"
            options={options}
            optionFilterProp="label"
          />
        </Form.Item>

        <Form.Item label="连接属性（非敏感）">
          <Form.List name="properties">
            {(fields, { add, remove }) => (
              <>
                {fields.map((field) => (
                  <Space key={field.key} align="baseline" style={{ display: 'flex', marginBottom: 8 }}>
                    <Form.Item
                      name={[field.name, 'k']}
                      style={{ width: 220, marginBottom: 0 }}
                      rules={[{ required: true, message: '键名不能为空' }]}
                    >
                      <Input placeholder="键，例如 host" />
                    </Form.Item>
                    <Form.Item
                      name={[field.name, 'v']}
                      style={{ width: 380, marginBottom: 0 }}
                    >
                      <Input placeholder="值（非敏感）" />
                    </Form.Item>
                    <Button icon={<DeleteOutlined />} onClick={() => remove(field.name)} />
                  </Space>
                ))}
                <Button
                  type="dashed"
                  icon={<PlusOutlined />}
                  onClick={() => add({ k: '', v: '' })}
                  block
                >
                  添加一条属性
                </Button>
              </>
            )}
          </Form.List>
        </Form.Item>
      </Form>

      <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 8 }}>
        <Button onClick={onClose}>取消</Button>
        <Button loading={testing} onClick={() => void handleTest()}>
          自测连接（真实发起）
        </Button>
        <Button type="primary" loading={saving} onClick={() => void handleSave()}>
          保存
        </Button>
      </div>
    </Drawer>
  )
}
