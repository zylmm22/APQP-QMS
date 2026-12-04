# APQP 质量管理系统（二次开发版）

自 `resistor-qms`（Node.js + SQLite 单文件应用）迁移而来的 **Java 17/21 + Spring Boot 4 + Vue 3** 版本。
迁移规范见根目录上级的 `MIGRATION_PLAN.md`，本文记录**当前已落地状态**与**本机运行方式**。

---

## 1. 目录结构

```
apqp-qms/
├── backend/                     # Maven 多模块
│   ├── pom.xml                  # 父 POM：版本与依赖管理
│   ├── common/                  # 统一返回体 R、分页、基础实体、BigDecimal 精度工具
│   ├── system/                  # 用户 / 部门 / 角色 / 权限点（Sa-Token）
│   ├── flowable/                # Flowable 8 工作流封装（APQP 门径）
│   ├── core-tools/              # 五大工具核心，已落地 PFD（pfd/）、产品结构树（product/）、项目（project/）
│   └── boot/                    # 启动模块：全局配置、Flyway 迁移、打包成可执行 jar
├── frontend/                    # Vue 3 + TS + Vite + Element Plus
│   └── src/
│       ├── api/                 # Axios 封装与业务接口（system / project / pfd / product）
│       ├── components/          # 专用组件（SpcChart / QualityExcelSheet / BpmnViewer / ProcessFlowCanvas / PfdDesigner）
│       ├── layout/ router/ stores/ styles/
│       └── views/               # 登录、工作台、系统管理、组件联调、tools（PFD / 产品结构树）
├── start.cmd / start.ps1        # 统一启动入口（本地使用 / 开发 / 服务器部署）
└── scripts/                     # 构建与验证脚本（发布包会复用 start.cmd）
```

## 2. 技术栈与版本

| 层 | 选型 | 版本 |
|---|---|---|
| 后端 | Spring Boot | 4.1.2 |
| | MyBatis-Plus | 3.5.18（含 jsqlparser） |
| | Flowable | 8.0.0 |
| | Sa-Token | 1.46.0 |
| | EasyExcel / Commons Math | 4.0.3（归档，暂保留） / 3.6.1 |
| | Flyway | 12.4.0（Spring Boot 管理） |
| 数据库 | 开发 H2 文件库 / 生产 PostgreSQL 15+ | H2 2.5.252 / PG JDBC 42.7.14 |
| 前端 | Vue / Vite / TypeScript | 3.5 / 8.3 / TS 6 + TS 7 |
| | Element Plus / Pinia / Vue Router | 2.14.8 / 4.1 / 5.4 |
| | ECharts / bpmn-js / AntV X6 | 6.1 / 18.31 / 3.1 |
| | @dagrejs/dagre（PFD 自动布局） | 3.1.3 |

> 说明：前端 `vue-tsc` 使用 TypeScript 6 检查 Vue 文件，`tsc` 另用原生 TypeScript 7 检查 TypeScript 源码；
> Vite 8 使用 Rolldown，不再支持 `build.rollupOptions.output.manualChunks` 对象写法。

## 3. 开发环境（仅源码构建需要）

普通使用者不需要安装开发工具。构建 Windows 单机发布包时，开发电脑需要 Node.js 24、JDK 21（含 `jpackage`）和 Maven 3.9+；构建脚本会自动构建前端、打包后端并把 Java Runtime 一起放入发布目录。

## 4. 安装与部署

### 4.1 统一启动入口

所有启动方式都从同一个 `start.cmd` 进入。源码目录和发布包里各有一份，内容相同，按所在位置自动显示可用选项：

| 场景 | 操作 |
|---|---|
| 单机使用 | 双击 `start.cmd` → 选 `1` 本地使用 |
| 本地开发（前后端热更新） | 双击 `start.cmd` → 选 `2` 本地开发 |
| 服务器部署（Docker + PostgreSQL） | 双击 `start.cmd` → 选 `3` 服务器部署（需已安装 Docker） |
| 停止系统 | 双击 `start.cmd` → 选 `4`（发布包内为 `2`） |
| 重新构建单机发布包 | 源码目录 `start.cmd` → 选 `5`（旧包会先移到备份目录） |

`start.cmd` 先切换到自身目录，再调用 `start.ps1`。脚本根据同目录是否有 `APQP-QMS.exe` 区分源码和发布包。无参数时持续显示菜单，选 `0` 退出；带菜单编号时执行一次后退出。

**两个容易混淆的地方：**
- 源码菜单选 `1` 启动的是 `release/windows/APQP-QMS` 里的**现有发布包**，不会编译源码。要验证刚改的 Java/Vue 代码，选 `2`；要把改动交给单机用户，先选 `5` 重新打包。
- 开发模式会打开 Vite 登录页，但前端能显示不等于后端就绪。确认 `http://127.0.0.1:18081/actuator/health` 返回 `UP`，再通过 `http://127.0.0.1:3000` 登录并打开概览，才能验证前后端链路。单机版后端固定 `18080`，开发后端固定 `18081`，两者可以同时运行；`8080` 常被 Windows 的 Hyper-V/WSL 保留为动态排除端口，开发模式已不再使用。

### 4.2 Windows 单机版

1. 将发布目录中的 `APQP-QMS` 文件夹完整复制到本机固定位置，不要只复制其中某些文件。
2. 双击 `start.cmd`，选 `1` 启动系统；健康检查通过后会自动打开浏览器。
3. 首次登录：`admin` / `Admin@123`，登录后立即修改密码。

数据和日志分别保存在 `%LOCALAPPDATA%\\APQP-QMS\\data`、`%LOCALAPPDATA%\\APQP-QMS\\logs`。数据目录与源码开发库 `backend/boot/data` 完全分开。升级前先用 `start.cmd` 停止系统，备份整个数据目录，再替换应用文件；不要删除数据目录，也不要在启动过程中强制结束进程。

开发人员可在 Windows PowerShell 中运行 `scripts/build-release.ps1` 生成 `release/windows/APQP-QMS`，或在源码目录双击 `start.cmd` 选 `5`。构建机需要 Node 24、JDK 21、Maven 3.9+（Maven 未在 PATH 时会自动尝试 `%USERPROFILE%\.tools\apache-maven-*`，JDK 会尝试 Program Files 下的 jdk-21）；目标电脑不需要安装 Node、Maven 或 Java。`start.cmd 5` 会先把旧发布包移到 `APQP-QMS-backup-<时间>`，构建失败时自动恢复原包。构建完成后可运行 `scripts/verify-release.ps1` 对发布包做冒烟测试（独立端口绑定、健康检查、SPA 路由、静态资源、优雅关闭）。分发给其他电脑时，必须复制整个 `APQP-QMS` 发布文件夹。

### 4.3 公司服务器（Docker Compose 试点）

> **当前只适合隔离试点/验收，不可录入真实业务数据。** 已有 Flyway 历史迁移 V4/V6/V8/V10/V16/V18 会创建 RJ 示例项目及虚构的 PFMEA、控制计划、PPAP 和工厂布局；这是既有数据库迁移内容，本次不会改写迁移文件或自动清理记录。正式投用前必须另行设计并验证演示数据拆分及升级方案。另，依赖清单标注 Handsontable 为非商业/评估授权，商业部署前须先确认并满足其许可要求。

服务器需安装 Docker Engine 与 Compose Plugin，并配置公司认可的 HTTPS 反向代理。Compose 默认仅将应用绑定到服务器本机 `127.0.0.1`，不发布 PostgreSQL 端口；反向代理应以 HTTPS 对外，并将请求转发到 `http://127.0.0.1:8080`。不要直接通过公网 HTTP 暴露登录接口或 token。

在项目目录复制 `.env.example` 为 `.env`，替换数据库密码和初始管理员密码为两个不同的强密码，再启动（源码目录双击 `start.cmd` 选 `3` 也会检查 `.env` 并执行同样的 compose 命令）：

```bash
cp .env.example .env
```

```bash
docker compose up -d --build
```

首次启动会执行 Flyway 迁移并写入上述示例业务数据。管理员仅在账号不存在时创建；之后修改 `.env` 中的密码不会重置已存在账号。查看状态：

```bash
docker compose ps
```

停止应用但保留数据库：

```bash
docker compose down
```

不要使用 `docker compose down -v`，它会删除 PostgreSQL 持久卷。`.env` 含密码，不能提交到代码仓库；`.env.example` 只是模板。Linux 服务器还应限制 `.env` 文件权限：

```bash
chmod 600 .env
```

备份和演练恢复时，先从 Docker Desktop 查看 `postgres` 容器名，并将备份存放在仓库之外。下列命令在服务器 shell 执行，恢复示例写入独立测试库 `apqp_restore_test`，不覆盖正在使用的数据库：

```bash
docker compose exec postgres sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -f /tmp/apqp.dump'
```

```bash
docker compose cp postgres:/tmp/apqp.dump ./apqp.dump
```

```bash
docker compose cp ./apqp.dump postgres:/tmp/apqp.dump
docker compose exec postgres sh -c 'createdb -U "$POSTGRES_USER" apqp_restore_test && pg_restore -U "$POSTGRES_USER" -d apqp_restore_test /tmp/apqp.dump'
```

将备份文件移到仓库外的安全位置，并按公司策略加密和保留。演练恢复只验证数据库备份可读；不要把测试恢复库切换给应用。

**上线前检查（P0）：**

