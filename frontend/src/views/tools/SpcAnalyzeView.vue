<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { WarningFilled } from '@element-plus/icons-vue'
import {
  spcApi,
  type SpcAnalyzeExportRequest,
  type SpcAnalyzeResult,
  type SpcSimulateRequest,
} from '@/api/quality'
import SpcChart, { type SpcPoint as ChartPoint } from '@/components/SpcChart.vue'

/**
 * SPC 临时分析：上传 Excel → 直接出控制图与能力指数，不落库。
 *
 * 与「SPC 过程能力」页的区别：那边的监控项要建项、同步控制计划、长期留数据；
 * 这里只做一次性的过程判断（来料批、试产批），关掉页面就没了。
 */
const router = useRouter()

const CHART_TYPES = [
  { value: 'XBAR-R', label: 'X̄-R 均值-极差（子组 2-10）' },
  { value: 'XBAR-S', label: 'X̄-S 均值-标准差（子组 ≥ 10 建议）' },
  { value: 'X-MR', label: 'X-MR 单值-移动极差（每行 1 个值）' },
  { value: 'P', label: 'P 不合格品率（不合格数 + 样本量）' },
  { value: 'NP', label: 'NP 不合格品数（样本量需恒定）' },
  { value: 'C', label: 'C 缺陷数（单位数恒定）' },
  { value: 'U', label: 'U 单位缺陷数（可变单位数）' },
]

const ATTRIBUTE = ['P', 'NP', 'C', 'U']

const params = reactive({
  chartType: 'XBAR-R',
  hasHeader: true,
  lsl: null as number | null,
  usl: null as number | null,
  cpkTarget: 1.33,
  sampleSize: null as number | null,
  targetRate: null as number | null,
  rules: [1, 2, 3, 4, 5, 6, 7, 8] as number[],
})

/** 与「SPC 过程能力」页同一套规则口径；这里只作用于本次分析，不落库 */
const RULE_LABELS = [
  '1 点超出 ±3σ',
  '连续 7 点位于中心线同一侧',
  '连续 7 点递增或递减',
  '连续 14 点上下交替',
  '3 点中 2 点超出同侧 2σ',
  '5 点中 4 点超出同侧 1σ',
  '连续 15 点位于 ±1σ 以内',
  '连续 8 点位于 ±1σ 以外',
]

const file = ref<File | null>(null)
const analyzing = ref(false)
const exporting = ref(false)
const result = ref<SpcAnalyzeResult | null>(null)
/** 数据来源：上传实测文件；或生成模拟数据（仅演示，不落库） */
const sourceMode = ref<'upload' | 'simulate'>('upload')

/** 分析当时的参数快照：导出报告用，避免用户改了表单后与屏幕上的结果对不上 */
interface AnalyzeSnapshot {
  fileName: string | null
  pattern: NonNullable<SpcSimulateRequest['pattern']> | null
  lsl: number | null
  usl: number | null
  cpkTarget: number | null
  sampleSize: number | null
  targetRate: number | null
  ruleMask: number
}
const snapshot = ref<AnalyzeSnapshot | null>(null)

type SpcChartHandle = { getDataURL: () => string | null }
const mainChartRef = ref<SpcChartHandle | null>(null)
const secondaryChartRef = ref<SpcChartHandle | null>(null)

/** 模拟参数：独立于上传参数，避免切换来源时改动上传表单 */
const simulateForm = reactive({
  lsl: 9 as number | null,
  usl: 11 as number | null,
  cpkTarget: 1.33 as number | null,
  sampleSize: 100 as number | null,
  targetRate: 0.005 as number | null,
  resolution: 0.01,
  subgroupCount: 25,
  subgroupSize: 5,
  anomalies: 0,
  pattern: 'IID' as NonNullable<SpcSimulateRequest['pattern']>,
  anomalyDirection: 'UP' as NonNullable<SpcSimulateRequest['anomalyDirection']>,
})

const isAttribute = computed(() => ATTRIBUTE.includes(params.chartType))
const isIndividuals = computed(() => params.chartType === 'X-MR')
const canAnalyze = computed(() => !analyzing.value
  && (sourceMode.value === 'upload' ? file.value != null : true))

