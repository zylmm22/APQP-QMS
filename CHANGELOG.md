# APQP-QMS 开发履历与技术决策记录

本文档记录 `apqp-qms` 从 `resistor-qms` 迁移至今的阶段性完成内容、功能重构、安全审计修复及关键技术决策。

---

## 2026-12 细节打磨与全仓安全审计修复

### 1. FMEA 工作台与画布重构
- **分析树画布重写**：[`FmeaAnalysisCanvas.vue`](frontend/src/components/FmeaAnalysisCanvas.vue) 放弃卡片式流程图样式，改为 **Vue 3 原生 SVG 垂直缩进树（Indented Tree）**——仅结构/工序节点带矩形框，功能（绿）、特性/要求（蓝）、失效链（FM 红 / FC / FE / PC / DC）均采用高密度纯文本 + 彩色直角折线 + 第一行中心锚定对齐，彻底解决多行折行错位与尾部评分标签拆行问题。
- **环形快捷菜单（Hotbox）与局部聚焦**：实现 10 方向环形右键菜单与快捷键矩阵（`F2`、`Delete`、`Alt+0~7`、`Alt+F`、`Alt+Q`/`W`）；点击“聚焦（`Alt+F`）”切换为画布局部中心焦点视图（左上级—中焦点—右下级），与右侧“节点详情”抽屉职责分离。
- **节点编辑拆解与特性库联动**：结构、功能、特性、FE、FM、FC、PC、DC 拆分为独立专属弹窗，全部配置 `autosize` 自适应文本框与统一表单标签宽度；“添加特性”升级为“特性库选择 + 新建特性 + 已选列表”双栏弹窗。
- **七步法与工作台表格统一**：统一《风险分析》《优化措施》《FMEA 报告》《特性清单》《DVP》卡片骨架、表头、分页与 `ApBadge` / `.status-pill` 样式；移除《FMEA 报告》冗余摘要条并优化固定左列与内部横向滚动条。

### 2. PFD 隔离映射、基础数据与 SPC 临时分析
- **PFD 命名与按流程图隔离**：修复 PFD 版本号重复与映射追加混乱问题；PFMEA 支持“仅显示当前流程图”隔离视图与“同步更新 / 仅重置当前流程图”模式，七步法发布校验同步遵循当前 PFD 作用域，修正第 6 步对低风险 AP=L 项的误阻塞。
- **基础数据维护体系**：梳理并完善本地可维护的主数据（产品库/工序库/要素库）、知识库（功能/特性/失效/措施库）、字典库（区分锁定系统枚举与自定义字典）与标签库。
- **SPC 临时分析增强**：统一右上角醒目警示标识与按钮样式，新增不落库情况下的临时分析报告导出（标注临时属性与数据来源）。

### 3. 全仓安全审计与代码 Review 修复（27 项）
- **权限与数据隔离**：特性库更新/删除补充 `sourceProjectId` 归属校验；MSA 计划导出补充权限注解与 `visibleProjectIds()` 过滤；角色/用户授权绑定区分 `null`（不修改）与 `[]`（清空）；交付物局部保存不再覆盖缺失字段。
- **空值处理与只读接口纯洁性**：针对可置空字段改用 `UpdateWrapper` 显式置 `null`；清理 `GET` 只读接口中的写库逻辑；前端排查 `=== null` 并统一兼容全局 `non_null` 序列化；统一 DFMEA 节点类型白名单。
- **数据完整性与并发事务加固**：FMEA 结构父节点防成环校验；PFD 删除与 PFMEA RESET 联动校验及标记下游 CP（含草稿）待复核；补齐逻辑删除撞唯一索引处理与幽灵项目经理检查；强删与演示清理补齐 `fmea_characteristic` 与 `apqp_project_visibility`；PPAP 打包严格校验阶段；交付物退回分离 `rejected_by/rejected_at`。
- **生产库兼容性与账号安全**：`MsaPlanService` 编号重试补充 Spring Savepoint 机制以兼容 PostgreSQL 事务中止特性；`V43__pfd_step_no_unique.sql` 唯一索引去重窗口改用 `ORDER BY deleted, id`；密码最短统一提升至 **8 位**（含前端改密校验、登录失败锁定及管理员重置自动解锁）；补充 `biz_floor_marker` 部门删除检查及测试。

---

## Phase 1：基础脚手架与核心组件（已完成）

