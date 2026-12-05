<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import type { EChartsOption } from 'echarts'

/**
 * GR&R 结果的四张统计图。
 *
 * 图不在后端算：数据矩阵已经在页面上，均值图/极差图/交互作用图都能现算，
 * 这样试算（不落库）和历史研究（只读）走同一条渲染路径。
 */
const props = withDefaults(defineProps<{
  /** data[operator][trial][part] */
  data: number[][][] | null
  pctEv?: number | null
  pctAv?: number | null
  pctGrr?: number | null
  /** 零件变差占比：调用方按 PV/TV 精确算出，比 100−%GRR² 的近似准 */
  pctPv?: number | null
  tolerance?: number | null
}>(), {
  pctEv: null,
  pctAv: null,
  pctGrr: null,
  pctPv: null,
  tolerance: null,
})

const OPERATOR_COLORS = ['#2563eb', '#16a34a', '#d97706', '#7c3aed', '#dc2626']
const AXIS_LINE = { lineStyle: { color: '#94a3b8' } }
const SPLIT_LINE = { lineStyle: { color: '#e2e8f0', type: 'dashed' as const } }

const meanEl = ref<HTMLDivElement>()
const rangeEl = ref<HTMLDivElement>()
const varianceEl = ref<HTMLDivElement>()
const interactionEl = ref<HTMLDivElement>()

const charts: Partial<Record<'mean' | 'range' | 'variance' | 'interaction', echarts.ECharts>> = {}

/** A2 / D3 / D4 随子组容量变化（n = 试验次数） */
const A2: Record<number, number> = { 2: 1.88, 3: 1.023, 4: 0.729, 5: 0.577, 6: 0.483 }
const D3: Record<number, number> = { 2: 0, 3: 0, 4: 0, 5: 0, 6: 0, 7: 0.076, 8: 0.136 }
const D4: Record<number, number> = { 2: 3.267, 3: 2.574, 4: 2.282, 5: 2.114, 6: 2.004, 7: 1.924, 8: 1.864 }

const hasData = computed(() => {
  const data = props.data
  return !!data && data.length > 0 && data[0].length > 0 && data[0][0].length > 0
})

const operators = computed(() => (hasData.value ? props.data!.length : 0))
const trials = computed(() => (hasData.value ? props.data![0].length : 0))
const parts = computed(() => (hasData.value ? props.data![0][0].length : 0))
const partLabels = computed(() => Array.from({ length: parts.value }, (_, i) => `P${i + 1}`))

/** 每个评价人 × 零件：均值与极差（对次数取） */
const stats = computed(() => {
  if (!hasData.value) {
    return { means: [] as number[][], ranges: [] as number[][] }
  }
  const means: number[][] = []
  const ranges: number[][] = []
  for (let officer = 0; officer < operators.value; officer++) {
    const lineMean: number[] = []
    const lineRange: number[] = []
    for (let part = 0; part < parts.value; part++) {
      const values = props.data![officer].map((trial) => Number(trial[part]))
      const sum = values.reduce((acc, value) => acc + value, 0)
      lineMean.push(round(sum / values.length))
      lineRange.push(round(Math.max(...values) - Math.min(...values)))
    }
    means.push(lineMean)
    ranges.push(lineRange)
  }
  return { means, ranges }
})

const grandMean = computed(() => {
  const means = stats.value.means
  if (!means.length) {
    return 0
  }
  const flat = means.flat()
  return round(flat.reduce((acc, value) => acc + value, 0) / flat.length)
})

const meanRange = computed(() => {
  const ranges = stats.value.ranges
  if (!ranges.length) {
    return 0
  }
  const flat = ranges.flat()
  return round(flat.reduce((acc, value) => acc + value, 0) / flat.length)
})

const a2 = computed(() => A2[trials.value] ?? 0.577)
const d3 = computed(() => D3[trials.value] ?? 0)
const d4 = computed(() => D4[trials.value] ?? 2.114)

function round(value: number): number {
  return Math.round(value * 10000) / 10000
}