1. 复制 `.env.example` 为 `.env`，设置两个不同的强密码；把 `APQP_PILOT_ACK=demo-data-pilot-only` 作为已知晓演示数据风险的确认。
2. 在服务器上运行 `scripts/preflight-prod.ps1`；它会检查 `.env`、Docker/Compose、8080 端口、绑定地址和备份目录，输出 PASS/FAIL。
3. 首次启动后，用管理员登录 → 系统管理 → 项目管理；若看到“检测到演示项目 PRJ-RJ-001”，先备份数据，再点“查看 / 清理”，输入项目编号确认。清理后页面不再出现该提示。
4. 建议在录入业务数据前后分别运行 `scripts/backup-postgres.ps1`；恢复演练用 `scripts/restore-postgres.ps1` 还原到独立测试库，不覆盖正式库。
5. 首次登录或管理员重置密码后，系统会强制跳转修改密码；改完需重新登录。`APQP_PILOT_ACK` 只是人工确认，不是自动清理开关。

### 4.4 源码开发模式

双击源码目录的 `start.cmd` 选 `2`，会自动打开后端（18081）与前端热更新（3000）两个窗口；也可以分别运行 `scripts/dev-backend.cmd`、`scripts/dev-frontend.cmd`。Vite 使用 3000 端口并代理 `/api` 到后端 18081（可在 `frontend/.env.local` 里用 `VITE_API_TARGET` 覆盖）。此模式依赖 JDK 21、Maven、Node 24；数据写入 `backend/boot/data/apqp.mv.db`，与 Windows 单机包数据相互独立。端口不用 8080 是因为 Windows 的 Hyper-V/WSL 常把 8080 所在区段保留为动态排除端口，绑定会失败。

> 普通用户无需操作命令行，也不要直接运行开发启动脚本。

### 4.5 项目管理与管理员权限

在“系统管理 → 项目管理”维护后续 APQP 项目：

- **新建**：需要 `project.manage` 权限，管理员默认具备；创建者自动成为项目经理，并初始化 5 阶段、63 份空交付物、空白 DFMEA/PFMEA 和 PPAP 18 项，不复制示例项目内容。
- **系统级删除**：仅启用的 `admin` 角色可操作，`ALL` 数据范围或 `project.manage` 不等于管理员。只允许删除从未开始业务使用的新建空项目；演示项目及升级前无法证明没有历史的项目受保护。
- **业务保护**：一旦成功保存、同步、提交、审批或录入工具记录，项目永久视为已使用；清空表单或删除工具记录不能解除保护。项目删除采用逻辑删除，原编号继续占用，不能重复使用。
- **个人移除**：非管理员的“从我的列表移除”只为当前账号隐藏，数据和成员关系保留，不影响其他用户。打开“显示已隐藏”即可恢复；隐藏/恢复不会增加或撤销数据访问权限。
- **管理员自审**：启用的 `admin` 可以批准或退回本人提交的交付物；普通账号仍不可自审。待审批状态、必填、退回原因和质量门径检查对所有账号继续有效。

新增接口：`POST /api/projects`、`DELETE /api/projects/{id}`、`PUT /api/projects/{id}/visibility`（请求 `{ "hidden": true/false }`）；列表支持 `includeHidden=true`，仅补回当前账号原本有权访问的隐藏项目。

### API 速查（Phase 2 新增）

```
GET    /api/projects                         项目列表
GET    /api/pfd/flows?projectId=&mode=      流程图列表（INITIAL / PROCESS）
GET    /api/pfd/flows/{id}/canvas           画布数据（流程 + 工序 + 连线）
POST   /api/pfd/flows                       新建流程图
PUT    /api/pfd/flows/{id}                  修改流程图
POST   /api/pfd/flows/{id}/publish | withdraw   发布 / 撤回发布
POST   /api/pfd/flows/{flowId}/steps        新增工序（工序号留空自动生成，+10）
PUT    /api/pfd/steps/{id}                  修改工序
PATCH  /api/pfd/steps/{id}/position         拖动后保存坐标
DELETE /api/pfd/steps/{id}                  删除工序（连带删除其连线）
POST   /api/pfd/flows/{flowId}/links        新建连线
DELETE /api/pfd/links/{id}                  删除连线
GET    /api/product/tree?projectId=         产品结构树
POST   /api/product/nodes                   新增节点
PUT    /api/product/nodes/{id}              修改节点
DELETE /api/product/nodes/{id}              删除节点
```

> 写接口都需要 `pfd.edit` / `dict.edit` 权限点；`admin` 为通配 `*`。

## 5. Phase 1 已完成内容

- [x] **1.1 脚手架**：Spring Boot 4 多模块（common / system / flowable / core-tools / boot）+ Vue 3 + TS + Vite
- [x] **1.2 权限与组织架构**：`sys_user / sys_dept / sys_role / sys_user_role / sys_role_permission` 五张表；
      旧系统 `lib/perm.js` 的 **18 个角色、125 条权限点、8 个部门**由脚本生成 Flyway V2 种子数据，迁移前后完全一致
- [x] **1.3 Flowable + bpmn.js 联调**：引擎集成、流程部署/发起/任务查询与办理接口；前端 `BpmnViewer.vue` 可渲染并自适应缩放
- [x] 四大专用组件封装与联调页 `/system/components`
      - `QualityExcelSheet.vue`（Element Plus 只读表格：多层表头、只读列、空值提示）
      - `SpcChart.vue`（ECharts：UCL/CL/LCL 辅助线、判异点标红与原因提示）
      - `BpmnViewer.vue`（bpmn-js NavigatedViewer，只读）
      - `ProcessFlowCanvas.vue`（AntV X6：工序节点四类型配色、缩放自适应、节点点击）

### 已验证

| 项 | 结果 |
|---|---|
| `mvn -DskipTests package` | 通过，产物 `backend/boot/target/apqp-qms.jar` |
| `npm run build`（vue-tsc + vite） | 通过 |
| 启动 | Flyway V1→V2 迁移成功；Flowable 建表与流程部署成功；admin 自动创建 |
| 接口 | 未登录 401；登录返回 token / 角色 / 权限点；角色 18 条；部门树 8 条；用户分页 1 条；流程定义 `apqpGate` v1；发起流程后生成 1 条待办任务 |
| 浏览器 | 登录 → 工作台 → 组件联调页四个组件均正常渲染，控制台无新增错误 |

## 6. 关键技术决策（踩过的坑）

1. **Flowable 在可执行 jar 内无法做 BPMN XSD 校验**
   `flowable-bpmn-converter` 的 `BPMN20.xsd` 位于嵌套 jar（`...jar!/BOOT-INF/lib/xxx.jar!/...`），
   JDK 的 XSD 解析器无法解析其中的相对 import，报
   `src-resolve: 无法将名称 'extension' 解析为 'element declaration'`。
   **方案**：关闭 Flowable 自动部署（`flowable.check-process-definitions: false`），
   改由 `FlowableDeploymentBootstrap` 显式部署并调用 `disableSchemaValidation()`；
   Flowable 自身的流程语义校验仍保留。
   - `BpmnParseFactory` 这条路走不通：`ParsedDeploymentBuilder` 会用部署级设置覆盖解析器的校验开关。

2. **开发库不能用 H2 的 PostgreSQL 兼容模式**
   `MODE=PostgreSQL` 下 `identity` 语法不被接受，Flowable 建表脚本会失败。
   开发库改为 H2 原生模式；DDL 仍保持通用写法，生产直接切 PostgreSQL。

3. **Handsontable 已移除**
   早期版本用 Handsontable 做 Excel 预览；现改为 Element Plus 只读表格，依赖已卸载，
   不再有商业授权或 CSS 路径问题。`main.scss` 中残留的 `.handsontable` 选择器可忽略。

4. **X6 会直接改写容器元素的宽高**
   必须外层固定尺寸、内层交给 X6，否则 `autoResize` 与容器互相喂大，页面高度会涨到十几万像素。

5. **bpmn-js 渲染依赖 BPMNDI**
   只有语义节点没有 `bpmndi:BPMNDiagram` 时会报 `no diagram to display`。

6. **中文乱码只出现在 PowerShell 控制台**
   PowerShell 5.1 用 GBK 解码 UTF-8 日志；接口与数据库中数据正确（已用 UTF-8 解码核对）。
   另外 **PowerShell 5.1 按 GBK 解析无 BOM 的 UTF-8 脚本**，脚本里写中文会解析失败——
   自动化脚本一律用纯 ASCII。

7. **雪花 ID 必须序列化为字符串**
   主键是 19 位雪花号，超过 `Number.MAX_SAFE_INTEGER`；按数字下发时浏览器会丢精度，
   前端拿这个 id 再调接口就变成 404 或改错对象（实测 `DELETE /pfd/steps/…` 404 即源于此）。
   已加 `JacksonConfig` 全局把 `Long` 序列化为字符串，前端所有 id 类型改为 `string`。

8. **X6 不能用 `clearCells()` + 同 id 重加做刷新**
   在 `batchUpdate` 内清空再重建同一批 id，X6 会在 DOM 里留下重复的 SVG 视图（同 id 两份）。
   改为按 id 增量同步：先删多余 cell，再 add 缺失、就地改标签与样式。

9. **MyBatis-Plus 的 `strictUpdateFill` 不会覆盖已有值**
   从库里查出的实体 `updatedAt` 已有旧值，`strictUpdateFill` 判定非 null 就跳过，
   导致更新时间永远停在创建时间。`updateFill` 里改用 `metaObject.setValue` 强制覆盖。