- [x] **1.1 脚手架**：Spring Boot 4 多模块（`common` / `system` / `flowable` / `core-tools` / `boot`）+ Vue 3 + TS + Vite
- [x] **1.2 权限与组织架构**：`sys_user / sys_dept / sys_role / sys_user_role / sys_role_permission` 五张表；旧系统 `lib/perm.js` 的 **18 个角色、125 条权限点、8 个部门**由脚本生成 Flyway V2 种子数据，迁移前后完全一致
- [x] **1.3 Flowable + bpmn.js 联调**：引擎集成、流程部署/发起/任务查询与办理接口；前端 `BpmnViewer.vue` 可渲染并自适应缩放
- [x] **专用组件封装**：`QualityExcelSheet.vue`、`SpcChart.vue`、`BpmnViewer.vue`、`ProcessFlowCanvas.vue`

### Phase 1 验证结果

| 项                                | 结果                                                         |
| --------------------------------- | ------------------------------------------------------------ |
| `mvn -DskipTests package`         | 通过，产物 `backend/boot/target/apqp-qms.jar`                |
| `npm run build`（vue-tsc + vite） | 通过                                                         |
| 启动                              | Flyway V1→V2 迁移成功；Flowable 建表与流程部署成功；admin 自动创建 |
| 接口                              | 未登录 401；登录返回 token / 角色 / 权限点；角色 18 条；部门树 8 条；流程定义 `apqpGate` v1 |

---

## 关键技术决策（踩过的坑）

1. **Flowable 在可执行 jar 内无法做 BPMN XSD 校验**：`flowable-bpmn-converter` 的 `BPMN20.xsd` 位于嵌套 jar，JDK XSD 解析器无法解析相对 import。**方案**：关闭 Flowable 自动部署（`flowable.check-process-definitions: false`），改由 `FlowableDeploymentBootstrap` 显式部署并调用 `disableSchemaValidation()`；自身流程语义校验保留。
2. **开发库不能用 H2 的 PostgreSQL 兼容模式**：`MODE=PostgreSQL` 下 `identity` 语法不被接受，Flowable 建表失败；开发库改为 H2 原生模式，DDL 保持通用写法。
3. **Handsontable 已移除**：早期版本曾尝试用 Handsontable 做 Excel 预览，后改为 Element Plus 只读表格并卸载 Handsontable 依赖，消除商业授权顾虑。
4. **X6 会直接改写容器元素的宽高**：必须外层固定尺寸、内层交给 X6，否则 `autoResize` 与容器互相喂大导致高度暴涨。
5. **bpmn-js 渲染依赖 BPMNDI**：只有语义节点没有 `bpmndi:BPMNDiagram` 时会报 `no diagram to display`。
6. **PowerShell 编码问题**：PowerShell 5.1 默认按 GBK 解析无 BOM 的 UTF-8 脚本；自动化脚本一律使用纯 ASCII。
7. **雪花 ID 必须序列化为字符串**：19 位主键超过 JS `Number.MAX_SAFE_INTEGER`，由 `JacksonConfig` 全局将 `Long` 序列化为字符串，前端所有 ID 类型为 `string`。
8. **X6 不能用 `clearCells()` + 同 ID 重加做刷新**：会导致 DOM 留下重复 SVG 视图，改为按 ID 增量同步。
9. **MyBatis-Plus 的 `strictUpdateFill` 不会覆盖已有值**：`updateFill` 改用 `metaObject.setValue` 强制覆盖 `updatedAt`。
10. **开发库不能加 `DATABASE_TO_LOWER=TRUE`**：否则 H2 存成小写表名导致 Flowable 元数据探测二次启动撞表失败。

---

## Phase 2：工艺流程图 PFD 与产品结构树（已完成）

- [x] **2.1 工艺流程图 PFD**：表 `biz_process_flow`（INITIAL / PROCESS）、`biz_process_step`、`biz_step_link`；后端 CRUD、坐标保存、发布锁定；前端 [`PfdView.vue`](frontend/src/views/tools/PfdView.vue) + [`PfdDesigner.vue`](frontend/src/components/PfdDesigner.vue)
- [x] **2.2 产品结构树 BOM**：表 `biz_product_node`（系统 / 子系统 / 零件 / 特性）；根节点校验、防成环；前端 [`ProductTreeView.vue`](frontend/src/views/tools/ProductTreeView.vue)
- [x] **演示数据**：`V4__seed_phase2.sql`

---

## Phase 3–7：全工具链与旧库迁移（已完成）

### Phase 3：APQP 门径与交付物（63 份表单）
- 表 `apqp_stage`（5 阶段）、`apqp_deliverable`（63 项，58 项必选）；阶段门径硬性卡点校验。
- 独立表单页 [`DeliverableEditView.vue`](frontend/src/views/tools/DeliverableEditView.vue) + [`FormRenderer.vue`](frontend/src/components/FormRenderer.vue)，基于 [`forms/`](backend/core-tools/src/main/resources/forms) 下 63 份 JSON Schema 渲染，含 `defaultRows` / `requireAllRows` / `lockRows` / `prefilled` 语义。
- Word / Excel 归档导出（[`DeliverableExportService`](backend/core-tools/src/main/java/com/apqp/tools/apqp/export/DeliverableExportService.java)），RFC 5987 中文文件名编码。

