# z-dms

> **数据源管控底座**（DMS = DataSource Management System）—— 统一登记组织里「各个应用要连的那些库」，
> 凭据只存引用、连接统一建池、连通性统一探活、变更统一推送。

---

## 📋 基本信息

| 字段 | 值 |
|------|-----|
| **仓库** | `z-dms`（数据源管控底座） |
| **Maven 坐标** | `io.github.yuku123:z-dms:${revision}` |
| **当前版本** | `1.0.0`（根 POM `<revision>`，CI-friendly versions + flatten-maven-plugin `oss` 模式） |
| **父项目** | `io.github.yuku123:z-boot-parent:1.2.2`（`<relativePath/>` 留空，parent 在 repo1 不在磁盘） |
| **运行口径** | Java 8 · Spring Boot 2.7.18 |
| **包名** | `com.zifang.z.dms.*`（与 `com.zifang.z.lc.report.*` / `com.zifang.z.etl.*` 同格） |
| **GitHub** | ⚠️ **远端仓待人工创建**（见文末「人工执行清单」；本仓目前是本地仓，无 remote） |
| **建仓卡** | `TASK-20261012-011`（lead 仓 `002_项目需求/002_任务队列/`） |

---

## 🎯 它解决什么

组织里「数据源」这件事本来有三套事实并存（`TASK-20261012-009` 盘点结论）：

1. **z-lc report 子域 SPI** —— 报表用的数据源，明文口令躺在 `properties` 泛化键值袋里；
2. **z-boot-datasource-starter** —— 应用**自身**的库（`z.base.db.{module}.*`）；
3. **各仓 yml 散配** —— `z.base.db.*` 散在 13 个仓、19 个模块名、12 种叶子键名里。

> ### 一句话边界
>
> **应用自身库 ≠ 共享业务数据源。**
>
> `z-boot-datasource-starter` 管「应用自己那份库」（自己的池、自己的事务、自己的 Mapper）；
> **`z-dms` 管「多个应用共享的那批业务数据源」**（身份、类型、凭据引用、跨应用编排）。
>
> 判据：只服务于单个应用 ⇒ 归 starter；要被多个应用/报表/ETL 任务按 id 引用 ⇒ 归 z-dms。
> 两者不互斥：z-dms 建池时**只复用 starter 的「建池」这一层**。

z-dms 就是给第 1、3 套收口的底座 —— **一个 core 两种暴露**：

- **形态 A（嵌入式 starter）**：宿主一行依赖引入即用；
- **形态 B（组织级 web 管控）**：admin + `_frontend`，集中登记/测连接/授权/审计/变更历史
  —— **已交付（`TASK-20261012-012`，见下文「形态 B」）**；
- **形态 B 增强（本轮）**：权限管控接同集群 z-ctc（4A 中心，**默认开启、可关闭**）+
  数据浏览（库表结构 / 表数据分页 / 行增删改 / CSV·JSON·SQL 导出）+ SQL 控制台（多标签真执行、双层写闸、脚本导入、执行留痕），
  对标 Adminer / pgAdmin 的全能库操作台；JDBC 连接覆盖 **MySQL / MariaDB / PostgreSQL / SQL Server / Oracle / H2 / SQLite**。

> 两种形态**共用同一份 `z-dms-core`**（不是两份代码）：形态 A 的宿主与形态 B 的管控台
> 建池、探活、换绑、落库走的都是 core 里那套 `DataSourceService`。

---

## 🏗️ 项目结构

```
z-dms/
├── pom.xml                          # 根聚合 POM：z-boot-parent:1.2.2，${revision}，常开 flatten(oss)
├── LICENSE                          # Apache-2.0
├── _doc/
│   ├── 001_arch/00-overview.md      # 架构总览
│   └── 002_deploy/init/             # 初始化 DDL（幂等脚本，按 V1→V4 顺序执行）
│       ├── V1__z_dms_datasource_def.sql
│       ├── V2__z_dms_datasource_change_log.sql
│       ├── V3__z_dms_datasource_change_log_values.sql   # 变更流水补「前后值」两列（幂等 ALTER）
│       └── V4__z_dms_datasource_usage_log.sql            # 使用流水（审计面的另一半）
├── z-dms-core/                      # 核心：模型 + 存储表 + 连接工厂 + 探活 + 变更事件（纯 Java 8）
├── z-dms-spring-boot-starter/       # 形态 A：自动装配（宿主一行依赖引入即用）
├── z-dms-demo-host/                 # 宿主样例（证明「一行依赖引入宿主」这件事本身可跑）
├── z-dms-admin/                     # 形态 B：组织级 web 管控宿主（登记/测连接/变更历史/审计流水）
└── _frontend/
    └── z-dms-suit/                  # 形态 B 控制台 SPA（React 19 + antd 6 + vite 6 + @yuku123/z-frontend-common）
```

### `z-dms-core` 的包面

| 包 | 内容 |
|---|---|
| `model` | `DataSourceDef` / `DataSourceType` / `Credential` / `DataSourceHealth` / `DataSourceProbeResult` / `DataSourceHealthReport` |
| `support` | `DataSourceDefValidator`（写入口闸）/ `SensitivePropertyKeys`（敏感键名清单）/ `DataSourceDefJson` |
| `credential` | `CredentialResolver`（SPI）/ `CredentialResolveException` |
| `pool` | `DataSourcePool` / `DataSourcePoolFactory` / `DruidDataSourcePool` / `DefaultDataSourcePoolFactory` / `DbDialect`（多数据库方言：URL 拼装、默认端口、驱动匹配、校验语句） |
| `registry` | `DataSourceRegistry`（换绑关旧池） |
| `health` | `DataSourceHealthProber`（带超时的真探活） |
| `store` | `DataSourceDefStore` / `JdbcDataSourceDefStore`（MySQL 落库） |
| `event` | `DataSourceChangeEvent` / `DataSourceChangeListener` / `DataSourceChangePublisher` |
| `cache` | `DataSourceDefinitionCache`（本地定义缓存） |
| `service` | `DataSourceService`（登记链：校验 → 建池 → 探活 → 换绑 → 缓存 → 落库 → 广播） |
| `explorer` | 数据浏览与 SQL 控制台内核（纯 Java 8）：`SchemaExplorer`（元数据浏览，防注入靠「真实拼写解析」；DDL 跨库：MySQL `SHOW CREATE TABLE` / SQLite `sqlite_master` / 其余按元数据重建）/ `TableDataReader`（分页，列白名单 + 参数化，按方言生成分页，PostgreSQL 等强类型库按字段类型绑定）/ `TableDataEditor`（按主键行增删改）/ `TableDataExporter`（CSV·JSON·SQL 导出）/ `SqlScriptSplitter`（多语句脚本拆分）/ `SqlStatementGuard`（只读闸 / 多语句 / 长度）/ `SqlExecutor`（超时 + 行数截流） |

---

## 🔐 凭据纪律（本仓的第一条硬规矩）

> **`DataSourceDef` 从第一天起只存 z-mist 引用（`credentialRef`），永不存明文。**
> （组织 008 凭证规范的延续；`TASK-20261012-009` 盘点 §4 的落点）