10. **开发库不能加 `DATABASE_TO_LOWER=TRUE`**
    Flowable 启动时用 `DatabaseMetaData.getTables(catalog, schema, "ACT_GE_PROPERTY", ...)`
    探测 schema 是否已建，表名按大写传。H2 打开 `DATABASE_TO_LOWER=TRUE` 后表名存成小写，
    元数据探测大小写敏感、匹配不到 → Flowable 认为库是空的，再次建表撞上
    `Table "act_ge_property" already exists`，后端**第二次启动起必然失败**（表现为「登录不进去」）。
    现开发库连接串不带该参数，表名按 H2 默认大写。

## 7. Phase 2 已完成内容

- [x] **2.1 工艺流程图 PFD**
  - 表：`biz_process_flow`（INITIAL / PROCESS 两种模式）、`biz_process_step`、`biz_step_link`
  - 后端：流程 CRUD、工序增删改、坐标拖动保存、连线增删；发布 / 撤回发布；
        发布后锁定编辑，工序号同流程图内唯一，连线不得自连 / 跨图 / 重复
  - 前端 [`PfdView.vue`](frontend/src/views/tools/PfdView.vue) + [`PfdDesigner.vue`](frontend/src/components/PfdDesigner.vue)：
        拖拽工序类型到画布新建、拖动节点自动保存坐标、从连接桩拖出建立流向、
        点击节点在属性面板编辑（设备 / 工装 / 输入 / 输出 / 关键特性 / 控制方法）、
        工序清单表、发布与撤回、适应画布
- [x] **2.2 产品结构树 BOM**
  - 表：`biz_product_node`（系统 / 子系统 / 零件 / 特性四类节点，含特殊特性符号）
  - 后端：整树查询、增删改；根节点只能是「系统」；禁止挂到自己的子孙下；父子必须同项目
  - 前端 [`ProductTreeView.vue`](frontend/src/views/tools/ProductTreeView.vue)：
        树形展示 + 搜索过滤 + 就地新增下级 / 编辑 / 删除 + 节点统计
- [x] 演示数据：`V4__seed_phase2.sql`（RJ 系列项目、初始 / 过程两张流程图、14 个结构节点）

### Phase 2 验证结果

| 项 | 结果 |
|---|---|
| 后端构建 / 启动 | 通过，Flyway 迁移至 V4 |
| 前端构建（vue-tsc 严格） | 通过 |
| 接口正向用例 | 画布 8 工序 7 连线；投料创建工序自动编号 `080`；移动坐标落库；连线创建 |
| 接口负向用例（12 项） | 重复连线 / 自连 / 跨图 / 非法工序类型 / 非法模式 / 非法节点类型 / 系统节点当子节点 / 发布后改工序·加工序·加连线 —— 全部 HTTP 400；撤回发布后恢复可编辑 |
| ID 精度 | 新建 19 位 id、编辑、删除全部成功；`updatedAt` 随修改推进 |
| 浏览器 | PFD 画布渲染 9 节点 7 连线无重复 DOM；点击节点出属性面板；新增 / 删除 / 拖拽连线均成功；产品结构树 14 节点正常展示 |

## 8. Phase 3–7 已完成内容

### Phase 3：APQP 门径与交付物

- 表：`apqp_stage`（5 阶段）、`apqp_deliverable`（**63 项**，58 项必选）
- **门径硬性卡点**：本阶段全部 `is_required=1` 的交付物未「已批准」时，`POST /apqp/stages/{id}/review` 返回 400
  并列出阻塞清单；通过后自动把下一阶段置为「进行中」
- 交付物状态机：未开始 → 编制中 → 待审批 →（批准）已批准 /（退回）已退回；
  待审批、已批准状态下禁止编辑
- 前端 [`ApqpGateView.vue`](frontend/src/views/tools/ApqpGateView.vue)：五阶段步骤条、交付物表、门径评审弹窗；
  阶段切换写进地址栏 `?phase=N`，从表单页返回仍停在原来的阶段
- **交付物填写是独立页面**（[`DeliverableEditView.vue`](frontend/src/views/tools/DeliverableEditView.vue)，
  路由 `/apqp/deliverables/:id`），不再是弹窗：纸质表单内容多，弹窗里来回滚动很难用；
  独立页可整页打印，也方便把地址发给审批人

#### 交付物表单模板（schema 驱动）

交付物不是一段自由文本，而是按 AIAG 手册样式排布的**真实表单**（抬头 + 分区字段 + 明细表格 + 签署栏）。

- 模板放在 [`core-tools/src/main/resources/forms/`](backend/core-tools/src/main/resources/forms)，
  每阶段一个 JSON，共 **63 份**（phase1 14 / phase2 15 / phase3 14 / phase4 12 / phase5 8）：
  `{code, name, rev, standard, purpose, module?, sections[], sign, signRoles?}`
  - `sections[].type=fields`：`fields[{k,label,type,span,required,hint,options,defaultValue}]`，
    `type` 支持 text / textarea / date / number / select，`span` 为 12 栅格宽度
  - `sections[].type=table`：`columns[{k,label,width,type,options,fixed}]` + `rows`
  - `defaultRows`：把手册里的标准条目**预印在表上**，填写人只做判定；`fixed` 列只读，
    预置行里固定列的内容不计入「该行是否已填」
  - `requireAllRows`：逐行判定的清单每行都必须给出状态
  - `lockRows`：标准清单行数锁定，不允许增删，避免漏项或改动标准条目
  - 预印了标准条目的表单（共 31 份）：P1-01 目标 / 里程碑、P1-02 5T 差距、P1-04 可行性 9 个维度、
    P1-06 可靠性试验项、P1-08 五阶段活动、P1-09 产品保证风险项、P1-10 风险类别、P1-12 项目指标、
    P1-14 节点 1 评估项；P2-02 DVP&R 验证项、P2-03 设计评审检查项、P2-08 DFM/DFA 检查项、
    P2-14 分供方设计评审项、P2-15 节点 2 评估项；P3-06 检验项目、P3-07 包装层级、P3-09 MSA 研究类型、
    P3-11 质量体系要素、P3-13 分供方过程评审项、P3-14 节点 3 评估项；P4-05 材料试验项、P4-06 PPAP 18 项、
    P4-07 PSW 提交项、P4-08 AAR 外观项、P4-09 包装发运评价项、P4-10 样件类别、P4-12 节点 4 评估项；
    P5-02 反应计划触发条件、P5-04 年度复审维度、P5-07 节点 5 评估项、P5-08 绩效指标
  - `module`：该交付物由专用模块产出时给出跳转按钮（PFD / FMEA / CP / SPC / MSA / PPAP）
  - `signRoles`：默认 编制 / 审核 / 批准，PSW、AAR 追加「顾客代表」
- 数据落在 `apqp_deliverable.data_json`：`{"fields":{k:v},"tables":{k:[{col:v}]},"sign":{k:v}}`；
  `form_rev` 记录填写时用的模板版本，**升级模板不影响已填数据**
- 校验与完整度由 [`FormDataBinder`](backend/core-tools/src/main/java/com/apqp/tools/apqp/service/FormDataBinder.java) 统一计算：
  提交时必填字段为空 / 必填表格无有效行 → 400 并逐条列出缺项；列表页显示 `filled/requiredTotal` 与百分比
- 前端 [`FormRenderer.vue`](frontend/src/components/FormRenderer.vue) 按 schema 渲染成纸质表单样式
  （实线网格、必填红星、提示语、签署栏），预置清单行锁定增删并统计「已判定 N 行」；
  表格自带「序号」列时不再重复渲染行号；预览用 Element Plus 的列宽只作最小宽度，宽表在表格内部横向滚动
- 表单完整度：63 份模板全部至少有一项必填（字段或表格），不存在「一张空表就能提交」的交付物

#### 导出 Word / Excel（纸质归档）

`GET /api/apqp/deliverables/{id}/export?format=docx|xlsx`
（[`DeliverableExportService`](backend/core-tools/src/main/java/com/apqp/tools/apqp/export/DeliverableExportService.java)）

- **Word**：A4 横向，抬头 → 分区（字段转两列表格、明细转多列表格）→ 签署栏；字体宋体、表头浅灰底
- **Excel**：一张 sheet，标题行合并、分区标题灰底、字段「标签 | 值」两列、明细表带边框与表头底色；
  列宽按该表单最宽的分区动态取（10～12 列的 VOC、尺寸检验报告不会被截断）
- **模板未填的预置行也会打印**：归档件必须能看到被判定过的标准条目（如 PPAP 18 项）
- 文件名取 `编号_名称.扩展名`，走 `Content-Disposition` 的 RFC 5987 编码，中文名在浏览器里不乱码
- 入口：门径页每行「导出」下拉、表单页顶栏「导出 Word / 导出 Excel」；下载带 satoken
  （`window.open` 不会带请求头，走 fetch + Blob）

#### 交付物清单与手册对照（63 项）

按 AIAG APQP 第三版正文 + 附录 B 的 B-1…B-5 门径表补齐（迁移脚本 `V13__add_missing_deliverables.sql`）：

