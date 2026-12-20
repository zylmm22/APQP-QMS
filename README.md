- 

- <div align="center">

  # APQP-QMS 质量管理系统

  **面向汽车供应链与制造业的一体化 APQP 与质量六大工具平台**

  支持 **Windows 单机版（H2）** 与 **企业内网服务器版（Docker + PostgreSQL）** 双形态运行

  [![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk&logoColor=white)](#️-技术栈)
  [![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.2-6DB33F?logo=springboot&logoColor=white)](#️-技术栈)
  [![Vue](https://img.shields.io/badge/Vue-3.5-4FC08D?logo=vuedotjs&logoColor=white)](#️-技术栈)
  [![Element Plus](https://img.shields.io/badge/Element%20Plus-2.14.8-409EFF?logo=element&logoColor=white)](#️-技术栈)
  [![Database](https://img.shields.io/badge/DB-H2%20%7C%20PostgreSQL%2015+-336791?logo=postgresql&logoColor=white)](#️-技术栈)

  [业务闭环](#-一眼看懂业务闭环) · [核心功能](#-核心功能矩阵) · [快速启动](#-30-秒快速启动) · [部署与维护](#-部署与维护点击展开详情) · [更新履历](./CHANGELOG.md)

  </div>

  ---

  ## 🔄 一眼看懂业务闭环

  系统将 **APQP 五阶段门径** 与 **BOM、PFD、FMEA、控制计划、SPC、MSA、PPAP** 打通，上游变更自动触发下游校验与复核：

  ```mermaid
  flowchart LR
      BOM["🌳 产品结构树 BOM<br/>系统/子系统/零件/特性"] --> FMEA["🛡️ DFMEA / PFMEA<br/>AIAG-VDA 七步法 · AP 矩阵"]
      PFD["🔀 工艺流程图 PFD<br/>Dagre 布局 · AI 识图建工序"] --> FMEA
      FMEA --> CP["📑 控制计划 CP<br/>自动映射 · 变更需复核提醒"]
      CP --> SPC["📈 SPC 过程控制<br/>8 条 WECO 判异规则"]
      CP --> MSA["📏 MSA & 量具台账<br/>GR&R 分析 · 校准预警"]
      APQP["📋 APQP 5 阶段门径<br/>63 份 Schema 表单 & 签署"] -. 阶段卡点校验 .-> PPAP["📦 PPAP 归档包<br/>18 项要素 · SHA-256 校验"]
      SPC --> PPAP
      MSA --> PPAP
  ```

  ---

  ## ✨ 核心功能矩阵

  | 模块                    | 核心能力                                       | 亮点特性                                                     |
  | :---------------------- | :--------------------------------------------- | :----------------------------------------------------------- |
  | **📋 APQP 门径与表单**   | 5 大阶段、63 份 Schema 标准表单与签署流程      | 阶段卡点检查、Word/Excel 归档导出、上下游双向同步            |
  | **🌳 产品结构树（BOM）** | 系统 / 子系统 / 零件 / 特性四级树形管理        | 支持与 DFMEA 结构树联动引用                                  |
  | **🔀 工艺流程图（PFD）** | 初始 / 过程双模式、自由拖拽与四向自动布局      | 支持底图描点、**AI 识图建工序**、发布锁定与 PFMEA 隔离映射   |
  | **🛡️ DFMEA / PFMEA**     | AIAG-VDA 七步法、失效链（FE/FM/FC）与优化措施  | 自研 SVG 树 + 环形菜单（Hotbox）、1000 格 AP 矩阵、30 列标准表导出、AI 推荐 |
  | **📑 控制计划（CP）**    | 自动对接 PFMEA 映射并保护人工覆盖行            | 区分常规控制与 SPC 开关，**上游变更自动标红“需复核”**        |
  | **📈 SPC 统计控制**      | 计量（X̄-R/X̄-S/X-MR）& 计数（P/NP/C/U）控制图   | 8 条 WECO 判异、AD 正态性检验、`BigDecimal` 高精度、支持不落库**临时分析** |
  | **📏 MSA & 量具台账**    | 公司级量具台账、校准临期预警、MSA 计划下发     | 均值-极差法 & ANOVA 法 GR&R 计算、4 项统计图与矩阵导出       |
  | **📦 PPAP & 平面图**     | 按 1–5 级校验 18 项要素；手绘车间区域/设备图   | 生成含 `manifest.json`（SHA-256）的 ZIP 归档包               |
  | **⚙️ 系统与 AI 引擎**    | 主数据/知识库/字典、Sa-Token + Flowable 8 权限 | 支持 **OpenAI 兼容接口** 与 **本地 Ollama** 大模型接入       |

  ---

  ## 🖼️ 界面预览

  > 💡 *建议在 `docs/images/` 放入 2~4 张系统截图（工作台、FMEA 七步法画布、PFD 流程图、SPC 控制图），取消下方注释即可展示：*

  <!--
  |              工作台首页              |     DFMEA / PFMEA 七步法画布      |
  | :----------------------------------: | :-------------------------------: |
  | ![工作台](docs/images/dashboard.png) | ![FMEA画布](docs/images/fmea.png) |
  |          **PFD 工艺流程图**          |        **SPC 过程控制图**         |
  |  ![PFD流程图](docs/images/pfd.png)   | ![SPC控制图](docs/images/spc.png) |
  |                 -->                  |                                   |

  ---

  ## 🚀 30 秒快速启动

  项目根目录提供统一入口 **`start.cmd`**（Windows 下双击运行或命令行带参数执行，如 `start.cmd 2`）：

  | 菜单编号 | 运行模式              | 适用场景                   | 访问地址 / 端口              | 环境要求                      |
  | :------: | :-------------------- | :------------------------- | :--------------------------- | :---------------------------- |
  | **`1`**  | **Windows 单机版**    | 开箱即用（H2 本地库）      | `http://127.0.0.1:18080`     | **零依赖**（内置 JRE）        |
  | **`2`**  | **本地源码开发**      | 前后端热重载开发           | 前端 `:3000` / 后端 `:18081` | JDK 21 + Maven 3.9+ + Node 24 + Docker Desktop（或本机 PostgreSQL 15+） |
  | **`3`**  | **Docker 服务器部署** | 团队内网生产（PostgreSQL） | `http://127.0.0.1:8080`      | Docker & Docker Compose       |
  | **`4`**  | **停止系统**          | 停止当前运行的进程         | —                            | —                             |
  | **`5`**  | **构建单机发布包**    | 打出含运行时 JRE 的发布包  | 输出至 `release/windows/`    | JDK 21 (`jpackage`) + Node 24 |

  ### 默认管理员账号
  * 账号：**`admin`** / 初始密码：**`Admin@123`**（首次登录会**强制修改密码**，最短 8 位）

  > **开发模式提示**：执行 `start.cmd 2` 时会自动用 `compose.dev.yaml` 启动 PostgreSQL 开发库（Docker 卷 `apqp-dev-postgres-data`），确认 `http://127.0.0.1:18081/actuator/health` 返回 `UP` 再访问 `http://127.0.0.1:3000`；单机版数据位于 `%LOCALAPPDATA%\APQP-QMS\data`，与开发库完全隔离。开发库重置：`docker compose -f compose.dev.yaml down -v` 后重新启动（会重新执行 Flyway 迁移）。

  ---

  ## 🛠️ 技术栈

  | 层级           | 核心技术                                                     |
  | :------------- | :----------------------------------------------------------- |
  | **后端架构**   | Java 21 · Spring Boot `4.1.2` · MyBatis-Plus `3.5.18` · Flyway `12.4.0` · Flowable `8.0.0` · Sa-Token `1.46.0` |
  | **文档与算法** | Apache POI · EasyExcel · Apache Commons Math · Java2D 图表渲染 |
  | **前端架构**   | Vue `3.5` · TypeScript · Vite `8.3` (Rolldown) · Element Plus `2.14.8` · Pinia `4.1` · Vue Router `5.4` |
  | **图形可视化** | ECharts · AntV X6 · Dagre · bpmn-js · 自研 SVG 结构树与环形菜单 |
  | **数据存储**   | PostgreSQL 15+（本地开发 / Docker 生产） · H2 `2.5.252`（仅 Windows 单机版） |

  ---

  ## 📦 部署与维护（点击展开详情）

  <details>
  <summary><b>📁 1. 工程目录结构</b></summary>

  ```text
  ├── backend/                 # Maven 多模块工程
  │   ├── common/              # 统一返回体 R、分页、基础实体、高精度工具
  │   ├── system/              # 用户 / 部门 / 角色 / 权限点 / 登录安全策略（Sa-Token）
  │   ├── flowable/            # Flowable 8 工作流封装（APQP 门径审批）
  │   ├── core-tools/          # APQP、PFD、BOM、FMEA、CP、SPC、MSA、PPAP、平面图、AI 与导出
  │   └── boot/                # 启动入口、全局配置、Flyway 数据库迁移、可执行 JAR
  ├── frontend/                # Vue 3 + TypeScript + Vite + Element Plus
  │   └── src/
  │       ├── api/             # Axios 封装与业务接口
  │       ├── components/      # FmeaAnalysisCanvas / FmeaRadialMenu / PfdDesigner / SpcChart / FormRenderer 等
  │       ├── layout/ router/ stores/ styles/
  │       └── views/           # 工作台、系统管理、APQP 与六大工具页面
  ├── scripts/                 # 构建、冒烟测试、生产预检与 PostgreSQL 备份恢复脚本
  └── start.cmd / start.ps1    # 统一启动与打包入口
  ```

  </details>

  <details>
  <summary><b>🐳 2. Docker 服务器生产部署（Docker Compose + PostgreSQL）</b></summary>

  > ⚠️ **试点提示**：历史 Flyway 迁移包含演示项目 `PRJ-RJ-001`。正式录入真实业务前，请用管理员账号在「系统管理 → 项目管理」中执行演示数据体检与清理。

  1. **配置环境变量**（`.env` 含敏感凭据，禁止提交到 Git，Linux 建议 `chmod 600 .env`）：
     ```bash
     cp .env.example .env
     # 修改数据库密码、初始管理员密码，并设置 APQP_PILOT_ACK=demo-data-pilot-only
     ```
  2. **执行预检并启动**（默认绑定 `127.0.0.1:8080`，建议前置公司 HTTPS 反向代理）：
     ```powershell
     .\scripts\preflight-prod.ps1
     docker compose up -d --build
     docker compose ps
     ```
  3. **日常停止与备份**：
     * 停止应用请用 `docker compose down`（**切勿使用 `down -v`**，否则会清空 PostgreSQL 数据卷）；
     * 备份与恢复演练：`scripts/backup-postgres.ps1` 与 `scripts/restore-postgres.ps1`（备份文件需存放在仓库外部）。

  </details>

  <details>
  <summary><b>🔨 3. 常用构建、测试与发版命令</b></summary>

  ```bash
  # 前端类型检查（vue-tsc + tsc）与构建
  cd frontend
  npm run type-check
  npm run build
  
  # 后端编译与测试
  cd backend
  mvn test
  mvn -DskipTests package
  
  # Windows 单机发布包打包与冒烟验证（PowerShell）
  .\scripts\build-release.ps1
  .\scripts\verify-release.ps1
  ```

  </details>

  <details>
  <summary><b>🔒 4. 安全、权限与数据保护约定</b></summary>

  * **账号与密码策略**：密码最短 **8 位**；连续登录失败触发临时锁定（管理员重置密码时同步解锁）；首次登录或重置密码后强制改密。
  * **敏感配置**：数据库密码通过环境变量提供；AI 服务 API Key 存于数据库，接口只返回掩码，**数据库内为明文**——请限制数据库与备份的访问权限（备份默认写到用户目录的 `APQP-Backups`，不要放进仓库）。仓库内仅保留占位符。更多安全规范详见 [SECURITY.md](./SECURITY.md)。
  * **数据防误删机制**：项目默认仅允许删除从未产生业务数据的空项目（逻辑删除）；管理员“强制删除”需二次确认并记录审计表 `project_force_delete_audit`；普通用户“从我的列表移除”仅隐藏个人视图。

  </details>

  ---

  <div align="center">
  <sub>自单文件 Node.js/SQLite 版本 <code>resistor-qms</code> 演进重构而来 · 完整演进记录见 <a href="./CHANGELOG.md">CHANGELOG.md</a></sub>
  </div>