| 规则 | 落点 |
|---|---|
| ① 写入口零明文 | `DataSourceDefValidator` 拦敏感键（30 余种形态：`password`/`secret`/`token`/`api-key`/`access_token`…），**直接报错，不静默丢弃**；错误消息只列键名，不带值 |
| ② 读出口只解析引用 | `CredentialResolver` 按 `credentialRef` 取凭据，明文只在内存里拼进连接参数，**不写回定义** |
| ③ 明文只允许存在于非持久化内存态与凭据库本身 | 表结构里**没有口令列**（见 `_doc/002_deploy/init/`）；`Credential#toString` 对口令打码 |

`credentialRef` 形态：`<group>/<key>` —— 即 **z-mist 的键名**，例如 `dms-demo/mysql-main`。

**两种解析器**（starter 自动装配）：

| 实现 | 何时用 | 说明 |
|---|---|---|
| `MistCredentialResolver` | `z.dms.mist.enabled=true` | 走 z-mist 客户端长连接协议取密文（**形态 A 正路**）；密文内容形如 `{"username":"...","password":"..."}` |
| `EnvironmentCredentialResolver` | 默认（未开 z-mist） | 从 Spring Environment 取，值由环境变量 / 外部配置注入；**仅供离线自检与无 z-mist 的宿主** |

---

## 🔌 宿主怎么用（形态 A）

**一行依赖**：

```xml
<dependency>
    <groupId>io.github.yuku123</groupId>
    <artifactId>z-dms-spring-boot-starter</artifactId>
    <version>1.0.0</version>
</dependency>
```

**拿服务**：

```java
@Autowired
private DataSourceService dataSourceService;

// 登记一个数据源（注册即探活，结论随结果返回）
Map<String, String> props = new HashMap<>();
props.put("host", "10.0.0.9");
props.put("port", "3306");
props.put("database", "oc");
DataSourceDef def = new DataSourceDef("ds-main", "主库", DataSourceType.JDBC, "dms-demo/mysql-main", props);
RegistrationResult result = dataSourceService.register(def);
if (!result.isUp()) {
    throw new IllegalStateException("数据源连不通: " + result.getProbe().getDetail());
}

// 宿主内取连接执行查询
try (Connection conn = dataSourceService.require("ds-main").getConnection()) {
    // ...
}
```

**配置面**：

| 键 | 含义 |
|---|---|
| `z.base.db.dms.*` | 元数据库（数据源定义的存储）连接，形状沿用 z-boot 的 `z.base.db.{module}.*` 约定 |
| `z.dms.enabled` | 总开关（默认开） |
| `z.dms.store-enabled` | 是否落库（默认关；不配元数据库也能纯内存用） |
| `z.dms.probe-interval-ms` / `z.dms.probe-timeout-ms` | 定时探活间隔 / 单池探活超时 |
| `z.dms.health-path` | 健康端点路径（默认 `/dms/health`） |
| `z.dms.mist.*` | z-mist 连接与分组（`enabled` / `host` / `port` / `app-name` / `app-secret` / `namespace` / `group`） |
| `z.dms.config.*` | z-config 推送通道（`enabled` / `publish` / `server-addr` / `namespace` / `group` / `data-id`） |
| `z.dms.auth.*` | 权限管控（**默认开**）：`enabled` / `ctc-base-url`（4A 中心地址）/ `app-code`（默认 `z-dms`）/ `cache-ttl-ms` |
| `sso.*` | z-ctc-sso 登录态链路：`ctc-base-url`、`token-cookie-names`；`intercept-paths: []` 把官方拦截器置空（唯一闸门是 DMS-GATE） |
| `z.dms.console.*` | 数据浏览与 SQL 控制台（admin）：`write-enabled`（默认 false）/ `max-rows` / `timeout-seconds` / `max-sql-length` / `max-page-size` / `history-limit` / `max-import-statements` / `max-import-length` |

---

## 🩺 探活与健康面（失败不静默）

| 能力 | 落点 |
|---|---|
| **注册即探活** | `DataSourceService#register` 建池后立刻真借一次连接跑 `SELECT 1`，结论随 `RegistrationResult` 返回 |
| **定时探活** | `DataSourceHealthScheduler`（独立调度线程，不要求宿主开 `@EnableScheduling`），失败打 **ERROR** 日志 |
| **宿主可见** | `GET /dms/health`（starter 自带）与 actuator 健康贡献（有池 DOWN ⇒ `/actuator/health` 回 **503**） |
| **超时隔离** | 探活跑在独立线程 + 超时：池 `maxWait` 可能是 -1（无限等），在请求线程里借连接会让健康检查自己挂死 |
| **根因可读** | 池里借不到连接时再**直连一次**取根因（`ConnectException: Connection refused` / 认证失败），而不是只报一句 `timed out` |

> 口径抄 z-lc `DataSourceHealthProber`：**「至少一个池且全部 UP」才算 UP**。
> 理由（z-lc 源码注释原话）：部署件在没有任何可用连接时照样回 200 `UP`，
> 健康检查是部署闸唯一的判据，它说 UP 而库连不上，闸就变成谎话的放大器。

---

## 🏊 连接工厂（对齐 z-boot 约定）

- 池实现：`com.alibaba.druid.pool.DruidDataSource`（与 `z-boot` `ModuleDataSourceTemplate` 同款）；
- URL 拼装：`jdbc:mysql://{host}:{port}/{database}?serverTimezone=UTC&useUnicode=true&characterEncoding=utf-8`（`ModuleDataSourceTemplate:24` 逐字对齐），显式 `jdbc-url` 优先；
- 池参数键名沿用 z-boot：`initial-size` / `min-idle` / `max-active` / `max-wait` / `remove-abandoned` / `remove-abandoned-timeout`；
- 保活口径：`testWhileIdle=true` + `validationQuery=SELECT 1` + `keepAlive=true` + `timeBetweenEvictionRunsMillis=30000` + `minEvictableIdleTimeMillis=60000`；
- **两道护栏**（学 z-lc `LcModuleDataSource`）：
  1. 拿不到连接串 / 库名 ⇒ **拒绝建池**（不拼「能起来但一条连接都用不了」的默认串）；
  2. 驱动与 URL 不配套 ⇒ **拒绝建池**（那种组合实测 8 分钟 13 GB 日志）。

> **一处刻意偏差**：z-boot 是「应用自身库」，用 `initial-size=5 / min-idle=5` 保证进程一起来就有连接；
> z-dms 管的是**外部业务数据源**，那个库可能本来就连不通。`min-idle>0` 会让 Druid 建连线程在后台
> **无退避重试**（z-lc 实测 8 分钟 13 GB 日志）。故 z-dms 默认 `initial-size=0 / min-idle=0`：
> 连接按需创建，失败只影响那一次探活，不产生后台日志风暴。键名不变，可逐个数据源覆盖。

**换绑旧池显式关闭**：同 id 重新登记时旧池被 `close()`（行为沿用 z-lc report 子域 `DataSourceRegistry` 已验证的做法 —— 不关的话每重复登记一次就泄漏一个池）。

---

## 🔁 变更推送（z-config 长连接）

