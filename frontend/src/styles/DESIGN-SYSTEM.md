# APQP-QMS 设计系统规范

> 适用：汽车供应链 B2B 质量管理与评审系统（APQP / QMS / FMEA / SPC / MSA / PPAP）。
> 技术栈：Vue 3.5 + TypeScript + Vite + Element Plus 2.14.8。
> 约束：不引入 React、shadcn/ui、Tailwind；所有交互组件继续使用 Element Plus。
> 风格：Fluent 2 原则 + 企业级高密度数据界面（Data-Dense Dashboard）。

---

## 1. 设计方向

### 1.1 三条主线

1. **数据优先**：零件号、尺寸、Cpk、S/O/D、AP、判异规则永远比装饰重要。紧凑行高、等宽数字、右对齐数值列。
2. **工业冷静**：深海军蓝侧栏 + 安全深蓝主操作 + 冷灰中性色。单一主色，状态色只用于表达状态。
3. **可审计**：任何状态都不能只靠颜色表达，必须同时有文本、圆点/图标或规则编号，满足色弱与打印场景。

### 1.2 明确禁止的反模式

- AI 风格的紫粉渐变、霓虹光晕、玻璃拟态；
- 消费级大圆角（>12px）、厚重阴影、彩色卡片铺满页面；
- emoji 当图标；
- 只用颜色区分 AP/FMEA/WECO 状态；
- 页面里写死十六进制颜色或直接引用 `--p-*` 原始令牌；
- 10px 以下正文、`word-break: break-all` 用于中文正文；
- 用 `overflow: hidden` 裁掉键盘焦点、错误信息或操作按钮。

---

## 2. 三层令牌模型

| 层 | 文件 | 前缀 | 谁可以使用 |
|---|---|---|---|
| 1 Primitive | `tokens/primitive.scss` | `--p-*` | 仅第 2、3 层内部使用 |
| 2 Semantic | `tokens/semantic.scss` | `--color-*` `--font-*` `--space-*` `--radius-*` `--shadow-*` `--duration-*` | 页面、业务组件、布局 |
| 3 Component | `element-plus.scss` | `--el-*` | 只在全局入口映射，页面不得重复定义 |

入口关系：

```text
main.ts
  └─ element-plus/dist/index.css
  └─ styles/main.scss
       ├─ @use tokens/primitive
       ├─ @use tokens/semantic
       ├─ @use element-plus
       ├─ @use motion
       └─ 页面骨架 / 工具类 / 打印规则
```

### 2.1 硬性规则

- 页面与组件只使用第 2 层语义令牌；不要直接使用 `--p-slate-600`、`--p-blue-600`。
- 不要在新页面里写 `#0369a1`、`rgba(...)` 之类的原始值；先找语义令牌，找不到再补令牌。
- 不要在第 2 层之外覆盖 `--el-*`；Element Plus 主题只在 `element-plus.scss` 维护。
- 旧 `--apqp-*` 名称保留为别名，现有页面无需改动；新代码优先使用 `--color-*`。

---

## 3. 色板

### 3.1 Primitive（原始色阶）

| 族 | 色值 |
|---|---|
| 冷灰 slate | `#FBFCFD` `#F7F9FB` `#EEF2F6` `#E2E8F0` `#CBD5E1` `#94A3B8` `#64748B` `#475569` `#334155` `#1E293B` `#0F172A` |
| 安全蓝 blue | `#EFF6FC` `#DCEDF9` `#B9DCF3` `#7FC0E8` `#3D9BD6` `#0F7ABF` `#0369A1` `#075985` `#0B4A6F` `#0C3B57` |
| 成功绿 green | `#F0FDF4` `#DCFCE7` `#16A34A` `#15803D` `#166534` |
| 警示琥珀 amber | `#FFFBEB` `#FEF3C7` `#D97706` `#B45309` `#92400E` |
| 危险红 red | `#FEF2F2` `#FEE2E2` `#DC2626` `#B91C1C` `#991B1B` |
| 信息青 cyan | `#ECFEFF` `#CFFAFE` `#0891B2` `#0E7490` |
| 强调靛 indigo | `#EEF2FF` `#E0E7FF` `#4F46E5` `#4338CA` |

### 3.2 Semantic（全站通用）