| 阶段 | 项数 | 本版新增 |
|---|---|---|
| P1 策划和定义 | 14 | 产品保证计划、风险评估与缓解计划、变更管理日志、APQP 项目指标、供应商采购与准备就绪、**节点 1 批准表** |
| P2 产品设计和开发 | 15 | DFM/DFA 与可服务性、工程规范清单、材料规范清单、特殊特性确认、量具与试验设备要求、原型样件控制计划、分供方设计评审、**节点 2 批准表** |
| P3 过程设计和开发 | 14 | 平面布置图、产品/过程质量体系评审、初始过程能力研究计划、分供方过程评审、**节点 3 批准表** |
| P4 产品和过程确认 | 12 | 包装评价与发运试验、初始生产样件与标准样件、过程监控与目视辅助、**节点 4 批准表** |
| P5 反馈评定和纠正措施 | 8 | 经验教训、**节点 5 批准表**、顾客满意度与交付绩效 |

条件性交付物标为非必选，不阻塞门径：P2-13 原型样件控制计划、P2-14 分供方设计评审、
P3-13 分供方过程评审、P4-08 AAR、P5-08 顾客满意度。

### Phase 4：FMEA 七步法 + 控制计划

- 表：`ap_matrix`（1000 格）、`fmea_header` / `fmea_structure` / `fmea_row` / `fmea_action`、
  `control_plan` / `cp_row`
- **AP 是查表不是 RPN**：[`ApMatrix`](backend/core-tools/src/main/java/com/apqp/tools/fmea/ApMatrix.java)
  按 AIAG-VDA 规则分档，启动时由 `ApMatrixBootstrap` 补齐缺失格（已存在的不覆盖，便于按手册原表校正）
- **发布卡点**：AP=H 的分析行必须填写「处置决定（降低 / 接受 / 转移）」，否则 `publish` 返回 400
- **CP 一键自动映射**：PFMEA 行 × PFD 工序匹配生成 CP 行，幂等；人工改过的行打 `manual_override=1`
  标记，再次映射时不覆盖
- 抽样结构化：`sample_size / freq_value / freq_unit / freq_trigger` 四列（不用「按需要」这类不可稽核写法）
- 前端：[`FmeaView.vue`](frontend/src/views/tools/FmeaView.vue)（按结构节点分组、缺口显式标注「该结构尚未做失效分析」）、
  [`ControlPlanView.vue`](frontend/src/views/tools/ControlPlanView.vue)（表格 / Excel 双视图）

### Phase 5：PPAP 与 Excel 导出

- 表：`ppap_submission`、`ppap_element`（18 项）、`ppap_package`
- 提交等级 1–5 决定必交项（`is_required` + `min_level` 双条件）；未齐时提交与打包都返回 400 并列缺项
- 打包内容：控制计划 xlsx、PFMEA xlsx、PPAP 要素清单 xlsx、`manifest.json`（逐文件 SHA-256）、`README.txt`，
  整体打 ZIP 并记录 ZIP 的 SHA-256
- EasyExcel 模板：[`CpExcelRow`](backend/core-tools/src/main/java/com/apqp/tools/excel/CpExcelRow.java)、
  [`FmeaExcelRow`](backend/core-tools/src/main/java/com/apqp/tools/excel/FmeaExcelRow.java)、`PpapExcelRow`
- 前端 [`PpapView.vue`](frontend/src/views/tools/PpapView.vue)：等级切换、18 项状态维护、打包结果与哈希展示、
  带登录态的 Blob 下载

### Phase 6：SPC 与 MSA

- 表：`spc_measurement` / `spc_subgroup`、`msa_study`
- **SPC**（[`SpcCalculator`](backend/core-tools/src/main/java/com/apqp/tools/spc/SpcCalculator.java)）：
  X̄-R 与 X̄-S，UCL/CL/LCL、组内 σ（R̄/d2、S̄/c4）、Cp/Cpk/Pp/Ppk、8 条判异规则
  （[`WecoRules`](backend/core-tools/src/main/java/com/apqp/tools/spc/WecoRules.java)）
- **MSA**（[`GrrCalculator`](backend/core-tools/src/main/java/com/apqp/tools/msa/GrrCalculator.java)）：
  均值-极差法 GR&R、%EV/%AV/%GRR/%公差、ndc、10/30 判定
- **精度约束**：全链路 BigDecimal；**中间计算保留 20 位有效数字，只有输出才取 4 位小数**。
  早期版本在中间步骤就取整，导致 Cpk 偏差 0.004、ndc 差 1 —— 这个问题是 Phase 7 回归测试抓出来的
- 前端：[`SpcView.vue`](frontend/src/views/tools/SpcView.vue)（ECharts 控制图 + 判异标红 + 能力指数）、
  [`MsaView.vue`](frontend/src/views/tools/MsaView.vue)（3×3×10 数据录入 + 试算 + 历史研究）

### Phase 7：旧库迁移与精度回归

- `node .migration/extract-legacy.js` → 从 `resistor-qms/data/qms.db` 导出 JSON 到 `apqp-qms/legacy-export/`
- `POST /api/migration/import` → 按自然键幂等导入（项目 / PFD / FMEA / CP / SPC / MSA）
- `GET /api/migration/regression` → 用旧 JS 引擎的**未取整原值**做基准，校验新引擎按 4 位发布后完全吻合
- 旧库未映射的 43 张表（交付物模板、检具台账、供应商、审计等）在导入报告中显式列出，不静默丢弃

### Phase 3–7 验证结果

| 项 | 结果 |
|---|---|
| 全阶段验收（`verify-all.ps1`） | **36 项全部通过**：门径卡点 / AP 查表 / CP 映射幂等 / 人工覆盖保护 / SPC 能力 / GR&R / PPAP 打包 |
| 精度回归（`verify-phase7.ps1`） | **12 项全部通过**，Cpk、σ、GR&R、%GRR、ndc 与旧引擎 4 位小数完全一致 |
| 旧库导入 | 项目 1、控制计划 2、FMEA 2 份、MSA 6 项；二次导入无重复（幂等） |
| Excel / ZIP 下载 | 控制计划 xlsx 4486 字节、PPAP ZIP 12941 字节，Content-Type 与文件名正确 |
| 浏览器 | 门径页 / FMEA / CP / SPC（控制图 UCL·CL·LCL 完整显示）/ MSA（试算出 11.14% 条件接受）/ PPAP（打包出 5 个文件）均正常 |

## 9. 2026-11 改造（12 项）

| # | 改造 | 落地位置 |
|---|---|---|
| 1 | **平面布置图**：上传 PNG/JPG/SVG 底图，鼠标拖框标注热区，点热区在抽屉维护部门 / 设备信息 | [`FloorPlanView.vue`](frontend/src/views/tools/FloorPlanView.vue)、`biz_floor_plan` / `biz_floor_marker` |
| 2 | **密码策略统一 6 位**：新建、修改、重置走同一条 `ensurePasswordLength` | [`SysUserService`](backend/system/src/main/java/com/apqp/system/service/SysUserService.java) |
| 3 | **控制计划行弹窗改两列分块**（工序归属 / 被控特性 / 控制方法 / 抽样与反应）；全局 `label-width` 统一 96px | [`ControlPlanView.vue`](frontend/src/views/tools/ControlPlanView.vue) |
| 4 | **产品结构树改左树 + 右详情卡片**，右侧不再留白 | [`ProductTreeView.vue`](frontend/src/views/tools/ProductTreeView.vue) |
| 5 | **PFD 解开拖拽**、改用 Dagre 自动布局（横向 / 纵向可切），四类工序图标 | [`PfdDesigner.vue`](frontend/src/components/PfdDesigner.vue)、`@dagrejs/dagre` |
| 6 | **权限点全中文**并按「单份交付物 × 查看/编制/审批」细化；角色弹窗用只读穿透树（角色 → 用户 / 权限），不再画连线 | [`RoleView.vue`](frontend/src/views/system/RoleView.vue)、[`PermissionCatalogService`](backend/core-tools/src/main/java/com/apqp/tools/apqp/service/PermissionCatalogService.java) |
| 7 | **SPC 只从「已批准」的 CP 同步监控项**；补齐 X-MR 与 P/NP/C/U 计数型控制图；数值接口对计数型显式报错 | [`SpcService`](backend/core-tools/src/main/java/com/apqp/tools/spc/service/SpcService.java)、[`AttributeCalculator`](backend/core-tools/src/main/java/com/apqp/tools/spc/AttributeCalculator.java) |
| 8 | **公司级量具台账**（含校准临期预警），项目 MSA 从台账选量具；**ANOVA 法 GR&R** 含平方和 / 均方 / F / P 完整方差分析表 | [`GaugeLedgerView.vue`](frontend/src/views/tools/GaugeLedgerView.vue)、[`GrrAnovaCalculator`](backend/core-tools/src/main/java/com/apqp/tools/msa/GrrAnovaCalculator.java)、`msa_gauge` |
| 9 | **PPAP 导出前置门禁**：P1–P3 必选交付物未全部批准归档时，导出与打包锁定，只保留只读预览与打印 | [`PpapService.gate`](backend/core-tools/src/main/java/com/apqp/tools/ppap/service/PpapService.java) |
| 10 | **部门平级化**，去掉上下级层级，新增「分管副总」关联 | `V14`、[`DeptView.vue`](frontend/src/views/system/DeptView.vue) |
| 11 | **下线「组件联调」菜单**与路由 | `AppLayout.vue`、`router/index.ts` |
| 12 | **打印规范**：FMEA / CP 锁 A4 横向，PSW / 报告 / 表单锁 A4 纵向，打印时隐去菜单与操作栏 | [`main.scss`](frontend/src/styles/main.scss) 的 `@page portrait/landscape` |

