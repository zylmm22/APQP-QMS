# APQP-QMS 质量管理系统

基于 **Java 21 + Spring Boot 4 + Vue 3 + TypeScript** 构建的一体化 APQP 与质量六大工具管理系统（自单文件 Node.js/SQLite 版本 `resistor-qms` 演进重构而来），支持 **Windows 单机版（H2）** 与 **内网服务器版（Docker + PostgreSQL）** 两种运行形态。

> 完整的阶段演进履历、功能验收记录与技术踩坑决策，请查看：[`CHANGELOG.md`](./CHANGELOG.md)

---

## 1. 核心功能模块

- **APQP 阶段门径与交付物**：覆盖 5 大阶段、63 份 Schema 驱动的标准表单与签署流程，支持阶段卡点检查、Word/Excel 归档导出，以及与下游质量工具的数据双向同步。
- **产品结构树（BOM）**：系统 / 子系统 / 零件 / 特性四级树形维护，支持与 DFMEA 结构树联动引用。
- **工艺流程图（PFD）**：初始/过程双模式流程图、自由拖拽与四向自动布局（Dagre）、底图描点与 AI 识图建工序、版本发布锁定，并按流程图维度隔离映射至 PFMEA。
- **DFMEA / PFMEA 七步法工作台**：
  - 集成自研 SVG 垂直缩进结构树、环形快捷菜单（Hotbox）与节点局部聚焦视图；
  - 完整落地 AIAG-VDA 七步法（5T 规划、结构树、功能与特性库、失效链 FE/FM/FC、1000 格 AP 矩阵风险评估、优化措施、30 列 AIAG 标准表导出）；
  - 支持 AI 辅助推荐功能及失效链候选（草稿人工确认后写入）。
- **控制计划（Control Plan）**：自动对接 PFMEA 映射并保护人工覆盖行，区分常规控制与 SPC 监控开关，上游变更自动标记“需复核”。
- **SPC 统计过程控制与临时分析**：
  - 支持计量型（X̄-R、X̄-S、X-MR）与计数型（P、NP、C、U）控制图、8 条 WECO 判异规则与 Anderson–Darling 正态性检验，全链路 `BigDecimal` 高精度计算；
  - 提供不落库的 **SPC 临时分析**页（实测文件导入 / 模拟演示，支持报告导出）。
- **MSA 与公司级量具台账**：量具台账与校准临期预警、公司级 MSA 计划下发与回写、均值-极差法与 ANOVA 法 GR&R 计算及 4 项统计图、计划矩阵导出。
- **PPAP 与车间平面图**：按提交等级（1–5）校验 18 项要素与前置门径，生成含 `manifest.json`（SHA-256 校验）的 ZIP 归档包；支持手绘车间平面图与区域/设备标记。
- **基础数据与系统管理**：主数据（产品库/工序库/要素库）、知识库（功能/特性/失效/措施库）、字典库、标签库、部门/角色/用户与细粒度交付物权限（Sa-Token + Flowable 8）、AI 配置页（支持 OpenAI 兼容接口与本地 Ollama）。

---

## 2. 目录结构

```text
apqp-qms/
├── backend/                     # Maven 多模块工程
│   ├── pom.xml                  # 父 POM：依赖与版本管理
│   ├── common/                  # 统一返回体 R、分页、基础实体、精度工具
│   ├── system/                  # 用户 / 部门 / 角色 / 权限点 / 登录安全策略（Sa-Token）
│   ├── flowable/                # Flowable 8 工作流封装（APQP 门径）
│   ├── core-tools/              # APQP、PFD、产品树、FMEA、CP、SPC、MSA、PPAP、平面图、AI 与导出
│   └── boot/                    # 启动入口、全局配置、Flyway 数据库迁移、可执行 JAR 打包
├── frontend/                    # Vue 3 + TypeScript + Vite + Element Plus
│   └── src/
│       ├── api/                 # Axios 封装与各业务模块 API
│       ├── components/          # FmeaAnalysisCanvas / FmeaRadialMenu / PfdDesigner / SpcChart / MsaCharts / FormRenderer 等
│       ├── layout/ router/ stores/ styles/
│       └── views/               # 工作台、系统管理、APQP 与六大工具页面
├── start.cmd / start.ps1        # 统一启动入口（单机使用 / 源码开发 / 服务器部署 / 打包）
└── scripts/                     # 构建、冒烟测试、生产预检与 PostgreSQL 备份恢复脚本
```

---

## 3. 技术栈

| 层级       | 选型                                  | 说明 / 版本                                                  |
| :--------- | :------------------------------------ | :----------------------------------------------------------- |
| **后端**   | Java 21 / Spring Boot                 | `4.1.2`                                                      |
|            | MyBatis-Plus / Flyway                 | `3.5.18` / `12.4.0`（跨 H2 & PostgreSQL 迁移）               |
|            | Flowable / Sa-Token                   | `8.0.0` / `1.46.0`                                           |
|            | Apache POI / EasyExcel / Commons Math | 报告导出、Java2D 图表渲染与统计计算                          |
| **数据库** | H2 / PostgreSQL                       | 开发与单机用 H2 文件库（`2.5.252`）；服务器生产用 PostgreSQL 15+ |
| **前端**   | Vue / Vite / TypeScript               | `3.5` / `8.3`（Rolldown） / `TS 6 (vue-tsc) + TS 7 (tsc)`    |
|            | Element Plus / Pinia / Vue Router     | `2.14.8` / `4.1` / `5.4`                                     |
|            | ECharts / AntV X6 / Dagre / bpmn-js   | 图表、流程图布局与工作流展示                                 |