| 令牌 | 值 | 用途 |
|---|---|---|
| `--color-bg-page` | `#F7F9FB` | 页面底色 |
| `--color-bg-surface` | `#FFFFFF` | 卡片、弹窗、表格 |
| `--color-bg-subtle` | `#FBFCFD` | 表头、弱分区 |
| `--color-bg-muted` | `#EEF2F6` | 禁用、占位 |
| `--color-bg-sidebar` | `#0F172A` | 左侧导航 |
| `--color-text-primary` | `#0F172A` | 主文字（白底 17.85:1） |
| `--color-text-secondary` | `#475569` | 正文（白底 7.58:1） |
| `--color-text-tertiary` | `#64748B` | 辅助说明（白底 4.76:1） |
| `--color-text-placeholder` | `#94A3B8` | 占位符，不用于关键信息 |
| `--color-border` | `#E2E8F0` | 默认边框 |
| `--color-border-strong` | `#CBD5E1` | 强调边框、分隔 |
| `--color-border-focus` | `#0369A1` | 键盘焦点 |
| `--color-action-primary` | `#0369A1` | 主按钮、链接、选中 |
| `--color-action-primary-hover` | `#035F91` | 主操作悬停 |
| `--color-action-primary-soft` | `#EFF6FC` | 主色浅底 |
| `--color-status-success` | `#15803D` | 通过、达标 |
| `--color-status-warning` | `#B45309` | 预警、待处理 |
| `--color-status-danger` | `#B91C1C` | 驳回、超限 |
| `--color-status-info` | `#475569` | 中性信息 |

### 3.3 Domain（业务语义）

| 业务 | 令牌 → 值 |
|---|---|
| APQP 阶段 1 | `--color-phase-1` `#0369A1` / `--color-phase-1-soft` `#EFF6FC` |
| APQP 阶段 2 | `--color-phase-2` `#0E7490` / `--color-phase-2-soft` `#ECFEFF` |
| APQP 阶段 3 | `--color-phase-3` `#4F46E5` / `--color-phase-3-soft` `#EEF2FF` |
| APQP 阶段 4 | `--color-phase-4` `#B45309` / `--color-phase-4-soft` `#FFFBEB` |
| APQP 阶段 5 | `--color-phase-5` `#15803D` / `--color-phase-5-soft` `#F0FDF4` |
| 门禁：未开始 | `--color-gate-not-started` `#64748B` |
| 门禁：进行中 | `--color-gate-in-progress` `#0369A1` |
| 门禁：已提交 | `--color-gate-submitted` `#B45309` |
| 门禁：已通过 | `--color-gate-approved` `#15803D` |
| 门禁：已驳回 | `--color-gate-rejected` `#B91C1C` |
| 门禁：已锁定 | `--color-gate-locked` `#475569` |
| FMEA AP-H | `--color-ap-high` `#B91C1C` / `--color-ap-high-soft` `#FEF2F2` |
| FMEA AP-M | `--color-ap-medium` `#B45309` / `--color-ap-medium-soft` `#FFFBEB` |
| FMEA AP-L | `--color-ap-low` `#15803D` / `--color-ap-low-soft` `#F0FDF4` |
| WECO 严重（1/5） | `--color-weco-critical` `#B91C1C` |
| WECO 主要（2/6） | `--color-weco-major` `#C2410C` |
| WECO 中等（3/7） | `--color-weco-moderate` `#B45309` |
| WECO 轻微（4/8） | `--color-weco-minor` `#A16207` |
| 审批通过 | `--color-approval-approved` `#15803D` |
| 审批驳回 | `--color-approval-rejected` `#B91C1C` |
| 审批待审 | `--color-approval-pending` `#B45309` |
| 审批中 | `--color-approval-review` `#0369A1` |
| 草稿 | `--color-approval-draft` `#64748B` |

> 对比度：主文字/白底 17.85:1，次文字/白底 7.58:1，辅助文字/白底 4.76:1，主色/白字 5.93:1，AP/门禁文本与浅底组合均 ≥4.5:1。占位符 `#94A3B8` 仅 2.56:1，不得承载关键信息。

---

## 4. 排版与数字

### 4.1 字体与字号

