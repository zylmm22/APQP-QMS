/* ============================================================================
 * 图表主题桥接（ECharts ⇄ 设计令牌）
 *
 * 设计系统把颜色定义在 CSS 变量里，ECharts 只认具体色值，因此所有图表都必须
 * 经由本文件读取令牌，禁止在组件里写死十六进制。改主题只改 tokens/*.scss。
 *
 * 提供三层能力：
 *   1. 令牌读取          cssVar / chartTokens / chartColor
 *   2. 业务语义          WECO_RULES / wecoColor / wecoRuleOf / wecoLabel
 *   3. 统一外观          buildChartTheme / initChart / axisX / axisY / chartTooltip
 * ========================================================================== */
import * as echarts from 'echarts'
import type { EChartsOption } from 'echarts'
import { cssVar } from '@/utils/cssVar'

export { cssVar }

/** 图表里用到的令牌集合，每次调用都重新读取，便于将来切换深色主题 */
export function chartTokens() {
  return {
    palette: [1, 2, 3, 4, 5, 6].map((index) => cssVar(`--color-chart-${index}`)),
    grid: cssVar('--color-chart-grid'),
    axis: cssVar('--color-chart-axis'),
    controlLimit: cssVar('--color-chart-control-limit'),
    centerLine: cssVar('--color-chart-center-line'),
    target: cssVar('--color-chart-target'),
    textPrimary: cssVar('--color-text-primary'),
    textSecondary: cssVar('--color-text-secondary'),
    textTertiary: cssVar('--color-text-tertiary'),
    border: cssVar('--color-border'),
    surface: cssVar('--color-bg-surface'),
    fontSans: cssVar('--font-family-sans', 'sans-serif'),
    fontMono: cssVar('--font-family-mono', 'monospace'),
    shadow: cssVar('--shadow-md'),
  }
}

/** 第 index 个数据系列的颜色，1 开始，超出 6 个循环使用 */
export function chartColor(index: number): string {
  const palette = chartTokens().palette.filter(Boolean)
  if (!palette.length) {
    return ''
  }
  return palette[(Math.max(1, index) - 1) % palette.length]
}

/* --------------------------------------------------------------- WECO 规则 */

export type WecoSeverity = 'critical' | 'major' | 'moderate' | 'minor'

export interface WecoRule {
  rule: number
  severity: WecoSeverity
  /** 一句话含义，表格与提示条使用 */
  meaning: string
  /** tooltip 里的紧凑写法 */
  short: string
}

/**
 * AIAG 八条判异规则。颜色按严重度四级收敛（§6.2），规则编号必须与颜色同时出现，
 * 不能只靠红点表达。
 */
export const WECO_RULES: Record<number, WecoRule> = {
  1: { rule: 1, severity: 'critical', meaning: '1 点超出 3σ 控制限', short: '超出 3σ' },
  2: { rule: 2, severity: 'major', meaning: '连续 9 点在中心线同侧', short: '9 点同侧' },
  3: { rule: 3, severity: 'moderate', meaning: '连续 6 点递增或递减', short: '6 点趋势' },
  4: { rule: 4, severity: 'minor', meaning: '连续 14 点交替上下', short: '14 点交替' },
  5: { rule: 5, severity: 'critical', meaning: '3 点中 2 点超出 2σ', short: '2/3 点超 2σ' },
  6: { rule: 6, severity: 'major', meaning: '5 点中 4 点超出 1σ', short: '4/5 点超 1σ' },
  7: { rule: 7, severity: 'moderate', meaning: '连续 15 点落在 1σ 内', short: '15 点在 1σ 内' },
  8: { rule: 8, severity: 'minor', meaning: '连续 8 点落在 1σ 外（两侧）', short: '8 点在 1σ 外' },
}

/** 从后端给的 reason 文本里取规则编号，例如「子组均值连续 9 点…（规则 2）」 */
export function wecoRuleOf(reason?: string | null): number | null {
  if (!reason) {
    return null
  }
  const match = reason.match(/规则\s*([1-8])/)
  return match ? Number(match[1]) : null
}

/** 规则对应的严重度颜色；未识别时退回控制限红 */
export function wecoColor(rule?: number | null): string {
  const info = rule ? WECO_RULES[rule] : undefined
  const severity = info?.severity ?? 'critical'
  return cssVar(`--color-weco-${severity}`, chartTokens().controlLimit)
}

/** 「规则 3 · 连续 6 点递增或递减」 */
export function wecoLabel(rule?: number | null): string {
  const info = rule ? WECO_RULES[rule] : undefined
  return info ? `规则 ${info.rule} · ${info.meaning}` : ''
}

/* ------------------------------------------------------------ 公共样式片段 */

/** 数值统一格式：和表格、表单保持同一小数位 */
export function fmtNumber(value: number | null | undefined, decimals = 4): string {
  if (value == null || !Number.isFinite(value)) {
    return '—'
  }
  return Number(value).toFixed(decimals)
}