> 说明：前端由 `vue-tsc` 检查 `.vue`、`tsc` 检查 `.ts`；Vite 8 基于 Rolldown，不再使用 Rollup `manualChunks` 对象写法。

---

## 4. 安装、启动与部署

### 4.1 统一启动入口（`start.cmd`）

所有运行模式均从根目录 `start.cmd`（内部调用 `start.ps1`）进入，无参数运行显示交互菜单，带编号执行单次操作：

| 菜单 | 场景                     | 说明                                                         |
| :--- | :----------------------- | :----------------------------------------------------------- |
| `1`  | **Windows 单机使用**     | 启动 `release/windows/APQP-QMS` 现有发布包（端口 `18080`），不重新编译源码 |
| `2`  | **本地源码开发**         | 启动后端热开发（`18081`）与 Vite 前端热更新（`3000`），依赖 JDK 21、Maven 3.9+、Node.js 24 |
| `3`  | **服务器部署（Docker）** | 检查 `.env` 后执行 `docker compose up -d --build`（需已安装 Docker） |
| `4`  | **停止系统**             | 停止当前运行进程（发布包内菜单编号为 `2`）                   |
| `5`  | **构建单机发布包**       | 自动构建前后端并通过 `jpackage` 打出含运行时 JRE 的发布包（旧包先备份） |

**注意区分**：
- 开发模式下 Vite 地址为 `http://127.0.0.1:3000`，需确认 `http://127.0.0.1:18081/actuator/health` 返回 `UP` 后再登录（避开 Windows Hyper-V/WSL 常保留的 `8080` 段）。
- 单机版数据与日志位于 `%LOCALAPPDATA%\APQP-QMS\data` 与 `logs`；源码开发库位于 `backend/boot/data/apqp.mv.db`，两者完全隔离。

### 4.2 Windows 单机版使用

1. 将打包好的 `APQP-QMS` 文件夹完整复制到本机固定位置（目标电脑无需安装 Java/Node/Maven）。
2. 双击 `start.cmd` 选 `1`，健康检查通过后自动打开浏览器。
3. 首次登录默认管理员账号：`admin` / `Admin@123`，系统会**强制跳转修改密码**（密码最短 **8 位**）。
4. 升级前先用 `start.cmd` 停止系统并备份数据目录，再替换程序文件；不要删除数据目录或强制结束启动中的进程。

### 4.3 服务器部署（Docker Compose + PostgreSQL）

> **试点提示**：历史 Flyway 迁移（V4/V6/V8/V10 等）包含演示项目 `PRJ-RJ-001`。正式录入真实业务前，请先使用管理员账号在「系统管理 → 项目管理」中执行演示数据体检与清理。

1. 准备配置并设置强密码（`.env` 含敏感凭据，禁止提交到 Git，Linux 建议 `chmod 600 .env`）：
   ```bash
   cp .env.example .env
   # 修改数据库密码、初始管理员密码，并设置 APQP_PILOT_ACK=demo-data-pilot-only
   ```
2. 运行生产预检与启动（默认仅绑定 `127.0.0.1:8080`，建议前置公司 HTTPS 反向代理）：
   ```powershell
   .\scripts\preflight-prod.ps1
   ```
   ```bash
   docker compose up -d --build
   docker compose ps
   ```
3. 停止应用保留数据请用 `docker compose down`（**切勿使用 `down -v`**，会清空 PostgreSQL 数据卷）。
4. 备份与恢复演练可使用 `scripts/backup-postgres.ps1` 与 `scripts/restore-postgres.ps1`（备份文件需存放在仓库外部，恢复演练仅还原至独立测试库）。

---

## 5. 常用构建与校验命令

```bash
# 前端类型检查与构建
cd frontend
npm run type-check
npm run build

# 后端编译与测试
cd backend
mvn test
mvn -DskipTests package

# 单机发布包打包与冒烟验证（Windows PowerShell）
.\scripts\build-release.ps1
.\scripts\verify-release.ps1
```

---

## 6. 安全与权限约定

- **密码与锁定策略**：密码最短 **8 位**；连续登录失败达到阈值会触发账号临时锁定（管理员重置密码时同步解锁）；首次登录或被重置密码后强制改密。
- **敏感配置**：数据库密码、AI 服务 API Key 均通过环境变量或数据库加密掩码管理，仓库内仅保留占位符。
- **数据保护**：项目删除默认仅允许从未产生业务数据的空项目（逻辑删除）；管理员受控“强制删除”需二次确认并记录审计表 `project_force_delete_audit`；普通用户的“从我的列表移除”仅隐藏个人视图，不影响其他成员数据。
