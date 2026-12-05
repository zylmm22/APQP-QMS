<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts'
import type { EChartsOption } from 'echarts'

export interface SpcPoint {
  /** 子组序号或批次号 */
  label: string
  value: number
  /** 是否触发判异规则 */
  violated?: boolean
  /** 判异原因（tooltip 显示） */
  reason?: string
}

const props = withDefaults(defineProps<{
  points: SpcPoint[]
  title?: string
  ucl?: number | null
  cl?: number | null
  lcl?: number | null
  unit?: string
  /** 显示位数：按设备分辨率推导或人工指定，控制轴刻度与 tooltip 一起对齐 */
  decimals?: number
}>(), {
  title: 'X̄ 控制图',
  ucl: null,
  cl: null,
  lcl: null,
  unit: '',
  decimals: 4,
})

/** 统一格式化：图表里的数值必须和表格里看到的一致 */
function fmt(value: number | null | undefined): string {
  if (value == null || value === undefined || !Number.isFinite(value)) {
    return '—'
  }
  return value.toFixed(props.decimals)
}

const container = ref<HTMLDivElement>()
let chart: echarts.ECharts | null = null

const axisRange = computed(() => {
  const values = props.points.map((point) => point.value)
  const bounds = [props.ucl, props.cl, props.lcl].filter(
    (value): value is number => value != null && value !== undefined && Number.isFinite(value),
  )
  const all = values.concat(bounds).filter((value) => Number.isFinite(value))
  if (all.length === 0) {
    return { min: undefined as number | undefined, max: undefined as number | undefined }
  }
  const min = Math.min(...all)
  const max = Math.max(...all)
  const padding = max === min ? Math.abs(max) * 0.01 || 1 : (max - min) * 0.08
  // 边界按显示位数取整，避免出现 100.365944 这类难读的刻度
  const factor = 10 ** props.decimals
  const round = (value: number) => Math.round(value * factor) / factor
  return { min: round(min - padding), max: round(max + padding) }
})

function buildOption(): EChartsOption {
  const labels = props.points.map((point) => point.label)
  const data = props.points.map((point) => ({
    value: point.value,
    itemStyle: point.violated ? { color: '#dc2626' } : undefined,
    spc: point,
  }))

  const markLines: NonNullable<EChartsOption['series']> extends unknown
    ? { yAxis: number; name: string; lineStyle: { color: string; type: 'dashed' | 'solid' } }[]
    : never = []
  if (props.ucl != null) {
    markLines.push({ yAxis: props.ucl, name: 'UCL', lineStyle: { color: '#dc2626', type: 'dashed' } })
  }
  if (props.cl != null) {
    markLines.push({ yAxis: props.cl, name: 'CL', lineStyle: { color: '#16a34a', type: 'solid' } })
  }
  if (props.lcl != null) {
    markLines.push({ yAxis: props.lcl, name: 'LCL', lineStyle: { color: '#dc2626', type: 'dashed' } })
  }

  return {
    title: { text: props.title, left: 8, textStyle: { fontSize: 14, fontWeight: 600, color: '#0f172a' } },
    // right 留够宽度，否则 UCL / LCL 的标签会被画布右边缘裁掉
    grid: { left: 64, right: 64, top: 48, bottom: 40 },
    tooltip: {
      trigger: 'item',
      formatter: (params: unknown) => {
        const item = params as { data: { spc: SpcPoint } }
        const { spc } = item.data
        const unit = props.unit ? ` ${props.unit}` : ''
        const reason = spc.reason ? `<br/><span style="color:#dc2626">判异：${spc.reason}</span>` : ''
        return `${spc.label}<br/>数值：${fmt(spc.value)}${unit}${reason}`
      },
    },
    xAxis: { type: 'category', data: labels, boundaryGap: false },
    // 控制限可能落在数据范围之外（如 UCL 高于所有实测点），必须把 UCL/LCL 一起纳入坐标轴范围，
    // 否则 ECharts 会把 markLine 裁掉，控制图看起来像没有控制限。
    yAxis: {
      type: 'value',
      scale: true,
      name: props.unit,
      min: axisRange.value.min,
      max: axisRange.value.max,
      axisLabel: { formatter: (value: number) => fmt(value) },
    },
    series: [{
      type: 'line',
      data,
      symbolSize: 6,
      lineStyle: { width: 1.5 },
      markLine: {
        silent: true,
        symbol: 'none',
        label: {
          position: 'insideEndTop',
          formatter: (params: unknown) => {
            const item = params as { name: string; value: number }
            return `${item.name} ${fmt(item.value)}`
          },
        },
        data: markLines,
      },
    }],
  }
}

function render() {
  if (!chart) {
    return
  }
  chart.setOption(buildOption(), true)
}

function resize() {
  chart?.resize()
}

onMounted(() => {
  if (container.value) {
    chart = echarts.init(container.value)
    render()
    window.addEventListener('resize', resize)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  chart?.dispose()
  chart = null
})

watch(() => [props.points, props.ucl, props.cl, props.lcl, props.title, props.decimals],
  render, { deep: true })

/** 导出临时分析报告时取当前图表的 PNG 截图；实例未就绪时返回 null。 */
function getDataURL(): string | null {
  return chart?.getDataURL({ type: 'png', pixelRatio: 2, backgroundColor: '#ffffff' }) ?? null
}

defineExpose({ getDataURL })
</script>

<template>
  <div ref="container" class="spc-chart"></div>
</template>

<style scoped>
.spc-chart {
  width: 100%;
  height: 320px;
}
</style>