- **本地缓存**：定义在进程内有一份（`DataSourceDefinitionCache`），取数路径是「查内存 → 拿池」，不依赖元数据库可用性；
- **推送**：`z.dms.config.enabled=true` ⇒ starter 用 z-config 客户端 `addListener(dataId, group, …)` 订阅；
  推来的内容解析成定义全量 ⇒ 应用（有的换绑、远端没有的本地摘除）；
- **发布**：`z.dms.config.publish=true` ⇒ 本进程的定义变更会把全量定义 JSON 回推 z-config（`saveConfig`）；
- **推送内容里只有 `credentialRef`，没有明文口令。**

---

## 🗄️ 存储（MySQL，键 `z.base.db.dms.*`）

| 表 | 用途 |
|---|---|
| `z_dms_datasource_def` | 数据源定义（id / name / type / credential_ref / properties(JSON) / created_at / updated_at） |
| `z_dms_datasource_change_log` | 变更流水（形态 B 审计面 · V3 补了 `before_value` / `after_value` 两个前后值快照列） |
| `z_dms_datasource_usage_log` | 使用流水（形态 B 审计面 · 谁在什么时候用了哪个数据源） |
| `z_dms_sql_history` | SQL 控制台执行历史（形态 B 增强 · V5：原文 / 摘要 / 成败 / 耗时 / 根因） |

DDL 在 `_doc/002_deploy/init/`，**幂等**（`CREATE TABLE IF NOT EXISTS`；V3 对旧表用
`information_schema` 判列存在再 `PREPARE` 动态 ALTER）：执行两遍无报错。
另有 `z-dms-permission-points.sql`：z-dms 的 8 个权限点在 4A 中心 `z_ctc_spc_resource` 里的幂等登记脚本。

---

## 🖥️ 形态 B（组织级 web 管控 · `z-dms-admin` + `_frontend/z-dms-suit`）

> 「组织级」的意思是：**一屏看清全组织登记了哪些数据源、每个健康态如何、谁改过、谁用过**。
> 它与形态 A 共用 `z-dms-core`（**不是两份代码**）：建池 / 探活 / 换绑 / 落库都走 core 的
> `DataSourceService`，管控台只提供「管控面」。

### 启动与构建

```bash
# 后端（形态 B 宿主）
cd z-dms-admin && mvn -o clean install
java -jar z-dms-admin/target/z-dms-admin-1.0.0-exec.jar
#   端口 z.dms.admin / ZDMS_ADMIN_PORT（默认 18098）

# 前端（控制台 SPA）
cd _frontend/z-dms-suit && npm install && npm run build
#   产物 dist/ 由 z-dms-admin 的 maven-resources-plugin 拷进 jar 的 BOOT-INF/classes/static/
#   ⇒ java -jar 单容器即带控制台（Mode 1 合体）
```

### 登记字段口径

| 字段 | 含义 | 约束 |
|---|---|---|
| `id` | 数据源稳定标识 | 必填；建后不可改；删除后不复用 |
| `name` | 展示名 | 必填 |
| `type` | `JDBC` / `MEMORY` / `CSV` / `HTTP` / `SQL` | **当前只有 JDBC 的连接工厂落地**，其余类型在界面上置灰；JDBC 内置 8 种数据库驱动，用 `properties.db-type`（mysql / mariadb / postgresql / sqlserver / oracle / h2 / sqlite / zdb）选择方言，缺省按 `jdbc-url` 或驱动推断，再缺省 MySQL |
| `credentialRef` | 凭据引用（`<group>/<key>`，指向 z-mist 键名） | JDBC 必填；**界面上只有这一个下拉选择器，没有口令输入框** |
| `properties` | 非敏感连接属性（host / port / database / 池参数…） | 出现敏感键 ⇒ **写入口直接拒绝**（`DataSourceDefValidator`，不静默丢弃，报错只列键名不带值） |

### 测连接语义（**真发起连接，不是回固定值**）

| 端点 | 语义 |
|---|---|
| `POST /api/dms/sources/{id}/test-connection` | 走已登记的池借一次连接跑 `SELECT 1`；回执带 `up` / `detail` / `latencyMs` / `target` |
| `POST /api/dms/sources/test-connection` | 登记表单里的「自测」：现场建一个**临时池** → 真探一次 → 立刻关掉（不登记进注册中心） |
| `POST /api/dms/sources/{id}/acquire` | 真取一次连接跑一条 `SELECT`，并写一条**使用流水** |

失败时 `detail` 带**根因**（`ConnectException: Connection refused` / `Access denied` …），
不是一句「失败」；列表页的健康态是**当场探出来的**，不是缓存里的旧结论。

### 审计流水范围（**变更与使用都留痕**）

| 类别 | 表 | 内容 |
|---|---|---|
| 变更 `CHANGE` | `z_dms_datasource_change_log` | 谁、何时、把哪个源**从什么改成了什么**（`before_value` / `after_value` 两个定义快照 JSON；新增时前值为空，删除时后值为空） |
| 使用 `USAGE` | `z_dms_datasource_usage_log` | 谁、何时、**用了哪个数据源**、动作（测连接 / 取连接）、成功与否、耗时、结论 |

- 操作人取自请求头 `X-Operator`（生产由平台 SSO / 网关下发；缺失时记 `anonymous`，
  **不猜、不编**）；
- 两类流水在界面上合成一条时间轴（`GET /api/dms/audit`），变更历史单独看
  （`GET /api/dms/changes`）；
- 快照里**只有 credentialRef 与非敏感属性**，敏感键一律打码成 `***`（纵深防御）。

### API 一览