### 关键设计取舍

- **PFD 的拖拽与自动布局**：第一版取消拖拽，是因为两者同时开启会互相覆盖；第二版改成
  「自动排列"是显式动作、拖动是默认行为」——拖动立即回写坐标，点一次自动排列才按连线重排，
  两者不再争夺同一个坐标。工序顺序的真相仍是连线，坐标只是它的一个视图。
- **权限点为什么细化到单份交付物**：原先只有 `doc.edit` / `doc.approve` 两个粗粒度点，无法表达
  「质量能批 PSW 但不能改设计输入」。判定规则是「单份权限 或 粗粒度权限」任一命中，
  老角色不用重配即可继续工作。
- **SPC 为什么只同步已批准的 CP**：草稿阶段的工序还在改，同步进来会让控制图对应一个不存在的工艺。
  同步按「工序号 + 过程特性」幂等匹配，已存在的监控项只补规格限，不动已采数据。
- **PPAP 门禁**：PPAP 是前几个阶段成果的汇总，前面没批就导出，等于给空壳 PSW 盖章。

## 10. 2026-11 第二轮修订（5 项）

回应开发修订文档（`开发修订.docx`）：

| # | 修订 | 落地位置 |
|---|---|---|
| 1 | **SPC 报告导出 + Excel 临时分析**：控制图报告出 Word / Excel（A4 纵向归档）；新增独立页面「Excel 临时分析」，上传 xlsx / xls / csv 直接算控制图与能力指数，**不落库** | [`SpcExportService`](backend/core-tools/src/main/java/com/apqp/tools/spc/export/SpcExportService.java)、[`SpcAnalyzeService`](backend/core-tools/src/main/java/com/apqp/tools/spc/service/SpcAnalyzeService.java)、[`SpcAnalyzeView.vue`](frontend/src/views/tools/SpcAnalyzeView.vue) |
| 2 | **公司级 MSA 计划**：量具台账点「加入 MSA 计划」下发任务；项目 MSA 页可「带入」，研究保存后自动回写计划（状态→已完成、挂上项目与研究） | `msa_plan`、[`MsaPlanService`](backend/core-tools/src/main/java/com/apqp/tools/msa/service/MsaPlanService.java) |
| 3 | **菜单统一为下拉**：原「APQP 阶段门径」改为一级折叠菜单「APQP 阶段」，下挂 P1–P5 五个阶段，点哪个进哪个阶段 | `AppLayout.vue`、[`ApqpGateView.vue`](frontend/src/views/tools/ApqpGateView.vue) 的 `?phase=` 跟随 |
| 4 | **平面图改为空白画布手绘**：取消底图上传；矩形可选实线（实墙）/ 虚线（无隔墙）/ 点线；支持连线 + 箭头表示产品流转；图元可拖动、双击改信息 | [`FloorPlanView.vue`](frontend/src/views/tools/FloorPlanView.vue)、`biz_floor_marker.shape/line_style/x2/y2/arrow`（V17） |
| 5 | **PFD 恢复自由拖动 + 多种排列 + 连线不被块图遮挡**：自动排列改为显式按钮（横向 / 纵向 / 反向横 / 反向纵四向），拖动节点松手即存坐标；连线改正交路由、出线口随方向换边 | [`PfdDesigner.vue`](frontend/src/components/PfdDesigner.vue) |

### 这一轮的设计取舍

- **临时分析为什么不落库**：来料批、试产批的判断只用一次，建监控项反而污染长期控制图；
  需要留痕时再走「建监控项 → 导入子组」的正规路径。
- **模拟数据为什么只在临时分析里**：正式监控项只接收实际录入/上传的数据；模拟样本不落库、
  结果带 `SIMULATED` 来源标记，不能作为实测记录或导出为归档报告。
- **新库不再预置 SPC/MSA 演示结论**：SPC 演示改走临时分析；MSA 演示研究只在 dev profile
  按需写入，单机 desktop 与生产 prod 都不再生成，避免正式看板混入并非实测的记录。
- **CP 为什么要另存数值规格**：“规格/公差”（如“目标 ±1%”）是文本，无法直接算 Cp/Cpk。
  控制计划的 SPC 区新增目标值 / LSL / USL 数值字段，同步时带入监控项并补齐已有项；
  文本继续用于展示和导出，系统不猜测解析百分比公差。
- **MSA 计划为什么在台账下发、项目回写**：量具是公司资产，计划由计量室统一发起；
  研究数据在项目里采集，两边用「量具 + 特性」匹配认领，避免公司层面重复建计划。
- **量具为什么要单独的单位字段**：量程上下限在台账里是数值，没有单位就无法表达
  “1 Ω ~ 10 kΩ”；单位随类型选择（长度 mm、质量 kg、电学 Ω 等），上下限共用同一单位。
  GR&R 只用研究自身的公差和测量数据，量程/单位/分辨力不参与计算。
- **平面图为什么去掉底图**：底图来自 CAD 截图，尺寸与比例不受控，热区对不上；
  改成空白画布手绘后，线型本身承载了「有墙 / 无墙」的信息，还能画出产品流转。
- **X6 必须关 `async`**：X6 3.x 默认把视图更新排进 `requestAnimationFrame`，
  标签页在后台或画布还没排版时 rAF 不触发，模型有数据但画布空白；同步渲染后稳定。

### 验证

- `verify-v17.ps1` **36/36**：平面图 3 类图元 + 线型/箭头/端点校验、MSA 计划下发与回写、
  研究删除后计划退回、SPC 报告 docx/xlsx 导出、CSV 临时分析（计量 + 计数）、临时分析不落库
- `verify-all.ps1` **38/38**、`verify-v14.ps1` **36/36**（平面图段已同步到新模型）
- `vue-tsc --noEmit` 0 错误、`vite build` 通过

## 11. 2026-11 第三轮修订（A 批，7 项）

回应《开发修订计划-第二版》。B 批（PFD 截图识别、DFMEA 结构识别、PFMEA 映射、FMEA 七步法重构）留待下一轮。