### Phase 4：FMEA 七步法 + 控制计划
- 表 `ap_matrix`（1000 格）、`fmea_header` / `fmea_structure` / `fmea_row` / `fmea_action`、`control_plan` / `cp_row`。
- [`ApMatrix`](backend/core-tools/src/main/java/com/apqp/tools/fmea/ApMatrix.java) 查表计算 AP；CP 一键映射幂等且保护 `manual_override=1` 行；抽样字段结构化。

### Phase 5：PPAP 与打包归档
- 表 `ppap_submission`、`ppap_element`（18 项）、`ppap_package`；提交等级 1–5 校验，生成含 CP/PFMEA/PPAP 清单、`manifest.json`（逐文件 SHA-256）、`README.txt` 的 ZIP 包。

### Phase 6：SPC 与 MSA
- **SPC**（[`SpcCalculator`](backend/core-tools/src/main/java/com/apqp/tools/spc/SpcCalculator.java)、[`WecoRules`](backend/core-tools/src/main/java/com/apqp/tools/spc/WecoRules.java)）：X̄-R / X̄-S、8 条判异规则、Anderson–Darling 正态性检验。
- **MSA**（[`GrrCalculator`](backend/core-tools/src/main/java/com/apqp/tools/msa/GrrCalculator.java)）：均值-极差法 GR&R。
- **精度约束**：全链路 `BigDecimal`，中间计算保留 20 位有效数字，最终输出取 4 位小数。

### Phase 7：旧库迁移与精度回归
- 通过 `.migration/extract-legacy.js` + `POST /api/migration/import` 幂等导入旧 `resistor-qms` 数据；`GET /api/migration/regression` 校验 12 项精度与旧引擎完全一致。

---

## 2026-11 第一轮改造（12 项）

| #    | 改造                                                         | 落地位置                                                     |
| ---- | ------------------------------------------------------------ | ------------------------------------------------------------ |
| 1    | **平面布置图**：标注热区与部门/设备抽屉                      | [`FloorPlanView.vue`](frontend/src/views/tools/FloorPlanView.vue)、`biz_floor_plan` / `biz_floor_marker` |
| 2    | **密码策略统一**：抽取 `ensurePasswordLength`（原 6 位，已于 2026-12 升级至 8 位） | [`SysUserService`](backend/system/src/main/java/com/apqp/system/service/SysUserService.java) |
| 3    | **控制计划行弹窗两列分块**                                   | [`ControlPlanView.vue`](frontend/src/views/tools/ControlPlanView.vue) |
| 4    | **产品结构树改左树 + 右详情卡片**                            | [`ProductTreeView.vue`](frontend/src/views/tools/ProductTreeView.vue) |
| 5    | **PFD 改用 Dagre 自动布局**                                  | [`PfdDesigner.vue`](frontend/src/components/PfdDesigner.vue)、`@dagrejs/dagre` |
| 6    | **权限点全中文并细化到单份交付物**                           | [`RoleView.vue`](frontend/src/views/system/RoleView.vue)、[`PermissionCatalogService`](backend/core-tools/src/main/java/com/apqp/tools/apqp/service/PermissionCatalogService.java) |
| 7    | **SPC 只从“已批准”CP 同步；补 X-MR 与 P/NP/C/U 计数型**      | [`SpcService`](backend/core-tools/src/main/java/com/apqp/tools/spc/service/SpcService.java)、[`AttributeCalculator`](backend/core-tools/src/main/java/com/apqp/tools/spc/AttributeCalculator.java) |
| 8    | **公司级量具台账 + ANOVA 法 GR&R**                           | [`GaugeLedgerView.vue`](frontend/src/views/tools/GaugeLedgerView.vue)、[`GrrAnovaCalculator`](backend/core-tools/src/main/java/com/apqp/tools/msa/GrrAnovaCalculator.java) |
| 9    | **PPAP 导出前置门禁**（P1–P3 必选交付物全批准校验）          | [`PpapService.gate`](backend/core-tools/src/main/java/com/apqp/tools/ppap/service/PpapService.java) |
| 10   | **部门平级化并新增分管副总关联**                             | `V14`、[`DeptView.vue`](frontend/src/views/system/DeptView.vue) |
| 11   | **下线「组件联调」菜单**                                     | `AppLayout.vue`、`router/index.ts`                           |
| 12   | **A4 打印版式规范**（横/纵向区分）                           | [`main.scss`](frontend/src/styles/main.scss)                 |

---

## 2026-11 第二轮修订（5 项）