/** 模拟模式说明：告诉用户这个模式用来演示哪条判异规则 */
const patternHint = computed(() => {
  switch (simulateForm.pattern) {
    case 'STRATIFY':
      return '分层：组内变差放大、组间均值几乎不动，连续 15 点落在 ±1σ 内，用来演示规则 7。'
    case 'TREND':
      return '趋势：均值从中心一路上漂 3σ，后段出现连续 7 点递增，用来演示规则 3（以及规则 2）。'
    case 'SHIFT':
      return '漂移：后半程整体抬高 1.5σ，出现连续同侧与 5 点 4 点超 1σ，用来演示规则 2 / 6。'
    default:
      return '平稳：纯随机正态数据，除「插入判异点」外不应出现判异；规则 7 偶发命中属正常假报警。'
  }
})

/** 切换数据来源时丢弃旧结果，避免把上传结果误认为模拟结果（或反之） */
watch(sourceMode, () => {
  result.value = null
  snapshot.value = null
})

function onFileChange(uploadFile: { raw?: File }) {
  file.value = uploadFile.raw ?? null
  result.value = null
  snapshot.value = null
}

function clearFile() {
  file.value = null
  result.value = null
  snapshot.value = null
}

/** 判异规则勾选 → 位掩码（bit0 = 规则 1） */
function ruleMask(): number {
  return params.rules.reduce((value, rule) => value | (1 << (rule - 1)), 0)
}

async function analyze() {
  if (sourceMode.value === 'simulate') {
    await runSimulate()
    return
  }
  if (!file.value) {
    ElMessage.warning('请先选择 Excel 文件')
    return
  }
  const form = new FormData()
  form.append('file', file.value)
  form.append('chartType', params.chartType)
  form.append('hasHeader', String(params.hasHeader))
  if (params.lsl != null) {
    form.append('lsl', String(params.lsl))
  }
  if (params.usl != null) {
    form.append('usl', String(params.usl))
  }
  if (params.cpkTarget != null) {
    form.append('cpkTarget', String(params.cpkTarget))
  }
  if (params.sampleSize != null) {
    form.append('sampleSize', String(params.sampleSize))
  }
  if (params.targetRate != null) {
    form.append('targetRate', String(params.targetRate))
  }
  const mask = ruleMask()
  if (!isAttribute.value) {
    form.append('ruleMask', String(mask))
  }
  analyzing.value = true
  try {
    const analyzed = await spcApi.analyze(form)
    result.value = analyzed
    snapshot.value = {
      fileName: file.value?.name ?? null,
      pattern: null,
      lsl: params.lsl,
      usl: params.usl,
      cpkTarget: params.cpkTarget,
      sampleSize: params.sampleSize,
      targetRate: params.targetRate,
      ruleMask: isAttribute.value ? 0 : mask,
    }
    ElMessage.success(`已分析 ${analyzed.rowCount} 组数据（未落库）`)
  } finally {
    analyzing.value = false
  }
}

/** 生成模拟样本并计算；接口不接收监控项 ID，不会写入正式 SPC 记录。 */
async function runSimulate() {
  if (!isAttribute.value) {
    if (simulateForm.lsl == null || simulateForm.usl == null || simulateForm.lsl >= simulateForm.usl) {
      ElMessage.warning('请先设置有效的规格上下限（LSL < USL）')
      return
    }
  }
  const mask = ruleMask()
  const body: SpcSimulateRequest = {
    chartType: params.chartType,
    lsl: simulateForm.lsl ?? undefined,
    usl: simulateForm.usl ?? undefined,
    cpkTarget: simulateForm.cpkTarget ?? undefined,
    ruleMask: isAttribute.value ? undefined : mask,
    resolution: simulateForm.resolution,
    subgroupCount: simulateForm.subgroupCount,
    subgroupSize: isAttribute.value || isIndividuals.value ? undefined : simulateForm.subgroupSize,
    anomalies: isAttribute.value ? 0 : simulateForm.anomalies,
    pattern: isAttribute.value ? undefined : simulateForm.pattern,
    anomalyDirection: isAttribute.value ? undefined : simulateForm.anomalyDirection,
    sampleSize: isAttribute.value ? (simulateForm.sampleSize ?? 100) : undefined,
    targetRate: isAttribute.value ? (simulateForm.targetRate ?? 0.005) : undefined,
  }
  analyzing.value = true
  try {
    const analyzed = await spcApi.analyzeSimulate(body)
    result.value = analyzed
    snapshot.value = {
      fileName: null,
      pattern: isAttribute.value ? null : simulateForm.pattern,
      lsl: isAttribute.value ? null : simulateForm.lsl,
      usl: isAttribute.value ? null : simulateForm.usl,
      cpkTarget: simulateForm.cpkTarget,
      sampleSize: isAttribute.value ? simulateForm.sampleSize ?? 100 : null,
      targetRate: isAttribute.value ? simulateForm.targetRate ?? 0.005 : null,
      ruleMask: isAttribute.value ? 0 : mask,
    }
    ElMessage.success(`已生成并分析 ${analyzed.rowCount} 组模拟数据（未保存）`)
  } finally {
    analyzing.value = false
  }
}