| 方法 | 路径 | 用途 | 权限点 |
|---|---|---|---|
| GET | `/api/dms/sources` | 一屏：全部登记数据源 + 各自健康态 | `DMS_SOURCE_VIEW` |
| POST | `/api/dms/sources` | 登记（注册即探活） | `DMS_SOURCE_MANAGE` |
| PUT | `/api/dms/sources/{id}` | 修改（换绑：旧池显式关闭，新池重新探活） | `DMS_SOURCE_MANAGE` |
| DELETE | `/api/dms/sources/{id}` | 摘除（未登记 ⇒ 报错，不静默成功） | `DMS_SOURCE_MANAGE` |
| POST | `/api/dms/sources/{id}/test-connection` | 测连接（真发起） | `DMS_SOURCE_VIEW` |
| POST | `/api/dms/sources/test-connection` | 测连接（未登记的候选） | `DMS_SOURCE_MANAGE` |
| POST | `/api/dms/sources/{id}/acquire` | 取连接（产生使用流水） | `DMS_SOURCE_VIEW` |
| GET | `/api/dms/changes` | 变更历史（含前后值快照） | `DMS_AUDIT_VIEW` |
| GET | `/api/dms/audit` | 审计流水（变更 + 使用） | `DMS_AUDIT_VIEW` |
| GET | `/api/dms/credential-refs` | 凭据引用目录（界面下拉候选；**只有引用名，没有口令**） | `DMS_SOURCE_MANAGE` |
| GET | `/api/dms/auth/me` | 我的登录态与权限点（未登录也返回，前端判断渲染） | 无（闸门外） |
| GET | `/api/dms/auth/points` | z-dms 权限点清单（4A 授权对照用） | 无（闸门外） |
| GET | `/api/dms/explorer/sources` | 可浏览数据源（最小视图：id/name/type） | `DMS_SCHEMA_VIEW` |
| GET | `/api/dms/explorer/{id}/schemas` | 库清单 | `DMS_SCHEMA_VIEW` |
| GET | `/api/dms/explorer/{id}/tables` | 表 / 视图清单 | `DMS_SCHEMA_VIEW` |
| GET | `/api/dms/explorer/{id}/table` | 表结构（字段 / 索引 / 建表语句） | `DMS_SCHEMA_VIEW` |
| GET | `/api/dms/explorer/capabilities` | 浏览页能力位（写开关 / canWrite / 单页上限） | 登录即可 |
| POST | `/api/dms/explorer/{id}/rows` | 表数据分页（筛选 + 排序） | `DMS_DATA_VIEW` |
| POST | `/api/dms/explorer/{id}/rows/insert` | 新增一行（按字段绑定，空字段走默认值） | `DMS_DATA_VIEW` + `DMS_SQL_WRITE` + 写开关 |
| POST | `/api/dms/explorer/{id}/rows/update` | 按完整主键修改一行（无主键表拒绝） | `DMS_DATA_VIEW` + `DMS_SQL_WRITE` + 写开关 |
| POST | `/api/dms/explorer/{id}/rows/delete` | 按完整主键删除一行 | `DMS_DATA_VIEW` + `DMS_SQL_WRITE` + 写开关 |
| POST | `/api/dms/explorer/{id}/export` | 导出当前筛选/排序结果为 CSV / JSON / SQL INSERT（带行数上限） | `DMS_DATA_VIEW` |
| GET | `/api/dms/console/capabilities` | 控制台能力位（写开关 / canWrite / 上限 / 导入上限） | 登录即可 |
| POST | `/api/dms/console/execute` | 执行一条 SQL（真执行） | `DMS_SQL_EXECUTE`（写另需 `DMS_SQL_WRITE`） |
| POST | `/api/dms/console/import` | 导入 SQL 脚本（顶层分号拆分逐条执行，任一失败即停并回报名次） | `DMS_SQL_EXECUTE` + `DMS_SQL_WRITE` + 写开关 |
| GET | `/api/dms/console/history` | SQL 执行历史 | `DMS_AUDIT_VIEW` |

返回体统一 `{code, data, message}`（`code=200` 成功；401 未登录 / 403 无权限 / 400 参数与语句问题）。

---

## 🔐 权限管控（同集群 z-ctc · 默认开启 · 可关闭）

> 形态 B 不是谁都能进的。登录态与授权数据走**同集群的 z-ctc（4A 中心）**，
> 两条链路复用官方 SDK、故障域分开（z-team 已跑通的形态）。

| 链路 | 实现 | 说明 |
|---|---|---|
| 登录态（你是谁） | z-ctc-sso `TokenService.verifyToken` | 纯 JWT 验签，不查 4A 的库；`sso.ctc-base-url` 指向 4A 中心即远端验签 |
| 授权数据（你能干什么） | z-ctc-client `ZCtcClient.listUserPermissions(token, userId)` | 按 `app_code=z-dms` 过滤资源码；**必须转发终端用户 token**（authz 端点被 4A 自己的 SSO 保护） |
| 401 闸门 | `DmsAuthConfiguration` 的 DMS-GATE（`/api/dms/**`） | 拒绝留痕（URL + IP + 原因，**不记 token**）；官方 `SsoInterceptor` 用 `sso.intercept-paths: []` 置空 —— **两把刀收成一把**，`z.dms.auth.enabled` 才能真正一键关闭 |

**开关与降级纪律**：

- **默认开启**（`z.dms.auth.enabled` 缺省 true）：开启但 `z.dms.auth.ctc-base-url` 为空 ⇒ **启动直接失败**（fail-closed，绝不「看起来开着实际没开」）；
- **可关闭**：`z.dms.auth.enabled=false` ⇒ 整个 auth 装配消失，退回「X-Operator 头记操作人」的原始口径（本地自检 / 无 4A 孤立环境用）；
- **三态判定**（照 z-team 的教训）：无权限 ≠ 判定不出来 —— 4A 不可达 ⇒ **按无权限处理且不写缓存**（30s TTL 缓存只缓存成功结果），错误消息如实说「降级」而不是「越权」；
- token 只活在请求域内存对象里（授权链转发用），**永不进审计流水、日志与响应体**；`?token=` 查询参数刻意不收（会进浏览器历史 / 访问日志，z-ctc TASK-20260924-017 的结论）。

**权限点**（`app_code=z-dms`，登记脚本 `_doc/002_deploy/init/z-dms-permission-points.sql`，幂等）：

| 资源码 | 含义 |
|---|---|
| `DMS_GLOBAL_ADMIN` | 全部权限（含写 SQL） |
| `DMS_SOURCE_VIEW` / `DMS_SOURCE_MANAGE` | 数据源查看 / 管理（登记、修改、摘除、候选测连接） |
| `DMS_SCHEMA_VIEW` / `DMS_DATA_VIEW` | 库表结构浏览 / 表数据分页 |
| `DMS_SQL_EXECUTE` / `DMS_SQL_WRITE` | SQL 查询 / 写（写另需服务端开关） |
| `DMS_AUDIT_VIEW` | 变更历史、审计流水、SQL 执行历史 |

---

## 🖥️ 数据浏览与 SQL 控制台（形态 B 增强）

### 数据浏览（phpMyAdmin 的「结构 + 内容」两屏）

- 选数据源 → 选库 →（表名搜索）→ 选表 → **数据**（分页、点击列头排序、按字段筛选、行新增/编辑/删除）与**结构**（字段 / 索引 / 跨库建表语句）两个页签；
- **多数据库**：`DbDialect` 统一 8 种方言（含 z-db：`jdbc:zdb:`，内嵌文件 / 内存库）的 URL / 默认端口 / 驱动 / 校验语句 / 驱动配套检查；表名匹配兼容大小写敏感元数据（H2 / Oracle 大写、PostgreSQL 小写）；分页子句按方言生成（SQL Server / Oracle 用 `OFFSET..FETCH`）；过滤与行写入按字段类型绑定参数（兼容 PostgreSQL 等强类型库）；
- **行编辑守卫**：写请求与 SQL 写共用「服务端写开关 + `DMS_SQL_WRITE`」闸；UPDATE / DELETE 必须命中完整主键、无主键表直接拒绝；字段名只认元数据白名单，值全部参数化；每次写都记使用流水；
- **导出**：当前筛选 / 排序条件导出 CSV（带 UTF-8 BOM）、JSON、SQL INSERT 脚本，服务端限制导出上限（默认 5 万行 / 硬顶 20 万行）；
- **防注入三件套**：表名先在元数据里解析成**真实拼写**才拼 SQL（`requireTable`，查不到就明确报错）；列名走**白名单**（元数据里查到的才允许进 WHERE / ORDER BY）；筛选值一律 `PreparedStatement` 参数化；
- MySQL 8 驱动 `databaseTerm=CATALOG` 的坑已处理（库名先按 catalog 查、空了再按 schemaPattern，两套摆法都兼容）；默认库优先取 `Connection#getSchema()`（PostgreSQL / H2 / SQL Server / Oracle），否则取 catalog（MySQL / MariaDB）；
- 值统一转展示字符串：二进制 → `<binary N>`，超长 → 截断到 4096 字符（不把 1GB 的 blob 拖进浏览器）。