| #    | 修订                                                  | 落地位置                                                     |
| ---- | ----------------------------------------------------- | ------------------------------------------------------------ |
| 1    | **SPC 报告导出 + Excel 临时分析（不落库）**           | [`SpcExportService`](backend/core-tools/src/main/java/com/apqp/tools/spc/export/SpcExportService.java)、[`SpcAnalyzeService`](backend/core-tools/src/main/java/com/apqp/tools/spc/service/SpcAnalyzeService.java)、[`SpcAnalyzeView.vue`](frontend/src/views/tools/SpcAnalyzeView.vue) |
| 2    | **公司级 MSA 计划下发与研究回写**                     | `msa_plan`、[`MsaPlanService`](backend/core-tools/src/main/java/com/apqp/tools/msa/service/MsaPlanService.java) |
| 3    | **APQP 阶段菜单统一为一级下拉**                       | `AppLayout.vue`、[`ApqpGateView.vue`](frontend/src/views/tools/ApqpGateView.vue) |
| 4    | **平面图改为空白画布手绘（实线/虚线/点线/流向箭头）** | [`FloorPlanView.vue`](frontend/src/views/tools/FloorPlanView.vue)、`V17` |
| 5    | **PFD 恢复自由拖动 + 四向布局 + 正交避障连线**        | [`PfdDesigner.vue`](frontend/src/components/PfdDesigner.vue) |

---

## 2026-11 第三轮修订（A 批、B 批、第三版及第四版反馈）

- **A 批（7 项）**：平面图折线/批量复制/内置图标（`V19`）；SPC 参数化模拟/分辨率位数/监控项编辑；Java2D 控制图渲染并写入 SPC Word/Excel 报告；MSA 页面重排、参数化演示、GR&R 4 图与 1–12 月计划矩阵导出；PPAP 就绪检查合并；CP 行增加“应用 SPC”开关。
- **B 批（4 项）**：PFD 截图描点建工序（`V20`）；DFMEA 结构图描点；PFMEA ← PFD 映射；FMEA 七步法结构与 30 列标准表导出。
- **第三版反馈（4 项）**：WECO 规则 2/3 改为 7 点且按连续事件区间聚合；新增 Anderson–Darling 正态性检验；修复平面图折线双击冲突；新增 [`ExportKit.java`](backend/core-tools/src/main/java/com/apqp/tools/export/ExportKit.java) 统一 134 份导出件 A4 版式并通过真实 Office COM 验证。
- **第四版反馈批一（6 项）**：SPC Excel 控制图锚定第三节 + 隐藏数据源页；S 图专用 σ 及按监控项配置 `rule_mask`（`V21`）；MSA `%综合 = max(%GRR, %公差)` 统一口径；DVP&R 新增 `prefilled` 可编辑预置行；Ctrl+V 粘贴截图与 PFD X6 BackgroundManager 随画布缩放；梳理交付物联动关系。
- **第四版反馈批二（3 项）**：FMEA 按 03/04 模板出 A3 横向 5 页签标准表（含 INDEX+MATCH 公式）；集成 Vision AI 识别 DFMEA 结构图与 PFD 工序截图（草稿确认后落库）；8 份强相关交付物双向同步工具数据（`V22`）。

---

## 2026-11 上线安全、权限边界与 AI 配置（2026-11-26 ~ 2026-11-27）

- **P0 上线安全与演示数据治理**：演示项目 `PRJ-RJ-001` 干跑体检与二次确认清理；MSA 演示数据仅限 `dev` profile；新增 `preflight-prod.ps1`、`backup-postgres.ps1`、`restore-postgres.ps1`；`V30` 增加首次登录/重置密码强制改密（`must_change_password`）。
- **管理员保护与项目强删**：`admin` 角色防停用/防降权保护；受控项目硬删除并记录独立审计表 `project_force_delete_audit`。
- **FMEA AI 候选失效与配置页**：新增系统管理「AI 配置」页，支持 `OPENAI_COMPATIBLE` 与本地 `OLLAMA`（`V34`），密钥掩码回显；FMEA 第 4 步生成 AI 候选失效草稿，人工填写 S/O/D 确认后入库并标注 `AI_ASSISTED`。

---

## 仍需持续关注事项

- **正式生产部署拆迁评估**：评估是否将历史 Flyway 迁移中的演示种子彻底拆出；在真实目标服务器完成 Docker + PostgreSQL 完整部署与备份恢复验收。
- **基线冻结与旧库剩余表**：旧系统 `baseline` / `baseline_item` / `change_request` 哈希对比及剩余 43 张非核心表按需评估接入。
- **计数型监控项详情图表**：临时分析页已支持 P/NP/C/U 折线图，常规监控项详情页可按需补充同步渲染。