/** 收集当前图表截图；计数型只有一张图，副图为空 */
function chartImages(): string[] {
  return [mainChartRef.value?.getDataURL(), secondaryChartRef.value?.getDataURL()]
    .filter((item): item is string => typeof item === 'string' && item.length > 0)
}

/** 把内存里的分析结果交给后端生成 xlsx，全程不落库 */
async function exportReport() {
  const data = result.value
  const meta = snapshot.value
  if (!data) {
    ElMessage.warning('请先上传或生成分析数据后再导出')
    return
  }
  if (!meta) {
    ElMessage.warning('分析参数缺失，请重新分析后再导出')
    return
  }
  exporting.value = true
  try {
    const payload: SpcAnalyzeExportRequest = {
      chartType: data.chartType,
      source: data.source,
      fileName: meta.fileName,
      pattern: meta.pattern,
      headers: data.headers,
      rows: data.dataRows,
      lsl: meta.lsl,
      usl: meta.usl,
      cpkTarget: meta.cpkTarget,
      sampleSize: meta.sampleSize,
      targetRate: meta.targetRate,
      ruleMask: meta.ruleMask,
      images: chartImages(),
    }
    const filename = await spcApi.exportAnalyze(payload)
    ElMessage.success(`已导出 ${filename}（未落库）`)
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '导出失败')
  } finally {
    exporting.value = false
  }
}

function toPoints(series: { points: { label: string; value: string | null; violated: boolean; reason: string | null }[] } | undefined): ChartPoint[] {
  if (!series) {
    return []
  }
  return series.points
    .filter((point) => point.value != null)
    .map((point) => ({
      label: point.label,
      value: Number(point.value),
      violated: point.violated,
      reason: point.reason ?? undefined,
    }))
}

const previewRows = computed(() =>
  (result.value?.preview ?? []).map((line) => {
    const [label, ...values] = line
    return { label, values }
  }),
)

/** 下载一份三列示例表，省得用户猜格式。 */
function downloadTemplate() {
  const lines = isAttribute.value
    ? ['批次,不合格数,样本量', 'B-01,3,200', 'B-02,5,200', 'B-03,2,200', 'B-04,7,200', 'B-05,4,200']
    : ['批次,观测1,观测2,观测3,观测4,观测5',
      'S-01,10.02,10.05,9.98,10.01,10.04',
      'S-02,10.03,10.06,10.00,10.02,10.05',
      'S-03,9.99,10.01,10.04,10.03,10.02',
      'S-04,10.06,10.02,10.01,10.05,10.03',
      'S-05,10.00,10.04,10.02,9.98,10.01']
  // 带 BOM 的 UTF-8，Excel 打开中文表头不乱码
  const blob = new Blob(['﻿' + lines.join('\r\n')], { type: 'text/csv;charset=utf-8' })
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = isAttribute.value ? 'spc-attribute-template.csv' : 'spc-variable-template.csv'
  link.click()
  URL.revokeObjectURL(link.href)
}
</script>