```css
font-family: 'Segoe UI', 'Microsoft YaHei', 'PingFang SC', 'Noto Sans SC',
  system-ui, -apple-system, sans-serif;
font-family: 'Cascadia Mono', 'SFMono-Regular', 'Segoe UI Mono', Consolas,
  'Liberation Mono', monospace; /* 仅数字/编号 */
```

| 令牌 | 值 | 用途 |
|---|---|---|
| `--font-size-2xs` | 11px | 单位、极小徽标，不用于正文 |
| `--font-size-xs` | 12px | 辅助说明、表头注释 |
| `--font-size-sm` | 13px | 表格正文、表单标签 |
| `--font-size-base` | 14px | 页面正文、按钮 |
| `--font-size-lg` | 16px | 卡片标题、弹窗标题 |
| `--font-size-xl` | 18px | 区块标题 |
| `--font-size-2xl` | 20px | 页面标题 |
| `--font-size-3xl` | 24px | KPI 数值 |
| `--font-size-4xl` | 28px | 大屏/首页主指标 |

字重：正文 400，标签/按钮 500，标题/表头 600，关键数值 600–700。
行高：紧凑 1.25，表格 1.35，正文 1.5，长说明 1.6。

### 4.2 等宽数字（强制）

以下场景必须使用 `font-variant-numeric: tabular-nums`：

- 表格中的尺寸、Cpk/Ppk、PPM、S/O/D、AP、样品数、批次号；
- SPC 控制图读数、MSA GR&R 结果；
- PPAP/PSW 表单中的测量值与日期；
- 任何会随数据刷新而横向跳动的数值列。

工具类：

```vue
<!-- 普通数值：等宽数字 -->
<span class="num">{{ row.cpk.toFixed(2) }}</span>

<!-- 零件号 / 批次号 / 供应商代码：等宽 + 不换行 -->
<span class="mono-num text-nowrap">{{ row.partNo }}</span>

<!-- 数值列右对齐 -->
<el-table-column prop="cpk" label="Cpk" width="88" align="right">
  <template #default="{ row }">
    <span class="num">{{ row.cpk?.toFixed(2) ?? '—' }}</span>
  </template>
</el-table-column>
```

不要用 `font-family: monospace` 临时覆盖；统一走 `--font-family-mono`。

---

## 5. 密度、形状与动效

| 项目 | 规范 |
|---|---|
| 控件高度 | 默认 32px，小 28px，大 36px |
| 表格行高 | 36px；表头同高（`.el-table__cell` 用 `height: var(--table-row-height)` + 上下 padding 归零实现，多行内容仍会自然撑高） |
| 页面内边距 | 16px 20px 24px，由 `AppLayout` 的 `.main` 统一提供；`.page` 只负责 `max-width`，不再叠加 padding |
| 间距刻度 | 2 / 4 / 6 / 8 / 12 / 16 / 20 / 24 / 32 / 40 |
| 圆角 | 2 / 4 / 6 / 8 / 12 / 999；EP 基础 4px，卡片 6px，弹窗 8px |
| 阴影 | `0 1px 2px` / `0 1px 3px` / `0 4px 12px` / `0 12px 32px`，统一 `rgba(15,23,42,.06–.14)` |
| 动效 | 120ms 快速反馈、180ms 常规、240ms 展开；`cubic-bezier(.33,0,.67,1)` |
| 焦点 | 2px `--color-border-focus` 外描边，offset 2px，不得移除 |

Element Plus 关键映射（详见 `element-plus.scss`）：

| Element Plus 变量 | 令牌 |
|---|---|
| `--el-color-primary` | `--color-action-primary` |
| `--el-bg-color-page` | `--color-bg-page` |
| `--el-bg-color` | `--color-bg-surface` |
| `--el-text-color-primary` | `--color-text-primary` |
| `--el-border-color` | `--color-border` |
| `--el-border-radius-base` | `--radius-sm`（4px） |
| `--el-component-size` | `--control-height`（32px） |
| `--el-font-size-base` | `--font-size-base`（14px） |
| `--el-table-row-hover-bg-color` | `--p-blue-50` `#EFF6FC` |
| `--el-menu-bg-color` | `--color-bg-sidebar` |

> 页面级只允许通过语义令牌和 scoped 样式微调，不要重新定义 `--el-color-primary` 等全局变量。