/** 类目轴（横轴）：保留基线，刻度略过 */
export function axisCategory(data: string[], options: { fontSize?: number } = {}) {
  const tokens = chartTokens()
  return {
    type: 'category' as const,
    data,
    axisLine: { lineStyle: { color: tokens.axis } },
    axisTick: { show: false },
    axisLabel: { color: tokens.textTertiary, fontSize: options.fontSize ?? 11 },
  }
}

/** 数值轴（纵轴）：不要轴线，用淡虚线网格；标签用等宽数字 */
export function axisValue(options: { fontSize?: number; formatter?: (value: number) => string } = {}) {
  const tokens = chartTokens()
  return {
    type: 'value' as const,
    scale: true,
    axisLine: { show: false },
    axisTick: { show: false },
    splitLine: { lineStyle: { color: tokens.grid, type: 'dashed' as const } },
    axisLabel: {
      color: tokens.textTertiary,
      fontSize: options.fontSize ?? 11,
      fontFamily: tokens.fontMono,
      formatter: options.formatter,
    },
  }
}

/** 标题：14px / 600，左对齐，与卡片标题同一档 */
export function chartTitle(text: string) {
  return {
    text,
    left: 8,
    textStyle: {
      fontSize: 14,
      fontWeight: 600 as const,
      color: chartTokens().textPrimary,
      fontFamily: chartTokens().fontSans,
    },
  }
}

/**
 * Tooltip：白底 + 细边 + 轻阴影，和 Element Plus 的 popper 一致。
 * 数字用等宽数字渲染，避免每次移动鼠标时数值左右跳动。
 */
export function chartTooltip(overrides: Record<string, unknown> = {}) {
  const tokens = chartTokens()
  return {
    backgroundColor: tokens.surface,
    borderColor: tokens.border,
    borderWidth: 1,
    padding: [8, 10],
    textStyle: { color: tokens.textSecondary, fontSize: 12, fontFamily: tokens.fontSans },
    extraCssText: `box-shadow:${tokens.shadow};border-radius:6px;font-variant-numeric:tabular-nums;`,
    ...overrides,
  }
}

/** Tooltip 里的一行「标签：数值」，数值等宽 */
export function tooltipRow(label: string, value: string, color?: string): string {
  const dot = color
    ? `<span style="display:inline-block;width:7px;height:7px;border-radius:50%;background:${color};margin-right:6px;"></span>`
    : ''
  return `<div style="display:flex;gap:12px;justify-content:space-between;align-items:center;line-height:20px;">`
    + `<span>${dot}${label}</span>`
    + `<b style="font-variant-numeric:tabular-nums;">${value}</b></div>`
}

/** 图例：小方块折线样式，靠右上角，不抢标题 */
export function chartLegend() {
  const tokens = chartTokens()
  return {
    top: 6,
    right: 8,
    icon: 'roundRect',
    itemWidth: 10,
    itemHeight: 3,
    textStyle: { color: tokens.textSecondary, fontSize: 12 },
  }
}

/* --------------------------------------------------------- 主题注册与初始化 */

export const CHART_THEME_NAME = 'apqp-qms'

/** 由令牌生成的 ECharts 主题对象，颜色不在这里写死 */
export function buildChartTheme() {
  const tokens = chartTokens()
  return {
    color: tokens.palette,
    backgroundColor: 'transparent',
    textStyle: { fontFamily: tokens.fontSans, color: tokens.textSecondary },
    title: { textStyle: { color: tokens.textPrimary, fontWeight: 600 } },
    legend: { textStyle: { color: tokens.textSecondary } },
    tooltip: {
      backgroundColor: tokens.surface,
      borderColor: tokens.border,
      textStyle: { color: tokens.textSecondary },
    },
    categoryAxis: {
      axisLine: { lineStyle: { color: tokens.axis } },
      axisLabel: { color: tokens.textTertiary },
      splitLine: { show: false },
    },
    valueAxis: {
      axisLine: { show: false },
      axisLabel: { color: tokens.textTertiary },
      splitLine: { lineStyle: { color: tokens.grid, type: 'dashed' } },
    },
  }
}

let themeRegistered = false

function ensureTheme(): void {
  if (themeRegistered) {
    return
  }
  echarts.registerTheme(CHART_THEME_NAME, buildChartTheme())
  themeRegistered = true
}

/** 统一入口：注册令牌主题后初始化图表，组件不要直接调 echarts.init */
export function initChart(element: HTMLElement): echarts.ECharts {
  ensureTheme()
  return echarts.init(element, CHART_THEME_NAME)
}

/** 导出 PNG 时的画布底色，跟随主题表面色 */
export function chartBackground(): string {
  return chartTokens().surface || '#ffffff'
}

/** 组装 setOption 时统一合并基础主题与业务配置 */
export function withChartBase(option: EChartsOption): EChartsOption {
  const tokens = chartTokens()
  return {
    backgroundColor: 'transparent',
    textStyle: { fontFamily: tokens.fontSans, color: tokens.textSecondary },
    ...option,
  }
}