function lineOption(title: string, xLabels: string[], series: {
  name: string
  data: number[]
  color: string
}[], limits: { name: string; value: number; color: string }[]): EChartsOption {
  return {
    title: { text: title, left: 8, textStyle: { fontSize: 14, fontWeight: 600, color: '#0f172a' } },
    tooltip: { trigger: 'axis' },
    legend: { top: 6, right: 8, icon: 'roundRect', itemWidth: 10, itemHeight: 3 },
    grid: { left: 60, right: 56, top: 52, bottom: 40 },
    xAxis: {
      type: 'category',
      data: xLabels,
      axisLine: AXIS_LINE,
      axisTick: { show: false },
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      scale: true,
      axisLine: { show: false },
      axisTick: { show: false },
      splitLine: SPLIT_LINE,
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    series: series.map((item) => ({
      name: item.name,
      type: 'line',
      data: item.data,
      symbolSize: 5,
      lineStyle: { width: 1.6, color: item.color },
      itemStyle: { color: item.color },
      markLine: {
        silent: true,
        symbol: 'none',
        label: { position: 'insideEndTop', fontSize: 10, color: '#64748b' },
        data: limits.map((limit) => ({
          yAxis: limit.value,
          name: limit.name,
          lineStyle: { color: limit.color, type: 'dashed' as const },
        })),
      },
    })),
  }
}

function buildOptions() {
  if (!hasData.value) {
    return
  }
  const { means, ranges } = stats.value
  const seriesOf = (matrix: number[][]) => matrix.map((values, index) => ({
    name: `评价人 ${index + 1}`,
    data: values,
    color: OPERATOR_COLORS[index % OPERATOR_COLORS.length],
  }))

  charts.mean?.setOption(lineOption('均值图 X̄', partLabels.value, seriesOf(means), [
    { name: 'UCL', value: round(grandMean.value + a2.value * meanRange.value), color: '#dc2626' },
    { name: 'CL', value: grandMean.value, color: '#16a34a' },
    { name: 'LCL', value: round(grandMean.value - a2.value * meanRange.value), color: '#dc2626' },
  ]), true)

  charts.range?.setOption(lineOption('极差图 R', partLabels.value, seriesOf(ranges), [
    { name: 'UCL', value: round(d4.value * meanRange.value), color: '#dc2626' },
    { name: 'CL', value: meanRange.value, color: '#16a34a' },
    { name: 'LCL', value: round(d3.value * meanRange.value), color: '#dc2626' },
  ]), true)

  const grr = Number(props.pctGrr ?? 0)
  // %PV 由调用方按 PV/TV 精确算出；没传时退回 √(100−%GRR²) 的近似
  const pv = props.pctPv ? Number(props.pctPv) : Math.sqrt(Math.max(0, 10000 - grr * grr))
  charts.variance?.setOption({
    title: { text: '变差分量', left: 8, textStyle: { fontSize: 14, fontWeight: 600, color: '#0f172a' } },
    tooltip: { trigger: 'item', valueFormatter: (value: unknown) => `${Number(value).toFixed(1)}%` },
    grid: { left: 48, right: 24, top: 52, bottom: 32 },
    xAxis: {
      type: 'category',
      data: ['%EV', '%AV', '%GRR', '%PV'],
      axisLine: AXIS_LINE,
      axisTick: { show: false },
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      axisLine: { show: false },
      axisTick: { show: false },
      splitLine: SPLIT_LINE,
      axisLabel: { color: '#64748b', fontSize: 11, formatter: '{value}%' },
    },
    series: [{
      type: 'bar',
      barWidth: '46%',
      data: [
        { value: Number(props.pctEv ?? 0), itemStyle: { color: '#2563eb' } },
        { value: Number(props.pctAv ?? 0), itemStyle: { color: '#7c3aed' } },
        {
          value: grr,
          itemStyle: { color: grr > 30 ? '#dc2626' : grr > 10 ? '#d97706' : '#16a34a' },
        },
        { value: round(pv), itemStyle: { color: '#64748b' } },
      ],
      label: { show: true, position: 'top', fontSize: 11, formatter: '{c}%' },
    }],
  } as EChartsOption, true)

  // 交互作用图：每个零件一条折线，横轴是评价人
  charts.interaction?.setOption({
    title: {
      text: '交互作用图',
      left: 8,
      textStyle: { fontSize: 14, fontWeight: 600, color: '#0f172a' },
    },
    tooltip: { trigger: 'axis' },
    legend: { type: 'scroll', top: 6, right: 8, icon: 'roundRect', itemWidth: 10, itemHeight: 3 },
    grid: { left: 60, right: 24, top: 52, bottom: 40 },
    xAxis: {
      type: 'category',
      data: Array.from({ length: operators.value }, (_, i) => `评价人 ${i + 1}`),
      axisLine: AXIS_LINE,
      axisTick: { show: false },
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      scale: true,
      axisLine: { show: false },
      axisTick: { show: false },
      splitLine: SPLIT_LINE,
      axisLabel: { color: '#64748b', fontSize: 11 },
    },
    series: Array.from({ length: Math.min(parts.value, 10) }, (_, part) => ({
      name: `P${part + 1}`,
      type: 'line' as const,
      symbolSize: 5,
      data: means.map((line) => line[part]),
      lineStyle: { width: 1.3 },
    })),
  } as EChartsOption, true)
}

function renderAll() {
  if (!hasData.value) {
    return
  }
  buildOptions()
}

function resize() {
  Object.values(charts).forEach((chart) => chart?.resize())
}

onMounted(() => {
  const entries: [keyof typeof charts, HTMLDivElement | undefined][] = [
    ['mean', meanEl.value],
    ['range', rangeEl.value],
    ['variance', varianceEl.value],
    ['interaction', interactionEl.value],
  ]
  entries.forEach(([key, element]) => {
    if (element) {
      charts[key] = echarts.init(element)
    }
  })
  renderAll()
  window.addEventListener('resize', resize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  Object.values(charts).forEach((chart) => chart?.dispose())
})

watch(() => [props.data, props.pctEv, props.pctAv, props.pctGrr], renderAll, { deep: true })
</script>

<template>
  <div v-if="hasData" class="msa-charts">
    <div ref="meanEl" class="chart" />
    <div ref="rangeEl" class="chart" />
    <div ref="varianceEl" class="chart" />
    <div ref="interactionEl" class="chart" />
  </div>
  <el-empty v-else description="试算或查看一条研究后显示统计图" :image-size="72" />
</template>

<style scoped>
.msa-charts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(420px, 1fr));
  gap: 8px;
}

.chart {
  width: 100%;
  height: 280px;
}
</style>