### 5.1 全局动效层（`motion.scss`）

动效是状态变化的旁白，不参与信息表达。所有全局交互动画集中在 `styles/motion.scss`，页面不再自写时长与缓动。

| 场景 | 实现 | 参数 |
|---|---|---|
| 页面路由切换 | `page-enter`（Vue `<transition mode="out-in">`） | 只做进入：180ms 淡入 / 上移 4px；旧页立即卸载 |
| 登录 ↔ 布局 | `route-fade` | 只做进入淡入，不位移应用骨架 |
| 实体按钮 Hover | `.el-button` 全局规则 | 抬升 1px + `--shadow-sm`，120ms |
| 可交互卡片 Hover | `.card.is-interactive` / `[data-hover-lift]` | 抬升 2px + `--shadow-md` + 边框加深，180ms |
| 对话框 | Element Plus `dialog-fade` 覆盖 | 遮罩 180ms 淡入、120ms 淡出；弹窗 12px 落位 |
| 抽屉 | Element Plus `el-drawer-fade` 覆盖 | 位移 180ms 减速进入、120ms 加速离开 |
| 加载遮罩 | `.el-loading-mask` | 延迟 240ms 显示，120ms 淡入 |

路由切换的接线位置：`App.vue`（顶层）与 `AppLayout.vue` 的内容区 router-view。

```vue
<router-view v-slot="{ Component }">
  <transition name="page-enter" mode="out-in">
    <component :is="Component" />
  </transition>
</router-view>
```

页面切换**只做进入、不做离场**。`mode="out-in"` 会先等旧页离场再挂载新页；如果离场也有 120ms 动画，快速切换模块时中间会出现明显的空白帧，看起来就是“页面闪一下”。旧页立即卸载、新页直接从页面底色淡入，视觉上更接近内容刷新。

`v-loading` 的遮罩统一延迟 240ms 再出现：240ms 内完成的请求完全不显示转圈；更慢的请求仍有反馈。这样切换模块时不会出现“转圈刚出现就消失”的闪烁。延迟期间遮罩仍会拦截点击，避免重复提交。

卡片默认是静态容器：**只有显式声明可交互的卡片才做 Hover 抬升**，避免鼠标经过表格卡片时整块浮动。可点击卡片同时提供键盘等价与焦点描边：

```vue
<div class="card is-interactive" role="button" tabindex="0" @click="open"
     @keydown.enter="open" @keydown.space.prevent="open">
  ...
</div>
```

规则：

- 进入用 `--ease-decelerate`，离开用 `--ease-accelerate`；位移不超过 12px，不做全页缩放与无限循环动画。
- 表格行内按钮、按钮组、输入框组合按钮不做抬升，保持密集布局的接缝稳定。
- 弹窗与抽屉必须可 `Esc` 关闭；动画不得延迟焦点管理。
- `prefers-reduced-motion: reduce` 下所有过渡即时完成，位移/缩放归零，只保留颜色与边框等静态差异。
- 新增动效优先复用 `--duration-*`、`--ease-*`、`--motion-*` 令牌，不在页面里写 `0.3s`、`cubic-bezier(...)` 或 `translateY(-3px)`。

---

## 6. 业务语义配方

### 6.1 状态徽标（颜色 + 圆点 + 文本）

`main.scss` 提供 `.status-badge`，默认中性，内置 `is-success / is-warning / is-danger / is-info` 四种修饰。业务色通过 `--badge-*` 注入，避免为每个状态新增类。

```vue
<!-- APQP 阶段 -->
<span
  class="status-badge"
  :style="{
    '--badge-color': 'var(--color-phase-3)',
    '--badge-bg': 'var(--color-phase-3-soft)',
    '--badge-border': 'var(--color-phase-3-soft)',
  }"
>
  <span class="status-badge__text">P3 过程设计和开发</span>
</span>

<!-- FMEA AP：H→is-danger，M→is-warning，L→is-success -->
<span class="status-badge is-danger">AP H</span>
<span class="status-badge is-warning">AP M</span>
<span class="status-badge is-success">AP L</span>

<!-- 门禁：已通过 -->
<span class="status-badge is-success">已通过</span>
```

规则：