| # | 修订 | 落地位置 |
|---|---|---|
| 1 | **平面图：折线 + 复制多个 + 内置图元图标**；顺带修好「连线点不中、拖不动、删不掉」（连线层原来是 `pointer-events:none`），并补上文本图元入口 | [`FloorPlanView.vue`](frontend/src/views/tools/FloorPlanView.vue)、[`floorSymbols.ts`](frontend/src/components/floorSymbols.ts)、`POST /api/floor/plans/{id}/markers/batch`、`biz_floor_marker.points_json/icon_key`（V19） |
| 2 | **SPC 模拟数据 / 子组面板 / 显示位数**：按「规范限 + 目标 Cpk」反推 σ 生成正态数据，可插入判异点；子组明细默认收起、展开才拉数据；显示位数按设备分辨率推导，也可手填覆盖；补上监控项编辑接口（规格限建好后终于能改） | [`SpcView.vue`](frontend/src/views/tools/SpcView.vue)、[`SpcChart.vue`](frontend/src/components/SpcChart.vue)、`SpcService.simulate/updateMeasurement`、`spc_measurement.resolution/decimal_places`（V19） |
| 3 | **SPC 报告加控制图**：Word 补 A4 纵向纸张并嵌入两张控制图 PNG；Excel 改成真实数值 + `AVERAGE/MAX-MIN` 公式 + 原生折线图（数据 + UCL/CL/LCL 四条系列），改一个观测值图表就跟着变；两版章节顺序一致 | 新增 [`SpcChartRenderer.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/export/SpcChartRenderer.java)（JDK Java2D 绘图，不引新依赖）、[`SpcExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/export/SpcExportService.java) |
| 4 | **MSA：页面重排 + 参数化演示数据 + 两套导出**：研究表单上移、历史研究置底、公司级计划默认折叠；演示数据按「基准值 + 公差 + 目标 %GRR」反推；新增 GR&R 报告与 MSA 计划导出（签批栏 + 1–12 月 ●/○ 矩阵） | [`MsaView.vue`](frontend/src/views/tools/MsaView.vue)、新增 [`MsaCharts.vue`](frontend/src/components/MsaCharts.vue)、[`MsaExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/msa/export/MsaExportService.java)、[`MsaChartRenderer.java`](backend/core-tools/src/main/java/com/apqp/tools/msa/export/MsaChartRenderer.java) |
| 5 | **MSA 统计图**：均值图 / 极差图 / 变差分量 / 交互作用图，试算与查看历史研究都渲染，并写进导出报告；删掉页头那句没用的技术描述 | 同上 |
| 6 | **PPAP 就绪检查**：原来的两块色块合并成一卡两行（前置交付物 / PPAP 要素），各自口径写在 tooltip 里；`submit` 也补上 gate 校验，与打包口径一致 | [`PpapView.vue`](frontend/src/views/tools/PpapView.vue)、`PpapService.submit` |
| 7 | **控制计划 SPC 开关**：行编辑里加「应用 SPC」，展开后给控制图类型、自动拼出的抽样要求与规范要求；同步 SPC 时只取勾选的行，控制图类型按行带过去 | [`ControlPlanView.vue`](frontend/src/views/tools/ControlPlanView.vue)、`SpcService.syncFromControlPlan`、`cp_row.spc_applied/spc_chart_type/spc_note`（V19） |

### 这一轮的取舍

- **PPAP 两块提示不是重复**：红块查 `apqp_deliverable`（P1–P3 必选交付物是否全部批准），
  黄块查 `ppap_element`（18 项要素在本等级下是否完成），两者互不推导，四种组合都合法。
  但并列显示确实冗余，所以合成一张「就绪检查」卡，口径写进 tooltip。
- **平面图连线为什么之前不能点**：整层 SVG 是 `pointer-events:none`，只有画布容器接事件。
  改成线元素单独 `pointer-events: stroke`，绘制其它图元时再关掉，两边不抢事件。
- **MSA 演示数据为什么留 25% 余量**：AV 的估计式会放大一点测量变差，按目标值满打满算，
  抽样后很容易顶到目标之上、判定从「接受」掉到「条件接受」。
- **图为什么用 Java2D 而不是图表库**：报告只需要点线 + 三条控制限 + 判异标红，
  引 JFreeChart 会多几 MB 依赖还得管字体冲突；Java2D 一行依赖不加，字体按系统可用列表挑中文字体。

### 验证

- `vue-tsc --noEmit` 0 错误、`mvn -DskipTests package` 通过、Flyway V19 迁移成功
- `verify-batch-a.ps1`：SPC docx（含 2 张图）与 xlsx（50 个公式 + 原生 lineChart）、
  MSA 研究报告 docx（4 张图）/xlsx、MSA 计划 docx（●/○ 矩阵与签批栏）/xlsx 全部可下载并能打开
- 浏览器走查：SPC 目标 Cpk 1.33 生成 25×5 数据 → Cpk 1.41；显示位数改 2 后表格与图表同步；
  MSA 目标 %GRR 10 生成数据 → 实测 8.2%（ndc 17，接受）；控制计划勾 3 行、取消 1 行 → 同步新增 3、跳过 1；
  平面图折线可画可拖可删、复制、图标可选

## 12. 2026-11 第三轮修订（B 批，4 项）

| # | 修订 | 落地位置 |
|---|---|---|
| 1 | **PFD 截图描点建工序**：上传图纸/手绘截图当画布底图，工具条「描点建工序」→ 点画布任意位置 → 输入名称即落一道工序（编号仍由系统按顺序生成）；底图按需单独取，列表与画布响应不带 | [`PfdDesigner.vue`](frontend/src/components/PfdDesigner.vue)、[`PfdView.vue`](frontend/src/views/tools/PfdView.vue)、`biz_process_flow.image_data`（V20）、`PUT /api/pfd/flows/{id}/image` |
| 2 | **DFMEA 结构图描点**：上传产品结构图/示意图，点图上任意位置新建结构节点，节点按百分比坐标钉在图上；结构树与图上标记双向可见 | [`FmeaView.vue`](frontend/src/views/tools/FmeaView.vue)、`fmea_header.structure_image` + `fmea_structure.pos_x/pos_y`（V20）、`/api/fmea/structure-image` |
| 3 | **PFMEA ← PFD 一键映射**：选一张过程流程图，把工序搬成「过程项 → 过程步骤」两层结构，功能取工序输出、要求取关键特性；按来源工序幂等，重复点不会重复建 | `FmeaService.structureFromPfd`、`fmea_structure.step_id`（V20）、`POST /api/fmea/structures/from-pfd` |
| 4 | **FMEA 七步法重构**：页面按手册 7 个步骤分页签（规划准备 / 结构 / 功能 / 失效 / 风险 / 优化 / 结果文件）；补齐第 1 步 5T、第 3 步功能与要求分列、第 6 步建议措施与措施后 S/O/D 重评；导出改成 AIAG 推荐表的 30 列，PPAP 打包与页面导出共用同一套列 | [`FmeaView.vue`](frontend/src/views/tools/FmeaView.vue)、[`FmeaExcelRow.java`](backend/core-tools/src/main/java/com/apqp/tools/excel/FmeaExcelRow.java)、新增 [`FmeaExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/fmea/export/FmeaExportService.java)、`GET /api/fmea/export` |

### 这一轮的取舍

- **识别为什么先做描点而不是 OCR**：截图里的工序命名因厂而异（「成膜」「镀膜」「真空溅射」都可能指同一道），
  猜错比不认更费事；描点一次几十秒，结果 100% 可控。真实需要自动识别时，把同一批截图交给视觉模型，
  再按同一套结构落库即可，接口不用改。
- **七步法为什么不分表**：七个步骤读的是同一份结构树与分析行，只是视图不同；
  分表会让「改了结构、功能对不上」成为常态。所以只补字段（`plan_*`、`requirement`、`action_*`、`post_*`），不拆表。
- **措施后 AP 为什么要重算而不是手填**：手填会与矩阵脱节；服务端在保存时按措施后 S/O/D 重新查表，
  前端只做预览，与主 AP 同一套口径。

### 验证

- `vue-tsc --noEmit` 0 错误、`mvn -DskipTests package` 通过、Flyway **V20** 迁移成功
- `verify-batch-b.ps1`：PFMEA / DFMEA 导出的 30 列表头齐全（A→AD）、结构 1/2/3 与功能 1/2/3 由父链回推正确、
  措施与措施后 S/O/D 落表；`POST /fmea/structures/from-pfd` 对「过程流程图」映射 8 道工序，
  对空流程图按预期返回 400 提示
- 浏览器走查：七步页签齐全；第 1 步 5T 可保存；第 3 步功能/要求行内编辑生效；
  第 4/5/6 步按结构路径分组、AP 与措施后 AP 显示正确；结构图上传后点位置建节点并钉在图上；
  PFD 上传截图后「描点建工序」在点击处生成工序

## 13. 2026-11 第三轮修订（第三版反馈，4 项）

| # | 修订 | 落地位置 |
|---|---|---|
| 1 | **判异规则修正 + 正态性检验**：规则 2/3 由 9 点/6 点改为 AIAG 手册的 7 点；**一段连续点只报一次并给出起止区间**（原来每个滑动窗口都报，15 点分层被报成十几条，判异数量虚高）；新增 Anderson–Darling 正态性检验，页面与报告都显示 A²/p/结论，偏离时明确提示 Cpk 仅供参考 | [`WecoRules.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/WecoRules.java)、新增 [`NormalityTest.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/NormalityTest.java)、[`SpcView.vue`](frontend/src/views/tools/SpcView.vue) |
| 2 | **平面图折线断点修复**：画折线期间旧图元（区域/设备框）的 `@dblclick.stop` 会吃掉双击事件，折线永远结束不了；绘制态下所有图元统一 `pointer-events:none`；双击产生的重复顶点自动合并（<0.5% 距离） | [`FloorPlanView.vue`](frontend/src/views/tools/FloorPlanView.vue) |
| 3 | **SPC 报告版式**：Word 里控制图宽度由写死 620pt 改为按版心 470pt（A4 纵向 21cm 减 4cm 页边距），不再冲出右边距；Excel 由两张 sheet 合并为**一张**，抬头 → 基本信息 → 控制图参数 → 控制图 → 子组数据 → 能力 → 判异 → 正态性 → 签署，A4 纵向一页宽打印 | [`SpcExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/export/SpcExportService.java) |
| 4 | **全部导出统一版式**：新增 `ExportKit` 统一标题/章节/表头/正文/签署五类角色与 A4 打印参数；交付物表单、SPC、MSA、CP、PFMEA 全部改用它；EasyExcel 清单导出也补上同样的表头底色、边框与 A4 一页宽。**用真实 Word / Excel 逐个打开 63 份交付物 + 各报告共 134 个文件验证**：0 打不开、0 图片溢出页边距、0 非 A4 | 新增 [`ExportKit.java`](backend/core-tools/src/main/java/com/apqp/tools/export/ExportKit.java)、[`ExcelExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/excel/ExcelExportService.java)、[`DeliverableExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/apqp/export/DeliverableExportService.java)、[`MsaExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/msa/export/MsaExportService.java) |

### 这一轮的取舍

- **判异为什么按「事件」而不是按「点」报**：规则 7（连续 15 点在 ±1σ 内）每个滑动窗口都会命中，
  一段 15 点会报 15 条，判异数从「1 处」变成「十几处」，用户看到的「37 处判异」大部分是同一段。
  现在一段只报一条并标出 `第 a–b 点`，图上整段标红。
- **正态性为什么必须做**：Cp / Cpk / Pp / Ppk 的公式、±1σ/±2σ 的判异区间都以正态为前提。
  不做检验就报「能力达标」，等于在前提不成立时给出结论。现在偏离正态会同时出现在页面的诊断清单和报告里。
- **MSA 计划为什么改成横向**：1–12 月矩阵有 13 列，纵向 A4 必然挤成一团。

### 验证

- `vue-tsc --noEmit` 0 错误、`mvn -DskipTests package` 通过
- **Office 实测**（Word/Excel COM 打开并读取真实版面）：63 份交付物 docx + 63 份 xlsx，
  `wordFail=0 wordOverflow=0 excelFail=0 notA4=0`；SPC / MSA / CP / PFMEA 报告同样全部通过，
  页数、纸张（A4=9）、方向、一页宽缩放均符合预期
- 判异规则：模拟 40 组、插 3 个判异点后共 6 条，其中规则 2 报为「第 9–15 点」单条；
  规则 7 不再刷屏
- 正态性：MON-0001（正态数据）A²=0.317 p=0.538「符合正态」；
  含判异点的模拟数据 A²=2.12 p=2.1e-5「明显偏离正态」，并给出「Cpk 仅供参考」提示

## 14. 2026-11 第三轮修订（第四版反馈，批一 6 项）