<template>
  <div class="page print-portrait">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">SPC 临时分析</h1>
        <p class="page-desc">
          上传 .xlsx / .xls / .csv 分析实测数据，或生成模拟数据用于演示计算。
          计量型每行一个子组（第一列可以是批次号）；计数型每行为「不合格数, 样本量」。
          两种方式都不落库，模拟结果会标明来源。
        </p>
      </div>
      <div class="page-actions">
        <span class="no-drop-badge">
          <el-icon><WarningFilled /></el-icon>
          不落库 · 关闭页面即丢弃
        </span>
        <el-tooltip content="请先上传或生成分析数据后再导出" placement="bottom" :disabled="!!result">
          <span class="export-wrap">
            <el-button type="primary" :disabled="!result" :loading="exporting" @click="exportReport">
              导出报告
            </el-button>
          </span>
        </el-tooltip>
        <el-button @click="router.push('/tools/spc')">返回 SPC</el-button>
      </div>
    </div>

    <div class="card">
      <div class="card-head">
        <span class="card-title">数据与参数</span>
      </div>
      <el-form :model="params" label-width="96px" size="small">
        <el-form-item label="数据来源">
          <el-radio-group v-model="sourceMode">
            <el-radio-button value="upload">上传实测文件</el-radio-button>
            <el-radio-button value="simulate">生成模拟数据（仅演示）</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="控制图类型">
              <el-select v-model="params.chartType" style="width: 100%">
                <el-option v-for="item in CHART_TYPES" :key="item.value"
                           :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col v-if="sourceMode === 'upload'" :span="12">
            <el-form-item label="首行是表头">
              <el-switch v-model="params.hasHeader" />
              <el-button link type="primary" style="margin-left: 16px" @click="downloadTemplate">
                下载示例表
              </el-button>
            </el-form-item>
          </el-col>

          <template v-if="!isAttribute">
            <template v-if="sourceMode === 'upload'">
              <el-col :span="6">
                <el-form-item label="下限 LSL">
                  <el-input-number v-model="params.lsl" :precision="4" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :span="6">
                <el-form-item label="上限 USL">
                  <el-input-number v-model="params.usl" :precision="4" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :span="6">
                <el-form-item label="目标 Cpk">
                  <el-input-number v-model="params.cpkTarget" :precision="2" style="width: 100%" />
                </el-form-item>
              </el-col>
            </template>
            <template v-else>
              <el-col :span="6">
                <el-form-item label="下限 LSL">
                  <el-input-number v-model="simulateForm.lsl" :precision="4" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :span="6">
                <el-form-item label="上限 USL">
                  <el-input-number v-model="simulateForm.usl" :precision="4" style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :span="6">
                <el-form-item label="目标 Cpk">
                  <el-input-number v-model="simulateForm.cpkTarget" :precision="2" style="width: 100%" />
                </el-form-item>
              </el-col>
            </template>
            <el-col :span="24">
              <el-form-item label="判异规则">
                <el-checkbox-group v-model="params.rules" class="rule-group">
                  <el-checkbox v-for="(label, index) in RULE_LABELS" :key="index" :value="index + 1">
                    {{ label }}
                  </el-checkbox>
                </el-checkbox-group>
              </el-form-item>
            </el-col>
          </template>
          <template v-else>
            <el-col v-if="sourceMode === 'upload'" :span="6">
              <el-form-item label="固定样本量">
                <el-input-number v-model="params.sampleSize" :min="1" style="width: 100%"
                                 placeholder="只给一列时补齐" />
              </el-form-item>
            </el-col>
            <el-col v-else :span="6">
              <el-form-item label="样本量">
                <el-input-number v-model="simulateForm.sampleSize" :min="1" :max="10000"
                                 style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col v-if="sourceMode === 'upload'" :span="6">
              <el-form-item label="目标不合格率">
                <el-input-number v-model="params.targetRate" :precision="4" :step="0.001"
                                 style="width: 100%" placeholder="如 0.005" />
              </el-form-item>
            </el-col>
            <el-col v-else :span="6">
              <el-form-item label="目标不合格率">
                <el-input-number v-model="simulateForm.targetRate" :precision="4" :step="0.001"
                                 style="width: 100%" placeholder="如 0.005" />
              </el-form-item>
            </el-col>
          </template>
        </el-row>

        <el-form-item v-if="sourceMode === 'upload'" label="数据文件">
          <div class="file-row">
            <el-upload :auto-upload="false" :show-file-list="false" accept=".xlsx,.xls,.csv"
                       :on-change="onFileChange">
              <el-button>选择文件</el-button>
            </el-upload>
            <span v-if="file" class="file-name">{{ file.name }}</span>
            <span v-else class="muted">未选择</span>
            <el-button v-if="file" link type="danger" @click="clearFile">清除</el-button>
          </div>
        </el-form-item>

        <template v-if="sourceMode === 'simulate'">
          <el-row :gutter="16">
            <el-col :span="6">
              <el-form-item label="分辨率">
                <el-input-number v-model="simulateForm.resolution" :min="0.0001" :precision="4"
                                 :step="0.01" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="6">
              <el-form-item label="子组数">
                <el-input-number v-model="simulateForm.subgroupCount" :min="5" :max="200"
                                 style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col v-if="!isAttribute" :span="6">
              <el-form-item label="子组大小">
                <el-input-number v-model="simulateForm.subgroupSize" :min="2" :max="10"
                                 :disabled="isIndividuals" style="width: 100%" />
              </el-form-item>
            </el-col>
            <template v-if="!isAttribute">
              <el-col :span="6">
                <el-form-item label="插入判异点">
                  <el-input-number v-model="simulateForm.anomalies" :min="0" :max="10"
                                   style="width: 100%" />
                </el-form-item>
              </el-col>
              <el-col :span="6">
                <el-form-item label="判异点方向">
                  <el-select v-model="simulateForm.anomalyDirection"
                             :disabled="!simulateForm.anomalies" style="width: 100%">
                    <el-option label="向上越限" value="UP" />
                    <el-option label="向下越限" value="DOWN" />
                    <el-option label="上下交替" value="ALTERNATE" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="24">
                <el-form-item label="数据模式">
                  <el-radio-group v-model="simulateForm.pattern">
                    <el-radio-button value="IID">平稳</el-radio-button>
                    <el-radio-button value="STRATIFY">分层</el-radio-button>
                    <el-radio-button value="TREND">趋势</el-radio-button>
                    <el-radio-button value="SHIFT">漂移</el-radio-button>
                  </el-radio-group>
                </el-form-item>
              </el-col>
              <el-col :span="24">
                <p class="card-hint">{{ patternHint }}</p>
              </el-col>
            </template>
          </el-row>
        </template>

        <el-form-item>
          <el-button type="primary" :loading="analyzing" :disabled="!canAnalyze" @click="analyze">
            {{ sourceMode === 'simulate' ? '生成并分析（不保存）' : '开始分析' }}
          </el-button>
        </el-form-item>
      </el-form>
    </div>

    <template v-if="result">
      <el-alert v-if="result.source === 'SIMULATED'" type="warning" :closable="false" show-icon
                title="模拟数据 · 系统生成，未保存，仅用于演示计算，不能作为实测记录或审核证据"
                style="margin-bottom: 12px" />
      <el-alert v-else type="info" :closable="false" show-icon
                title="上传文件分析结果 · 未保存" style="margin-bottom: 12px" />
      <div v-if="result.variable" class="card">
        <div class="toolbar" style="margin-bottom: 4px">
          <span class="card-title">{{ result.chartType }}</span>
          <el-tag>子组容量 n={{ result.variable.subgroupSize }}</el-tag>
          <el-tag>子组数 {{ result.variable.subgroupCount }}</el-tag>
          <el-tag type="info">Cp {{ result.variable.cp ?? '—' }}</el-tag>
          <el-tag :type="Number(result.variable.cpk ?? 0) >= Number(result.variable.cpkTarget) ? 'success' : 'danger'">
            Cpk {{ result.variable.cpk ?? '—' }}
          </el-tag>
          <el-tag type="info">Pp {{ result.variable.pp ?? '—' }}</el-tag>
          <el-tag type="info">Ppk {{ result.variable.ppk ?? '—' }}</el-tag>
          <el-tag :type="result.variable.violations.length ? 'danger' : 'success'">
            {{ result.variable.capabilityVerdict }}
          </el-tag>
        </div>
        <SpcChart ref="mainChartRef" :points="toPoints(result.variable.xbarChart)"
                  :title="result.variable.xbarChart.title"
                  :ucl="Number(result.variable.xbarChart.ucl)" :cl="Number(result.variable.xbarChart.center)"
                  :lcl="Number(result.variable.xbarChart.lcl)" />
      </div>

      <div v-if="result.variable" class="card">
        <div class="card-head">
          <span class="card-title">{{ result.variable.secondaryChart.title }}</span>
        </div>
        <SpcChart ref="secondaryChartRef" :points="toPoints(result.variable.secondaryChart)"
                  :title="result.variable.secondaryChart.title"
                  :ucl="Number(result.variable.secondaryChart.ucl)"
                  :cl="Number(result.variable.secondaryChart.center)"
                  :lcl="Number(result.variable.secondaryChart.lcl)" />
      </div>

      <div v-if="result.attributeResult" class="card">
        <div class="card-head">
          <span class="card-title">{{ result.attributeResult.chart.title }}</span>
          <span class="metric-tags">
            <el-tag effect="plain">子组数 {{ result.attributeResult.subgroupCount }}</el-tag>
            <el-tag type="info" effect="plain">平均不合格率 {{ result.attributeResult.averageRate }}%</el-tag>
            <el-tag :type="result.attributeResult.violations.length ? 'danger' : 'success'">
              {{ result.attributeResult.verdict }}
            </el-tag>
          </span>
        </div>
        <SpcChart ref="mainChartRef" :points="toPoints(result.attributeResult.chart)"
                  :title="result.attributeResult.chart.title"
                  :ucl="Number(result.attributeResult.chart.ucl)"
                  :cl="Number(result.attributeResult.chart.center)"
                  :lcl="Number(result.attributeResult.chart.lcl)" />
      </div>

      <div class="card">
        <div class="toolbar" style="margin-bottom: 8px">
          <span class="card-title">数据预览</span>
          <el-tag>有效 {{ result.rowCount }} 组</el-tag>
          <el-tag type="info">数值列 {{ result.columnCount }}</el-tag>
          <el-tag>{{ result.chartType }}</el-tag>
          <el-tag :type="result.source === 'SIMULATED' ? 'warning' : 'info'">
            {{ result.source === 'SIMULATED' ? '模拟数据' : '上传数据' }}
          </el-tag>
        </div>
        <el-alert v-if="result.notes.length" type="info" :closable="false" show-icon
                  :title="result.notes.join('；')" style="margin-bottom: 12px" />
        <el-table :data="previewRows" border size="small" max-height="260">
          <el-table-column prop="label" label="批次" width="120" />
          <el-table-column v-for="(header, index) in result.headers.slice(0, 10)" :key="index"
                           :label="header || `第 ${index + 1} 列`">
            <template #default="{ row }">{{ row.values[index] ?? '—' }}</template>
          </el-table-column>
        </el-table>
        <div class="card-hint" style="margin-top: 6px">仅显示前 8 行、前 10 列</div>
      </div>

      <div class="card">
        <div class="card-head">
          <span class="card-title">判异与诊断</span>
        </div>
        <ul class="diag-list">
          <template v-if="result.variable">
            <li v-for="(item, index) in result.variable.diagnostics" :key="`d${index}`" class="diag-item">
              {{ item }}
            </li>
            <li v-for="(item, index) in result.variable.violations" :key="`v${index}`" class="diag-item diag-bad">
              第 {{ item.index + 1 }} 点：{{ item.type }}（值 {{ item.value }}）
            </li>
          </template>
          <template v-if="result.variable">
            <li v-for="(item, index) in result.variable.secondaryViolations ?? []" :key="`sv${index}`"
                class="diag-item diag-warn">
              {{ item.type }}（末值 {{ item.value ?? '—' }}）
            </li>
          </template>
          <template v-if="result.attributeResult">
            <li v-for="(item, index) in result.attributeResult.diagnostics" :key="`ad${index}`" class="diag-item">
              {{ item }}
            </li>
            <li v-for="(item, index) in result.attributeResult.violations" :key="`av${index}`"
                class="diag-item diag-bad">
              {{ item }}
            </li>
          </template>
          <li v-if="!result.variable?.diagnostics.length
            && !result.variable?.violations.length
            && !result.variable?.secondaryViolations?.length
            && !result.attributeResult?.diagnostics.length
            && !result.attributeResult?.violations.length" class="diag-item">
            无判异，过程处于统计受控状态。
          </li>
        </ul>
      </div>
    </template>
  </div>