- 徽标内文字必须完整可见；空间不足时 `.status-badge__text` 单行截断，并通过 `+n`、详情抽屉或可聚焦的展开入口披露全量。
- 不要用 hover-only tooltip 承载“通过/驳回”等关键状态。
- 状态色不得作为唯一编码；圆点、文字、规则编号至少保留两项。

### 6.2 SPC WECO 判异

八条规则不各配一种彩虹色，而是按严重度四级着色：

| 规则 | 含义 | 严重度 | 令牌 |
|---|---|---|---|
| 1 | 1 点超出 3σ | 严重 | `--color-weco-1` |
| 2 | 连续 9 点在中心线同侧 | 主要 | `--color-weco-2` |
| 3 | 连续 6 点递增/递减 | 中等 | `--color-weco-3` |
| 4 | 连续 14 点交替上下 | 轻微 | `--color-weco-4` |
| 5 | 3 点中 2 点超出 2σ | 严重 | `--color-weco-5` |
| 6 | 5 点中 4 点超出 1σ | 主要 | `--color-weco-6` |
| 7 | 连续 15 点在 1σ 内 | 中等 | `--color-weco-7` |
| 8 | 连续 8 点在 1σ 外（两侧） | 轻微 | `--color-weco-8` |

控制图上的告警点必须同时显示规则编号；表格/提示条写“规则 1 · 超出 3σ”，不能只标红点。

ECharts 不能直接读取 CSS 变量，统一走 `utils/chartTheme.ts`，组件里不要写死十六进制：

```ts
import {
  initChart, chartTokens, chartTitle, chartTooltip, tooltipRow,
  axisCategory, axisValue, chartColor,
  wecoRuleOf, wecoColor, wecoLabel,
} from '@/utils/chartTheme'

const chart = initChart(el)          // 注册令牌主题后初始化，别直接 echarts.init
const rule = wecoRuleOf(point.reason) // 从后端 reason 里解析「规则 N」
chart.setOption({
  title: chartTitle('X̄ 控制图'),
  tooltip: chartTooltip({ trigger: 'item' }),
  xAxis: axisCategory(labels),
  yAxis: axisValue({ formatter: (v) => v.toFixed(4) }),
  series: [{ type: 'line', itemStyle: { color: wecoColor(rule) } }],
})
```

画布类组件（SVG / X6）不引 ECharts，改用 `utils/cssVar.ts` 的 `token()` 读取并缓存令牌；导出图片时把令牌解析成具体色值再写进脱离页面的 SVG。

### 6.3 门禁与审批

- 门禁状态用 `--color-gate-*`；审批状态用 `--color-approval-*`，不要混用。
- 已驳回必须同时显示驳回原因入口；已锁定必须说明锁定原因和解除路径。
- 通过/驳回按钮使用 Element Plus `type="primary"` / `type="danger"`，不要自造颜色。

### 6.4 图表配色

按顺序使用 `--color-chart-1..6`；控制限 `--color-chart-control-limit`，中心线 `--color-chart-center-line`，目标值 `--color-chart-target`。同一图表不超过 6 个数据系列；超出时改用小倍数图或筛选，不要继续增加颜色。

---

## 7. 弹性文本与紧凑 UI

这一节是后续页面开发的强制检查项，来源于 `compact-label-overflow`、`chip-collection-reflow`、`truncation-strategy`、`long-token-wrapping`、`number-tabular` 等规则。

### 7.1 单行截断

```vue
<div class="flex-row">
  <span class="text-truncate">{{ row.description }}</span>
  <el-button link type="primary" @click="openDetail(row)">详情</el-button>
</div>
```

```css
.flex-row {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}
```

要点：

- `.text-truncate` 必须配合父级 `min-width: 0`，否则 flex/grid 子项不会收缩。
- 截断只用于非关键、可恢复的信息；操作、错误、安全提示不得截断。
- 截断后必须提供可见的全量入口（详情、展开、抽屉、复制），不能只给 hover tooltip。

### 7.2 徽标与标签

- 徽标默认 `white-space: nowrap`，高度 22px，内边距 8px。
- 标签集合放不下时先换行（`flex-wrap: wrap`），不要把每个标签压到 2–3 个字。
- 超过 3 个标签时提供 `+n` 入口，`+n` 必须可点击/可聚焦，不能是纯装饰。
- 状态徽标不要做成可点击按钮；筛选 chip 才可点击，语义要分开。