### SQL 控制台（真执行，不是回显）

| 护栏 | 说明 |
|---|---|
| 只读白名单 | 首关键字只放行 `SELECT / SHOW / DESC / DESCRIBE / EXPLAIN / WITH`；`INTO OUTFILE/DUMPFILE`、`FOR UPDATE`、`LOCK/UNLOCK TABLES`、CTE 包写语句一律按 WRITE 拒 |
| 写双闸 | `z.dms.console.write-enabled=true`（**默认关**）**且**用户持有 `DMS_SQL_WRITE` —— 两道少一道都过不去 |
| 多语句闸 | 剥注释与字面量后出现第二个语句头 ⇒ 拒 |
| 超时 / 行数 / 长度 | `setQueryTimeout`（默认 30s）+ `setMaxRows(max+1)`（驱动层截流，截断如实告知）+ 单语句 10000 字符 |
| 摘要与留痕 | 每次执行写**使用流水**（digest 摘要）+ **执行历史**（`z_dms_sql_history`，原文 + 成败 + 耗时 + 根因），失败也留痕 |
| 多标签 / 历史 / 导出 | 前端查询页签（可增删）、执行结果导出 CSV / JSON、执行历史一键载入编辑器 |
| 脚本导入 | 前端「导入 SQL 脚本」/ `POST /api/dms/console/import`：`SqlScriptSplitter` 按顶层分号拆分（跳过字符串、注释、反引号标识符、PostgreSQL 美元引号），逐条过语句闸并执行；单次条数 / 整份长度有上限；每步都进执行历史与使用流水 |

> 闸**分析的替身**（字面量抹成 `?`）只用于判定；真正执行的永远是**用户提交的原始语句**。

### 凭据纪律在界面上的落点

- **界面全链路没有口令输入框**：登记 / 编辑 / 自测 / 身份页，渲染后 `input[type=password]`
  恒为 0（源码扫描 + DOM 级渲染复验双重证据，见 `TASK-20261012-012` 证据）；
- 凭据面只有 `credentialRef` 下拉选择器；口令由 z-mist 按引用取出，只在服务端内存里
  拼进连接参数；
- 仓内守卫（会红）：`z-dms-admin` 的 `DataSourceFormNoPasswordTest`（入参 DTO 无口令字段）、
  `NoPlaintextPasswordInputTest`（前端源码无口令输入框）、`ChangeSnapshotTest`（快照打码）。

---

## 🧾 本轮验收（`TASK-20261012-011` · 形态 A）

| 验收项 | 结论 | 证据 |
|---|---|---|
| 1. 一行依赖引入宿主 → 登记真实 MySQL → 测连接通 → 宿主内取连接执行查询 | ✅ 达成 | lead 仓 `evidence/TASK-20261012-011/acceptance-1-register-and-query.log`（真库 MySQL 8.0.46，查询返回 3 行真数据） |
| 2. 探活失败在宿主 `/health` 或日志可见（不静默） | ✅ 达成 | `acceptance-2-probe-failure-visible.log`（故意连不通的源：`/health` DOWN + actuator 503 + ERROR 日志 + 直连根因） |
| 3. 全链路 grep 零明文口令；`credentialRef` 指向 z-mist 键名 | ✅ 达成 | `acceptance-3-no-plaintext-credential.log`（扫描器零命中；口令字面量逐字节搜 0 处；表里无口令列） |
| 4. DDL 在 `oc` 库执行两遍无报错 | ✅ 达成 | `ddl-twice-on-oc.log`（真 MySQL 8.0.46，四个脚本两遍各 `exit=0`） |

## 🧾 本轮验收（`TASK-20261012-012` · 形态 B）

| 验收项 | 结论 | 证据 |
|---|---|---|
| 1. 一屏看到全部登记数据源与各自健康态；测连接按钮真实发起连接 | ✅ 达成 | lead 仓 `evidence/TASK-20261012-012/acceptance-run.log`（三个源逐行健康态 UP/DOWN/UP；测连接回执带真实耗时与根因） |
| 2. 变更历史可回看每一次修改的前后值；审计流水含使用记录 | ✅ 达成 | 同上（`before_value`/`after_value` 快照对照 + `USAGE` 使用流水含操作人/耗时） |
| 3. 界面全链路无明文口令输入框（只有 credentialRef 选择器） | ✅ 达成 | `scan-no-plaintext-password.log`（源码扫描 0 命中）+ `dom-no-password-input.log`（6 个渲染面 `input[type=password]` 合计 0） |
| 4. `_frontend` 生产构建通过 | ✅ 达成 | `frontend-build.log`（`tsc --noEmit && vite build` ⇒ `✓ built in 1.98s`） |

---

## ⚠️ 人工执行清单（本仓当前**没有远端**，以下需人工）

```bash
# 1) 建远端仓 + 定可见性（对外动作，不擅自做；可见性由人工定）
gh repo create z-opc-foundation/z-dms --private --description "数据源管控底座：DataSourceDef + credentialRef + Druid 连接工厂 + 定时探活 + z-config 推送"
#    判据：gh repo view z-opc-foundation/z-dms → 返回仓库信息；git ls-remote 能连上

# 2) 推本仓（本机已 commit，无 remote）
cd /Users/zifang/workplace/ceo_workplace/z-opc-foundation/z-dms
git remote add origin git@github.com:z-opc-foundation/z-dms.git
git push -u origin main
#    判据：git ls-remote origin 列出 main 的 commit id，且与本地 HEAD 一致

# 3) 如需发 Maven Central（-Pcentral profile 休眠中）
mvn -Pcentral deploy
#    判据：central.sonatype.com 上能看到 z-dms / -core / -spring-boot-starter 的发布记录
#    ⚠️ 本轮**不发**：发中央属对外动作，需人工授权
#    注：z-dms-admin 是 standalone 宿主（不上中央），与 z-ctc-admin 同款口径
#        （maven.deploy.skip=true / exec.jar classifier）

# 4) 接真实 z-mist（生产口径的凭据解析）
#    宿主配置：z.dms.mist.enabled=true + z.dms.mist.host/port/app-name/app-secret/namespace
#    判据：在 z-mist 上建键 <group>/<key>，密文内容形如 {"username":"...","password":"..."}；
#          宿主登记同 credentialRef 的数据源 ⇒ 探活 UP 且日志里看不到任何口令
```

---

## 文档目录

本项目文档统一收口在 `_doc/` 下（八类固定编号表，桶按需存在）:

- [`_doc/001_arch/`](_doc/001_arch/) — 架构总览
- [`_doc/002_deploy/`](_doc/002_deploy/) — 部署运维与初始化 DDL（`init/`）
- [`_doc/003_script/`](_doc/003_script/) — 构建与发布脚本