回应《第四版.docx》。批二（FMEA 标准表、截图自动识别、交付物↔工具联动）待批一验收后开工。

| # | 修订 | 落地位置 |
|---|---|---|
| 1 | **SPC Excel 控制图归位 + 补副图 + 美化**：第三节按 17 行预留图区，主图与 R/S/MR 图都锚在这里，不再落到「四、子组数据」下面；图表数据源放到隐藏 sheet「控制图数据」（公式引用主表并写缓存值），主表保持 7 列、A4 一页宽；系列配色与线型、图例、关闭平滑；补「八、签署」章节标题 | [`SpcExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/export/SpcExportService.java) |
| 2 | **SPC 判异修正 + 规则勾选**：S 图改用自身的 σ（σ·√(1−c4²)）判 ±σ 规则、R/S/MR 只判超限，规则 7 不再在 S 图刷屏（蒙特卡洛：修正前 97.9%，修正后 1.4%，均值图 1.8% 属正常假报警）；八条规则按监控项开关（`rule_mask`），页面 popover 勾选、导出报告写明口径；模拟数据加「分层 / 趋势 / 漂移」三种模式与上下交替的判异点方向 | [`WecoRules.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/WecoRules.java)、[`SpcCalculator.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/SpcCalculator.java)、[`SpcService.java`](backend/core-tools/src/main/java/com/apqp/tools/spc/service/SpcService.java)、[`SpcView.vue`](frontend/src/views/tools/SpcView.vue)、`V21` |
| 3 | **MSA 综合变差口径统一**：`%综合 = max(%GRR, %公差)`，页面只出现一次并带口径说明（原来同屏三次、其中两个数必然相等）；判定理由里的 20 位小数改为 4 位；补 `%PV`；Word/Excel 把「%公差 / %综合」拆成两行并加一行口径注释 | [`GrrCalculator.java`](backend/core-tools/src/main/java/com/apqp/tools/msa/GrrCalculator.java)、[`GrrAnovaCalculator.java`](backend/core-tools/src/main/java/com/apqp/tools/msa/GrrAnovaCalculator.java)、[`MsaView.vue`](frontend/src/views/tools/MsaView.vue)、[`MsaExportService.java`](backend/core-tools/src/main/java/com/apqp/tools/msa/export/MsaExportService.java) |
| 4 | **DVP&R 验证项可编辑**：模板列新增 `prefilled` 语义（可改、但预置行不计入完成度），P2-02 的「验证项目 / 试验方法 / 接受准则」由 `fixed` 改为 `prefilled`，模板 rev 升到 1.2；分区提示写明这 11 行是 AIAG APQP 基线，可改可删 | [`FormSchema.java`](backend/core-tools/src/main/java/com/apqp/tools/apqp/dto/FormSchema.java)、[`FormDataBinder.java`](backend/core-tools/src/main/java/com/apqp/tools/apqp/service/FormDataBinder.java)、[`FormRenderer.vue`](frontend/src/components/FormRenderer.vue)、`forms/phase2.json` |
| 5 | **粘贴截图 + 底图跟着画布缩放**：DFMEA 结构图与 PFD 底图都支持 Ctrl+V 粘贴与拖入（`useImagePaste`、`utils/image` 统一压缩）；结构图去掉 `max-height` 截断、改为可滚动容器，打点相对整张图；PFD 底图从独立 `<img>` 改成 **X6 background image**，随 scale/translate 重算位置与尺寸，与工序共用同一坐标系；底图宽高随图一起落库 | [`useImagePaste.ts`](frontend/src/composables/useImagePaste.ts)、[`image.ts`](frontend/src/utils/image.ts)、[`FmeaView.vue`](frontend/src/views/tools/FmeaView.vue)、[`PfdDesigner.vue`](frontend/src/components/PfdDesigner.vue)、[`PfdView.vue`](frontend/src/views/tools/PfdView.vue) |
| 6 | **交付物与活动关系报告**：梳理现有四条联动、9 处只导航不取数的跳转、逐份强相关交付物的数据来源，以及 MSA 的三处断点；报告放在 `docs/`（不进公开仓库） | [`交付物与活动联动关系报告.md`](docs/交付物与活动联动关系报告.md) |

### 这一轮的取舍

- **判异为什么给 S 图单独定 σ**：S 图的 σ 是 `σ·√(1−c4²)`，不是个体 σ。传错一个参数，
  ±1σ 带被放大三倍，连续 15 点必然「落在带内」，规则 7 每次都报。S/R 的分布右偏，
  八条规则里只有「超限」一条对它们成立，所以副图只判超限，判异也不再和主图混在一起统计。
- **规则为什么做成按监控项开关、而不是全局**：同一项目里计数型图与计量型图能承受的假报警率不同；
  关掉的规则同时作用于页面标红与导出报告，避免「屏幕上一个数、归档件另一个数」。
- **图的数据源为什么单开一个隐藏页**：主表要保持 7 列才能 A4 一页宽；把 UCL/CL/LCL 与均值、极差
  放到隐藏页并用公式引用主表，图表引用它，改一个观测值两张图一起刷新，而打印区不受影响。
- **PFD 底图为什么不用独立 img**：独立 img 不跟 X6 的平移缩放，一缩放就与工序错位；
  X6 的 BackgroundManager 会在 scale/translate 时重算 background-size/position，底图与节点天生同坐标系。
  代价是底图不是 Cell，`zoomToFit` 看不到它，所以「适应窗口」改用 `zoomToRect` 按底图矩形算。
- **`prefilled` 为什么不能简单去掉 `fixed`**：`fixed` 同时管「只读」和「不计完成度」，
  直接去掉会让 11 行预置文本被算成已填，DVP&R 一打开就是 100% 完成。所以拆成两个语义。

### 验证

- `vue-tsc --noEmit` 0 错误、`vite build` 通过、`mvn -DskipTests compile/install` 通过、Flyway **V21** 迁移成功
- 接口实测（另起 18080 验证实例 + 独立 H2 库）：
  - MON-0003（XBAR-S）判异 0 段（修正前规则 7 必报）；MON-0001（XBAR-R）0 段
  - 模拟 IID 25×5：规则 7 命中 0，Cpk 1.3876；模拟 STRATIFY：规则 7 命中 1（演示可控）
  - 关掉规则 7（mask 191）后判异 0，重新打开恢复；页面勾选后刷新仍保持
  - SPC 导出 xlsx：两张图锚在第 14 / 31 行，第四节在第 48 行 —— 图确实在第三节内；隐藏数据页存在，
    图表 4 条系列（值 / UCL / CL / LCL）与圆点、虚线样式齐全；docx 含两张 PNG 与「判异规则口径」
  - MSA-0001 `%综合 9.7465`、MSA-0002 `%综合 70.864`，判定理由 4 位小数；Word 报告有 `%PV` 行与口径注释
  - P2-02：`test/method/criteria` 为 `prefilled`，改一行保存后重开仍是改后的值，完成度未被预置行灌满
  - 浏览器走查：SPC 规则 popover 8 条勾选即存；MSA 结果卡只出现一个「%综合」；DFMEA 粘贴截图直接上图；
    PFD 粘贴底图后滚轮缩放，`background-size` 从 661×330 变为 780×390（底图随画布缩放）

## 15. 2026-11 第三轮修订（第四版反馈，批二 3 项）

| # | 修订 | 落地位置 |
|---|---|---|
| 1 | **FMEA 标准表导出**：按《03/04 七步法模板》同一版式重写导出——标题 / 项目信息 / 八个步骤分组表头 / 两行表头 / 数据行 + 20 行空白；AP 与措施后 AP 改成 INDEX+MATCH 查「AP矩阵」页（改 S/O/D 自动重算）；S/O/D、特殊特性、状态带下拉校验；另附「SOD准则」「数据」「特殊特性清单」三页；A3 横向、一页宽、每页重复表头 | [FmeaExportService.java](backend/core-tools/src/main/java/com/apqp/tools/fmea/export/FmeaExportService.java)、`fmea/sod-criteria.json`、[FmeaExcelRow.java](backend/core-tools/src/main/java/com/apqp/tools/excel/FmeaExcelRow.java) |
| 2 | **截图 AI 识别**（DFMEA 结构图 / PFD 工序）：走 OpenAI 兼容的 /chat/completions，默认 DeepSeek Flash（支持图片输入）。识别只出草稿，弹窗里可改名称 / 类型 / 上级，确认后一次性批量落库（结构树、工序 + 连线）。行标题自动剔除、层级类型按深度纠偏、无连线时按阅读顺序串主线；PFD 识别结果按底图逻辑尺寸换算成画布像素，导入后仍可拖动、改名、增删 | 新增 ai/ 包（[AiProperties](backend/core-tools/src/main/java/com/apqp/tools/ai/AiProperties.java)、[AiVisionService](backend/core-tools/src/main/java/com/apqp/tools/ai/AiVisionService.java)、[AiRecognitionService](backend/core-tools/src/main/java/com/apqp/tools/ai/AiRecognitionService.java)、[AiController](backend/core-tools/src/main/java/com/apqp/tools/ai/AiController.java)）、POST /fmea/structures/bulk、POST /pfd/flows/{id}/steps/bulk、[FmeaView.vue](frontend/src/views/tools/FmeaView.vue)、[PfdView.vue](frontend/src/views/tools/PfdView.vue) |
| 3 | **交付物 ↔ 工具联动**：八份强相关交付物加「同步工具数据」——P2-02←DFMEA 特殊特性、P3-01←PFD、P3-02←PFMEA、P3-03/P5-01←控制计划、P4-02←SPC、P4-03←MSA、P3-09↔msa_plan。默认只填空单元格，可切「覆盖」；同步前弹窗列明细；data_json._sync 记录来源与时间（普通保存保留），源数据更新后提示「建议重新同步」。P3-09 另有「下发到 MSA 计划」，MSA 研究完成后按 origin_deliverable_id + origin_row_key 回填状态。**同步不改审批状态** | 新增 [DeliverableSyncService](backend/core-tools/src/main/java/com/apqp/tools/apqp/sync/DeliverableSyncService.java)、[DeliverableSyncController](backend/core-tools/src/main/java/com/apqp/tools/apqp/controller/DeliverableSyncController.java)、[DeliverableEditView.vue](frontend/src/views/tools/DeliverableEditView.vue)、V22 |

### 这一轮的取舍

- **识别为什么只出草稿**：截图里的工序命名因厂而异，模型认错一个字就落库，比不认更费事。
  草稿弹窗让人一次改完再写，成本只多十几秒，却不会把错数据写进 FMEA 结构。
- **AI 类型为什么按层级给而不是信模型**：分层截图里模型常把整列标成「系统」；FMEA 的层级语义是固定的
  （系统 / 子系统 / 零件），按 parent 深度推导比让模型猜稳定得多。
- **同步为什么默认只填空**：交付物里人工写过的结论比工具快照更权威；覆盖必须显式选。
  反过来，P3-09 的「状态」列是工具的结论，所以下发时无条件覆盖，否则页面永远显示「未开始」。
- **MSA 认领顺序为什么改成三级**：原来只看「量具 + 特性」，同量具的旧计划会把新研究抢走，
  P3-09 下发的计划永远等不到回填。现在先认本项目、再认带来源的、最后才认任意未完成计划。
- **FMEA 标准表为什么不用 EasyExcel**：分组表头、条件格式、下拉、打印区与多页联动超出注解模型的能力，
  继续硬套只会得到一个「看起来像模板」的壳；改用 POI 直接排，与《03/04 模板》对齐。
- **AI 配置为什么从文件扩展到系统页面**：原先靠 `ai-local.properties` 避免密钥进 git，但单机版用户
  不方便改环境变量。现在系统管理提供管理员页面保存到数据库、密钥只回显掩码；文件/环境变量仍作为
  未配置时的兜底。V34 后可切换云端 OpenAI-compatible 与本地 Ollama；Ollama 不要求 Key，且与云端 Key
  分开存储。没有可用 Provider 时接口返回「未配置」、按钮置灰，功能整体降级而不是报错。

### 验证

- vue-tsc --noEmit 0 错误、vite build 通过、mvn -DskipTests package 通过、Flyway **V22** 迁移成功
- 导出件用 Excel COM 实测：PFMEA/DFMEA 各 **5 个页签**，纸张 A3（8）、横向、一页宽；
  AP 列 40 个公式、5 组下拉、6 处条件格式；表头分组「步骤 2 结构分析 … 步骤 7」完整
- 同步接口实测：P3-01 写入 49 格（含工序清单 8 行），二次同步 applied=0（幂等）；
  P4-02 写入 35 格（Cp/Cpk/Ppk/判异/判定），P4-03 写入 20 格（含「条件接受」理由回填）
- P3-09 下发：建 MP-2026-009（origin 309/1），「偏倚」行按提示跳过；
  同一量具的研究完成后该计划变「已完成」，P3-09 第 1 行状态回填「已完成」
- AI 识别（真实调用 DeepSeek Flash）：
  - DFMEA 结构图 11 节点、5 条行标题被识别并剔除，层级类型正确（系统 1 / 子系统 6 / 零件 4）
  - PFD 截图识别 3 道工序 + 2 条连线，坐标换算后落在底图对应位置
  - 批量建树 created=4，树形与坐标落库正确（验证后已清理测试节点）

## 16. 下一步（按优先级）

### 已完成：P0 上线安全与演示数据治理（2026-11-26）

- **演示数据体检/清理**：系统管理 → 项目管理显示演示项目提示；dry-run 列出逐表记录数，管理员输入 `PRJ-RJ-001` 才可清理。只要演示项目里有种子之外的交付物、审批、CP、FMEA、SPC、MSA、PPAP 或平面图改动，默认拒绝清理并列出原因。**只有管理员确认这些只是测试数据、勾选确认并再次输入编号后，才允许强制清理；清理不可恢复，必须先备份数据目录/数据库。** 正式项目请清理后通过“新建项目”创建。
- **日志提示**：启动时检测演示项目；单机/生产升级后可在日志看到“仅迁移种子”或“已使用”。
- **MSA 演示数据只在 dev profile 生成**：desktop/prod 不再写入 MSA 演示研究。
- **生产 preflight**：`scripts/preflight-prod.ps1` 检查 `.env`、密码分离、Docker/Compose、8080、绑定地址和备份目录。
- **备份/恢复**：`scripts/backup-postgres.ps1`、`scripts/restore-postgres.ps1`（恢复只写入独立测试库）。
- **初始密码强制修改**：`V30` 增加 `must_change_password`；新管理员、重置密码、仍使用初始密码的存量管理员，登录后先跳转改密；改密前业务接口返回 403。
- **文档校准**：移除 Handsontable 过时描述；补充上线检查步骤。

仍未做（P0 后续）：把演示种子从历史 Flyway 迁移中彻底拆出；在真实服务器完成 Docker/PostgreSQL 部署验收。

### 已完成：管理员权限边界与 FMEA AI 候选失效（2026-11-27）

- **管理员角色保护**：`admin` 角色不可删除、不可停用；非管理员即使持有 `user.manage`，也不能创建/分配 `admin`、`*` 或跨项目 `data_scope=ALL` 角色，不能修改/停用/删除/重置管理员账户。系统始终保留至少一名启用的管理员，角色行锁串行化并发变更。启动时若发现管理员角色被停用/逻辑删除或配置管理员缺少角色，会自动修复并记录告警。
- **受控项目强删**：普通删除仍只接受精确空白骨架。管理员在「系统管理 → 项目管理」点「强制删除」，先看到逐表记录数与项目编号，再勾选备份确认、输入项目编号并二次确认；后端在事务内锁项目行、硬删除全部项目级记录并写入独立审计表 `project_force_delete_audit`（操作人、项目编号/名称、逐表数量、原因）。系统级角色/部门/权限/AP 矩阵和共享量具保留。
- **FMEA AI 候选失效**：在 FMEA 第 4 步「失效分析」选择结构节点，生成未保存的 FE/FM/FC/PC/DC 候选；用户可编辑、勾选并必须显式填写 S/O/D，确认后才调用批量保存接口。服务端重新校验结构归属、按 AP 矩阵重算 AP、拒绝已发布 FMEA，并把来源标记为 `AI_ASSISTED`（导出备注显示 `[AI 辅助]`）。AI 不会自动评分、发布或把建议控制当作现行控制事实。
- **AI 配置页**：系统管理新增「AI 配置」（仅系统管理员可见）。可设置启用、Provider、API 地址、模型、云端 API Key / 可选 Ollama 代理 Key、超时和最大输出 Token；保存后立即生效，无需重启，测试连接只测文本接口。密钥保存到 `sys_ai_config`，接口只返回掩码，云端与 Ollama Key 分列且日志不记录密钥。没有数据库配置时仍回退到 `APQP_AI_*` 环境变量 / `ai-local.properties`；单机/生产默认关闭。
- **Ollama 本地模型**：Provider 可切换 `OPENAI_COMPATIBLE` / `OLLAMA`。推荐 `http://localhost:11434/v1`，模型名填写本机已下载模型；FMEA 文本生成不要求 Ollama Key，图片识别必须使用支持 vision 的模型。桌面包中的 `localhost` 指运行 APQP 后端的这台机器；Docker 部署时需填容器可访问的宿主机地址（如 Docker Desktop 的 `host.docker.internal`），勿把无认证 Ollama 暴露公网。云端与本地模式共用现有文本及 base64 `image_url` 请求，不需下载/安装 Ollama 模型到 APQP。
- **迁移兼容**：V34 给现有 `sys_ai_config` 加 Provider 和独立 Ollama Key，旧配置自动作为 `OPENAI_COMPATIBLE`；V33 未修改。
- **验证**：新增管理员保护、项目强删、AI 候选解析/批量保存、云端与 Ollama mock 文本/图片载荷及密钥隔离回归测试；完整后端测试通过。未对用户实际 Ollama 服务发出请求。

### 仍需实施

- **基线冻结与变更差异**：旧系统 `baseline` / `baseline_item` / `change_request` 的哈希快照对比
- **旧库剩余 43 张表的映射**（交付物模板、供应商、设备设施、审计日志等）
- **正式生产部署**：当前 Compose 仅为试点；历史 Flyway 迁移仍会带入演示业务数据。已提供演示数据体检/清理、`preflight-prod.ps1`、备份/恢复脚本与初始密码强制修改；仍需在真实服务器完成一次部署验收，并评估是否把演示种子从迁移中彻底拆出。
- **计数型控制图的前端图表**：临时分析页已出 P/NP/C/U 折线图，监控项详情页仍以判定清单呈现
- **临时分析导出**：已确认只做 Word/Excel 导出，不落库，也不提供“另存为正式研究记录”