### 7.3 表格

- 宽表用外层 `overflow-x: auto`，不要让页面整体横向滚动。
- 列宽明确：编号/状态/操作列固定宽度，描述列 `min-width` + 可伸缩。
- 数值列右对齐 + `tabular-nums`；文本列左对齐。
- 长零件号用 `.mono-num .text-nowrap`，并配复制按钮或详情入口。
- 行高 36px；不要为了塞内容把字号降到 12px 以下。
- 移动/窄屏（<768px）优先卡片化或横向滚动，不要隐藏关键列。

### 7.4 长 ID / URL / 批次号

```css
.text-wrap-anywhere {
  overflow-wrap: anywhere;
}
```

用于零件号、供应商代码、URL、哈希值等无空格长串；不要对中文正文使用 `word-break: break-all`，否则会出现任意断字。

### 7.5 表单

- 标签必须可见，不能只用 placeholder 当标签。
- 表单标签 13px / 500；控件高度 32px；表单项间距 12px。
- 错误信息紧贴字段下方，不要只在页面顶部汇总。
- 只读/锁定字段要明确标识原因，不要仅置灰。

### 7.5.1 输入法与回车

中文输入法用回车确认候选词时，这个回车会冒泡到外层，被「回车提交」监听器误判为提交。表单容器必须做组词保护：

```ts
let composing = false
let compositionEndedAt = 0

function guardEnter(event: KeyboardEvent) {
  if (event.key !== 'Enter' && event.keyCode !== 229) return
  if (composing || event.isComposing || event.keyCode === 229
    || Date.now() - compositionEndedAt < 80) {
    event.stopPropagation()
  }
}
```

模板上同时绑定 `@compositionstart` / `@compositionend`，以及**捕获阶段**的 `@keydown.capture` 和 `@keyup.capture`——有的组件监听 `keyup.enter`，只拦 keydown 不够。只阻止冒泡、不阻止默认行为，候选词上屏不受影响。`FormRenderer.vue` 已内置这套保护。

### 7.6 紧凑但不拥挤

- 桌面端最小可点击高度 28px；触屏/平板场景提升到 44px。
- 相邻操作按钮间距至少 8px，危险操作与普通操作分开。
- 一屏内不要同时出现 3 种以上强调色；状态色只出现在状态位置。
- 表格/表单区域之间用 16–24px 间距分组，不要用大面积彩色背景分区。

---

## 8. 页面开发检查清单

交付新页面前逐项确认：

- [ ] 没有写死颜色；只使用 `--color-*` / `--font-*` / `--space-*` 等语义令牌。
- [ ] 没有在页面里覆盖 `--el-*` 全局变量。
- [ ] 所有数值列右对齐并使用 `tabular-nums`。
- [ ] 零件号/批次号使用 `.mono-num`，长文本有可操作的全量入口。
- [ ] 状态同时具备颜色 + 文本/圆点/规则编号，不只靠颜色。
- [ ] 表格行高 36px，控件 32px，正文不小于 13px。
- [ ] 键盘焦点可见，Tab 顺序合理，弹窗可 Esc 关闭。
- [ ] 文本/背景对比度 ≥4.5:1；占位符不承载关键信息。
- [ ] 宽表有横向滚动容器；打印页面使用 `print-landscape` / `print-portrait`。
- [ ] 尊重 `prefers-reduced-motion`。
- [ ] `npm run type-check` 通过。

---

## 9. 迁移说明

1. 现有页面的 `--apqp-*` 仍然有效，不需要一次性替换。
2. 新代码优先使用 `--color-*`；修改旧页面时顺手把该页的原始十六进制替换为语义令牌。
3. 新增业务状态时，先在 `tokens/semantic.scss` 增加语义令牌，再在页面使用；不要在页面里临时发明颜色。
4. 当前只提供浅色主题；未来如需深色模式，在 `html.dark` 下覆盖第 2 层语义令牌即可，第 3 层 Element Plus 映射不需要改。
5. 修改主色或状态色时，只改 `primitive.scss` 与 `element-plus.scss` 中对应的成组 light/dark 变量，并重新跑对比度检查。