## 📚 相关卡与文档

- `TASK-20261012-009` —— 数据源三套事实现读盘点（本仓的口径来源，lead 仓 `002_项目需求/001_特性需求/008_数据集成_z-dms_与_z-etl/notes.md`）
- `TASK-20261012-012` —— 形态 B 组织级 web 管控（**本仓已交付**：`z-dms-admin` + `_frontend/z-dms-suit`）
- `TASK-20261012-013` —— z-etl 仓骨架（z-dms 的第一个重度消费者）
- 需求 008 —— 数据集成域总纲（lead 仓 `002_项目需求/001_特性需求/008_数据集成_z-dms_与_z-etl/`）

---

<!-- z-opc-foundation-sibling-registry:v1 -->
<!-- z-opc-foundation-sibling-registry:v1 -->
## 🔗 兄弟仓全景（z-opc-foundation 组织）

本仓隶属于 [z-opc-foundation](https://github.com/orgs/z-opc-foundation/repositories) 组织——一人公司基座的全部自研件（现存 93 仓，含私有仓；口径 2026-12-30 实读 lead 兄弟仓清单）。
> 产品成线后迁出本组织的仓（z-biz-erp / z-biz-rpa 迁入 [z-biz](https://github.com/orgs/z-biz) 组织）不在本清单内；已退役仓（z-agent-proxy / z-kb / z-ontology）迁至 [z-trash](https://github.com/z-trash) 组织 archived 只读。总清单权威持有处在 [z-opc-foundation-lead](https://github.com/z-opc-foundation/z-opc-foundation-lead) `008_组织规范/005_兄弟仓清单.md`。

| 仓 | 一句话说明 |
|---|---|
| [z-agent](https://github.com/z-opc-foundation/z-agent) | 云端 Agent 平台的库与 starter——ReAct/Plan 实现 + 注册中心 + REST 网关 + 只读控制面 |
| [z-agent-kernel](https://github.com/z-opc-foundation/z-agent-kernel) | Agent 框架基座——消息/工具/记忆/provider/会话 SPI + 轻量默认实现（纯 POJO 无 Spring） |
| [z-arthas](https://github.com/z-opc-foundation/z-arthas) | 纯 z-util 生态的 Java 在线诊断工具（对标 Arthas；原名 arthas，2026-12-24 正名）——attach 运行中 JVM，watch/trace/stack/monitor/tt/jad/dump/redefine/mc/ext；1.5.0 纯反射接入 z-jvm guest VM |
| [z-asset](https://github.com/z-opc-foundation/z-asset) | 企业资产台账——实物设备全生命周期 + 域名/证书/许可到期提醒 |
| [z-beat](https://github.com/z-opc-foundation/z-beat) | 轻量服务端日志采集代理（Z-BEAT）——按 z-observer 帧协议采集上报，配 z-observer / z-olap 消费 |
| [z-biz](https://github.com/z-opc-foundation/z-biz) | 商务外壳域——客户/合同/票据/对账四聚合 |
| [z-boot](https://github.com/z-opc-foundation/z-boot) | Spring Boot Starter 聚合仓 + 版本权威（火车制）——唯一消费入口 z-boot-parent |
| [z-bot](https://github.com/z-opc-foundation/z-bot) | 本地 agent 应用——终端 CLI + HTTP/SSE web 控制台 + 多通道 gateway（飞书/钉钉/webhook） |
| [z-cache](https://github.com/z-opc-foundation/z-cache) | RESP2 协议兼容的分布式内存缓存——Java 8 + Netty，Redis 客户端零修改直连 |
| [z-camuda](https://github.com/z-opc-foundation/z-camuda) | 【已退役·归档】基于 Camunda 的工作流封装层（原 z-wf 改名，与现行 z-wf 无共同历史） |
| [z-chaos](https://github.com/z-opc-foundation/z-chaos) | 纯 z-util 生态的 Java 混沌工程/故障注入工具（对标 ChaosBlade 的 JVM 方法级注入面）——attach 运行中 JVM，不改代码不重启，对指定类/方法注入延迟/异常/返回空值/比例抽样故障，destroy/reset 秒级回滚字节码 |
| [z-cognition](https://github.com/z-opc-foundation/z-cognition) | 业务认知域/认知舱——术语/概念/证据链 + memory/kb/ontology 渐进式模块 |
| [z-community](https://github.com/z-opc-foundation/z-community) | 社区线——技术社区/学习专栏/市场资源（自 z-team-org-community 独立成仓） |
| [z-config](https://github.com/z-opc-foundation/z-config) | 分布式配置中心 + 服务注册中心（类 Nacos）——Netty 长连接推送 + React 控制台 |
| [z-coord](https://github.com/z-opc-foundation/z-coord) | 分布式协调基础层（Raft 共识 + MVCC KV + Lease + Watch + Txn + 选主/锁/服务注册 recipe）——对标 etcd/ZooKeeper 内核，z-opcs/z-rpc 已依赖 |
| [z-crm](https://github.com/z-opc-foundation/z-crm) | 客户关系管理（CRM）——客户/联系人/商机/跟进/线索/合同/回款/任务/工单 9 表 + 总览统计，一个依赖拿到全套 `/api/crm/**` 与 `/z-crm/*` 前端面 |
| [z-ctc](https://github.com/z-opc-foundation/z-ctc) | 4A 中心——认证/授权/账户/审计，多租户 JWT + SSO 跨子域 |
| [z-db](https://github.com/z-opc-foundation/z-db) | 自研 Java 17 嵌入式关系型数据库——SQL/索引/事务/WAL+快照持久化 + JDBC 驱动 |
| [z-depot](https://github.com/z-opc-foundation/z-depot) | 自研制品仓库——Maven/npm/OCI 镜像与通用制品托管，替代外部 Nexus（2026-12-30 建仓并推送骨架） |
| [z-dms](https://github.com/z-opc-foundation/z-dms) | 数据源管控底座——统一登记、统一建池、统一探活、变更统一推送 **（本仓）** |
| [z-docdb](https://github.com/z-opc-foundation/z-docdb) | 轻量嵌入式文档数据库（JSON 文档 + 过滤器 + 更新算子 + 二级索引 + 聚合）——存储引擎复用 z-util-kv，零第三方运行时依赖 |
| [z-env](https://github.com/z-opc-foundation/z-env) | 本地中间件与基础设施环境——31 个 docker-compose 场景 + make 一键运维 |
| [z-erp](https://github.com/z-opc-foundation/z-erp) | 进销存（ERP）全栈独立仓——物料/供应商/仓库/库存/采购/销售/退货/调拨/盘点 17 表 + 总览，出入库校验库存走事务回滚（⚠ 2026-11-18 旧 z-erp 迁入 z-biz 更名 z-biz-erp；本仓为 2026-12-19 同名重建新仓，与旧仓无共同历史） |
| [z-etl](https://github.com/z-opc-foundation/z-etl) | ETL 引擎——DataX 式线性作业 + Flink 式 DAG 流管道（键控状态/水位/窗口） |
| [z-ext](https://github.com/z-opc-foundation/z-ext) | Java 扩展点框架——@ExtPoint/@ExtImpl 运行期选实现，五档侵入方式 |
| [z-fms](https://github.com/z-opc-foundation/z-fms) | 新制造财务管理系统（FMS）——总账/凭证/科目/账簿/结账/应收应付/往来/资金/费用/成本/固定资产/工资/预算/发票税务/报表/分析/驾驶舱 16 域 + z-meta 元数据仓，`/api/fms/**` 与 `/z-fms/*` |
| [z-frontend-chart](https://github.com/z-opc-foundation/z-frontend-chart) | 平台共享图表包 @yuku123/z-frontend-chart——自研零依赖 Canvas 2D 引擎（16 类图型）+ ECharts 适配层 + ChartOption 契约（2026-12-19 自 z-frontend-render 隔离；0.3.0 图型大扩展） |
| [z-frontend-common](https://github.com/z-opc-foundation/z-frontend-common) | 全仓共享前端基座——AppLayout/LoginPage 等前端规范的唯一承载 |
| [z-frontend-markdown](https://github.com/z-opc-foundation/z-frontend-markdown) | Markdown 通用共享组件包（npm）——MarkdownLiveEditor/NoteMarkdown/MermaidBlock 单一真源 |
| [z-frontend-render](https://github.com/z-opc-foundation/z-frontend-render) | 平台共享前端渲染引擎——后端 schema 是唯一事实源，报表与低代码共用 |
| [z-graph](https://github.com/z-opc-foundation/z-graph) | 独立图数据库——MVCC 版本链存储 + OpenCypher 子集 + Bolt 风格协议 + React 控制台 |
| [z-gw](https://github.com/z-opc-foundation/z-gw) | 自研高性能 API 网关——Netty 手写运行时，Route/Predicate/Filter 模型可嵌 Spring Boot |
| [z-indexer](https://github.com/z-opc-foundation/z-indexer) | 【已抛弃·不克隆】代码索引服务——仓库注册表 + 定时重建索引 + 符号/调用链查询（CEO 2026-12-16 口径已抛弃，能力归 z-cognition 承接） |
| [z-introduce](https://github.com/z-opc-foundation/z-introduce) | 组织仓库展示站——全仓实测元数据汇总成可搜索静态站点 |
| [z-jvm](https://github.com/z-opc-foundation/z-jvm) | 用 Java 写的迷你 JVM——自研类加载 + 字节码解释器 + 宿主互操作；1.1.0 带 guest 诊断桥（可被 z-arthas attach 观测与热替换） |
| [z-kv](https://github.com/z-opc-foundation/z-kv) | 自研 Java 17 嵌入式有序 KV 引擎——LSM-Tree/WAL/SSTable/Bloom 过滤/快照/写批/分级压缩，零第三方运行时依赖（2026-12-30 建仓并推送；此前本地无 .git） |
| [z-laya](https://github.com/z-opc-foundation/z-laya) | 本地决策模型服务与语料/训练管理台——Jev 兼容的结构化判定（choice/score/noul 带概率），自养语料与模型（2026-12-30 建仓并推送；此前本地无 .git） |
| [z-lc](https://github.com/z-opc-foundation/z-lc) | 低代码平台——DB 驱动通用 CRUD 引擎 + 报表/模型设计框架 |
| [z-llm-agent](https://github.com/z-opc-foundation/z-llm-agent) | CLI Agent 服务化——把本机 CLI agent（CC/Hermes/Qoder 等）暴露成 OpenAI 兼容对话 API |
| [z-llm-gateway](https://github.com/z-opc-foundation/z-llm-gateway) | LLM 网关——OpenAI/Anthropic 双协议面 + 多 vendor 凭据池、限流与 token 记账 |
| [z-llm-msghub](https://github.com/z-opc-foundation/z-llm-msghub) | msgHub 中心消息路由——WebSocket 中心枢纽 + Agent 侧客户端 SDK |
| [z-mcp](https://github.com/z-opc-foundation/z-mcp) | MCP 服务端 + 上游聚合网关——Java 8 手写协议层，Spring Boot 自动装配 |
| [z-meta](https://github.com/z-opc-foundation/z-meta) | 元数据管理平台——租户/应用/接口清单登记 + @BizModel 业务模型采集 |
| [z-mill](https://github.com/z-opc-foundation/z-mill) | 资料磨坊——全格式文档转 Markdown/JSON/纯文本/HTML（对标 MinerU） |
| [z-mist](https://github.com/z-opc-foundation/z-mist) | KMS 分布式密钥/秘密管理平台——集中加密存储 + Netty 协议 + starter 嵌入 |
| [z-mq](https://github.com/z-opc-foundation/z-mq) | 自研分布式消息队列——NameServer+Broker+Store，形状对标 RocketMQ、自有 Netty 协议 |
| [z-msg](https://github.com/z-opc-foundation/z-msg) | 多通道消息 + WebSocket 实时下发基础设施——短信/邮件/站内信/Webhook/IM 平台 |
| [z-observer](https://github.com/z-opc-foundation/z-observer) | 可观测性域——指标/日志/链路 + 告警引擎 |
| [z-olap](https://github.com/z-opc-foundation/z-olap) | 自研 Java 17 嵌入式列式分析与日志数仓——时间分区/WAL/列式压缩段 + SQL 分析查询 + 保留与压缩 |
| [z-opc](https://github.com/z-opc-foundation/z-opc) | 一人公司统一后端+统一前端——单 JVM all-in-one 承载协作/Agent/RPA/交易/资产等业务域与自研中间件 |
| [z-opc-foundation-lead](https://github.com/z-opc-foundation/z-opc-foundation-lead) | 组织治理大脑——事实表、强制规范、跨仓工具集、新机器恢复钥匙（本清单权威持有处） |
| [z-opcs](https://github.com/z-opc-foundation/z-opcs) | 任务撮合/服务市场——用户付费发布诉求，持有者接单完成，金额自动瓜分 |
| [z-ops](https://github.com/z-opc-foundation/z-ops) | 个人公司运维平台——部署单元/镜像构建/WebShell/K8s 巡检 + Ops Agent 执行器 |
| [z-oss](https://github.com/z-opc-foundation/z-oss) | 对象存储服务——自持 local 后端 + aliyun/s3 对接层，starter 注入 OssTemplate |
| [z-product](https://github.com/z-opc-foundation/z-product) | 产品设计信息汇总仓（开发域 PM 工件） |
| [z-qa](https://github.com/z-opc-foundation/z-qa) | 步骤式 API 链路测试平台——用例/计划/执行/报告/质量看板（对标 TestRail·MeterSphere） |
| [z-rpc](https://github.com/z-opc-foundation/z-rpc) | Java 8 + Netty RPC 框架——微内核 + SPI 插件化，形状参照 Dubbo/gRPC |
| [z-rtc](https://github.com/z-opc-foundation/z-rtc) | 生产级实时音视频基础层（WebRTC 信令 + SDP/ICE 协商 + SFU 房间转发 + 媒体轨道模型）——对标 LiveKit/Janus 传输面，JDK 17 + Netty，与 z-voice-demo（ASR/TTS 对话）分工不重叠 |
| [z-schedule](https://github.com/z-opc-foundation/z-schedule) | 分布式任务调度中枢（对标 XXL-Job）——选主 + 时间环排期，starter 嵌入宿主 |
| [z-script](https://github.com/z-opc-foundation/z-script) | 多 DSL 脚本平台 + Mock 平台——沙箱执行/版本灰度/可注册 MCP Tool，starter 内嵌 |
| [z-search](https://github.com/z-opc-foundation/z-search) | 自研 Java 17 全文检索与分析引擎——ES 风格 REST API + 控制台 |
| [z-security](https://github.com/z-opc-foundation/z-security) | 安全线缝合层（原名 z-biz-security，2026-12-15 正名）——场景化策略注册 + 四段流水线缝合与拦截判定 |
| [z-security-audit](https://github.com/z-opc-foundation/z-security-audit) | 审计与合规留痕（数据安全线留痕段）——事件模型 + 哈希链 + 事件出口 SPI + 留存期策略（原 z-audit，2026-12-21 核实 org 内已更名） |
| [z-security-baseline](https://github.com/z-opc-foundation/z-security-baseline) | 终端基线合规引擎（终端安全线预防面）——规则库 + 只读探针 + 判定 + 评分 + 报告 + CLI |
| [z-security-cloud](https://github.com/z-opc-foundation/z-security-cloud) | 云安全态势与权限治理工作台（安全线云原生面）——CSPM 配置检查 + CIEM 权限治理 + 暴露路径 |
| [z-security-compliance](https://github.com/z-opc-foundation/z-security-compliance) | 安全合规与治理工作台（安全线编排系统）——等保2.0/ISO27001 控制项 → 跨仓证据 → 四态评估 + 差距分析 |
| [z-security-detect](https://github.com/z-opc-foundation/z-security-detect) | 端点检测引擎（终端安全线判别面）——规则库 + 条件求值 + 窗口阈值 + 告警抑制 |
| [z-security-forensics](https://github.com/z-opc-foundation/z-security-forensics) | 终端取证引擎（终端安全线复盘面）——证据链 + 时间线 + 可核验取证包 |
| [z-security-llm](https://github.com/z-opc-foundation/z-security-llm) | LLM 应用安全守卫与评测工作台（安全线 AI 攻击面）——四点位护栏 + 工具分级策略 + 红队评测 |
| [z-security-mask](https://github.com/z-opc-foundation/z-security-mask) | 脱敏与遮蔽引擎（数据安全线脱敏段）——按敏感命中位置遮蔽，策略即数据（原 z-mask，2026-12-21 核实已更名） |
| [z-security-network](https://github.com/z-opc-foundation/z-security-network) | 网络安全策略审计台（安全线网络面）——规则表审计 + 遮蔽/冗余 + 推断暴露面 + 分段合规 |
| [z-security-redteam](https://github.com/z-opc-foundation/z-security-redteam) | 紫队与检测覆盖度工作台（安全线红队侧）——威胁画像 + 假设 + 覆盖度 + 检测工程待办 |
| [z-security-response](https://github.com/z-opc-foundation/z-security-response) | 响应处置引擎（终端安全线动手面）——剧本 + 审批闸 + 执行器 + 回滚 |
| [z-security-secret](https://github.com/z-opc-foundation/z-security-secret) | 凭据泄露检测台（安全线 secret 扫描面）——规则 + 掩码指纹 + 白名单 + 准入闸（不存原文不验活） |
| [z-security-sense](https://github.com/z-opc-foundation/z-security-sense) | 敏感识别与分类分级引擎（数据安全线底座）——规则目录 + 可插拔识别器 + 分类分级（原 z-sense，2026-12-21 核实已更名） |
| [z-security-supplychain](https://github.com/z-opc-foundation/z-security-supplychain) | 软件供应链安全与准入工作台（安全线供应链面）——SBOM + 依赖漏洞 + 许可证 + 制品验签 + 准入闸 |
| [z-security-telemetry](https://github.com/z-opc-foundation/z-security-telemetry) | 终端采集与遥测引擎（终端安全线事实来源）——事件模型 + 5 类探测器 + 编排 + 去重 + NDJSON 导出 |
| [z-security-threatintel](https://github.com/z-opc-foundation/z-security-threatintel) | 威胁情报与狩猎工作台（终端安全线情报面）——IOC 库 + 导入校验 + 指标比对 + 狩猎 |
| [z-security-threatmodel](https://github.com/z-opc-foundation/z-security-threatmodel) | 威胁建模与风险评估工作台（安全线设计期）——DFD + STRIDE + 攻击树 + DREAD + 覆盖矩阵 |
| [z-security-vuln](https://github.com/z-opc-foundation/z-security-vuln) | 脆弱性管理工作台（安全线处置闭环）——漏洞/资产目录 + 状态机 + SLA + 例外到期 + 逾期复测 |
| [z-security-watermark](https://github.com/z-opc-foundation/z-security-watermark) | 水印引擎（数据安全线水印段）——显式文字/图片隐写/盲水印，三种技术成对「打+验」（原 z-watermark，2026-12-21 核实已更名） |
| [z-skill](https://github.com/z-opc-foundation/z-skill) | Skill 平台聚合器——归一化各家 Skill 形状，再按各家 API 形状发回 |
| [z-surl](https://github.com/z-opc-foundation/z-surl) | 短网址服务——短码生成/解析/命中统计，starter 一行集成 |
| [z-task](https://github.com/z-opc-foundation/z-task) | 任务协作平台——项目空间/看板/任务卡片（看板范式，对标 Trello·Teambition） |
| [z-team](https://github.com/z-opc-foundation/z-team) | 数字员工协同域——全栈独立仓，自 z-opc 毕业 |
| [z-trade](https://github.com/z-opc-foundation/z-trade) | 交易域独立仓——自 z-opc reactor 迁出 |
| [z-training](https://github.com/z-opc-foundation/z-training) | 培训线——课程/路径/考试/素材/视频/积分（自 z-team-org-learning 独立成仓并更名 training） |
| [z-tsdb](https://github.com/z-opc-foundation/z-tsdb) | 自研 Java 17 嵌入式时序数据库——标签索引/时间分区/WAL/列式压缩段 + 降采样聚合 |
| [z-util](https://github.com/z-opc-foundation/z-util) | 底层 Java 工具库——89 个模块 POM，Java 8/17 口径，按需引用按需升级 |
| [z-vector](https://github.com/z-opc-foundation/z-vector) | 自研 Java 向量数据库——嵌入式+可独立部署，ANN+Payload 过滤，兼容 Qdrant REST |
| [z-voice-demo](https://github.com/z-opc-foundation/z-voice-demo) | 语音链路 demo——流式识别→kernel LLM→流式 TTS→可打断 的契约验证实现 |
| [z-webide](https://github.com/z-opc-foundation/z-webide) | 企业级 WebIDE 后端——Git 仓/共享目录秒变 code-server 实例，全生命周期管理 |
| [z-wf](https://github.com/z-opc-foundation/z-wf) | 自研流程引擎——不依赖 Camunda/Flowable，定义层与运行时全自研 |