</template>

<style scoped lang="scss">
/* 页头右上角：警示徽章与按钮统一 32px 高、6px 圆角、13px 字 */
.page-head .page-actions {
  display: inline-flex;
  flex-wrap: nowrap;
  align-items: center;
  gap: 8px;
}

.no-drop-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  box-sizing: border-box;
  height: 32px;
  padding: 0 12px;
  border: 1px solid #fb923c;
  border-radius: 6px;
  background: #fff7ed;
  color: #c2410c;
  font-size: 13px;
  font-weight: 600;
  line-height: 1;
  white-space: nowrap;

  .el-icon {
    font-size: 14px;
  }
}

.export-wrap {
  display: inline-flex;
}

.page-actions :deep(.el-button) {
  height: 32px;
  margin-left: 0;
  padding: 0 14px;
  border-radius: 6px;
  font-size: 13px;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
}

.file-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.file-name {
  font-size: 13px;
  color: var(--apqp-text);
}

.metric-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.diag-list {
  margin: 0;
  padding-left: 18px;
  font-size: 13px;
  line-height: 1.9;
}

.diag-item {
  color: var(--apqp-text-secondary);
}

.diag-bad {
  color: var(--apqp-danger);
}
.diag-warn {
  color: #d97706;
}

.rule-group {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 18px;

  :deep(.el-checkbox) {
    height: 24px;
    margin-right: 0;
    font-size: var(--apqp-font-sm);
  }
}
</style>
