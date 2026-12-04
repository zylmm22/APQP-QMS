<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  spcApi,
  type AttributeResult,
  type SpcMeasurement,
  type SpcResult,
  type SpcSubgroup,
  type SpcSummaryItem,
} from '@/api/quality'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import SpcChart, { type SpcPoint as ChartPoint } from '@/components/SpcChart.vue'
import type { UiTagType } from '@/types/ui'

const projectStore = useProjectStore()
const userStore = useUserStore()
const router = useRouter()
/** 录入、同步、位数与判异规则在后端都要求 spc.edit；查看与导出不需要 */
const canEdit = computed(() => userStore.hasPermission('spc.edit'))

const loading = ref(false)
const measurements = ref<SpcMeasurement[]>([])
const summary = ref<SpcSummaryItem[]>([])
const selectedId = ref<string | null>(null)
const result = ref<SpcResult | null>(null)
const attribute = ref<AttributeResult | null>(null)
const syncing = ref(false)
const importVisible = ref(false)
const importing = ref(false)
const subgroupText = ref('')
/** 首次加载完成后才响应顶栏项目切换，避免与 onMounted 重复请求 */
const ready = ref(false)

/** 计数型控制图：没有 Cp/Cpk，用过程平均不合格率表达 */
const ATTRIBUTE_TYPES = ['P', 'NP', 'C', 'U']
const isAttribute = (chartType: string | null | undefined) =>
  !!chartType && ATTRIBUTE_TYPES.includes(chartType.toUpperCase())

const current = computed(() => measurements.value.find((item) => item.id === selectedId.value) ?? null)

/* ------------------------------ 子组数据面板 ------------------------------ */
const subgroups = ref<SpcSubgroup[]>([])
const subgroupPanel = ref<string[]>([])
const subgroupsLoading = ref(false)

const subgroupRows = computed(() => subgroups.value.map((row) => ({
  ...row,
  values: parseValues(row.valuesJson),
})))

function parseValues(json: string): string[] {
  try {
    const parsed = JSON.parse(json)
    return Array.isArray(parsed) ? parsed.map((value: unknown) => String(value)) : []
  } catch {
    return []
  }
}

/** 子组列数 = 最大观测值个数，最多展示 10 列 */
const subgroupColumns = computed(() => {
  const width = subgroupRows.value.reduce((max, row) => Math.max(max, row.values.length), 0)
  return Array.from({ length: Math.min(10, width) }, (_, index) => index)
})

async function loadSubgroups() {
  if (!selectedId.value) {
    subgroups.value = []
    return
  }
  subgroupsLoading.value = true
  try {
    subgroups.value = await spcApi.subgroups(selectedId.value)
  } finally {
    subgroupsLoading.value = false
  }
}

/** 展开时才拉数据：列表页不需要把几千行子组带进来 */
function onPanelChange(active: string[]) {
  if (active.length) {
    loadSubgroups()
  }
}

/* ------------------------------ 显示位数 ------------------------------ */
const decimalsInput = ref<number | undefined>(undefined)

const decimals = computed(() => {
  if (decimalsInput.value !== undefined && decimalsInput.value != null) {
    return decimalsInput.value
  }
  return result.value?.decimals ?? 4
})

function format(value: string | number | null | undefined): string {
  if (value == null || value === undefined || value === '') {
    return '—'
  }
  const numeric = Number(value)
  return Number.isFinite(numeric) ? numeric.toFixed(decimals.value) : String(value)
}

/** 判异区间：单点写「第 N 点」，连续段写「第 a–b 点」 */
function violationRange(item: { index: number; startIndex: number }): string {
  const start = (item.startIndex ?? item.index) + 1
  const end = item.index + 1
  return start === end ? `第 ${end} 点` : `第 ${start}–${end} 点`
}

/**
 * 正态性统计量可能是 NaN（样本不足 / 零变差），统一显示成 —。
 * p 值常用到 1e-5 量级，一律 toFixed(4) 会显示成 0.0000，所以极小的值改科学计数。
 */
function formatStat(value: number | string | null | undefined): string {
  if (value == null || value === undefined || value === 'NaN') {
    return '—'
  }
  const numeric = Number(value)
  if (!Number.isFinite(numeric)) {
    return '—'
  }
  if (numeric !== 0 && Math.abs(numeric) < 1e-4) {
    return numeric.toExponential(1)
  }
  return numeric.toFixed(4)
}

async function saveDecimals() {
  if (!canEdit.value || !current.value) {
    return
  }
  await spcApi.updateMeasurement(current.value.id, {
    decimalPlaces: decimalsInput.value ?? null,
  } as Partial<SpcMeasurement>)
  ElMessage.success('显示位数已保存')
  await load()
}

/* ------------------------------ 判异规则 ------------------------------ */
/**
 * 八条判异规则按监控项独立开关（掩码 bit0 = 规则 1）。
 * 关掉的规则既不标红也不计入判异数，导出报告同口径。
 */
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

const rulePanel = ref(false)
const ruleSelection = ref<number[]>([])

function maskOf(rules: number[]): number {
  return rules.reduce((mask, rule) => mask | (1 << (rule - 1)), 0)
}

function rulesOf(mask: number | null | undefined): number[] {
  const value = mask ?? 255
  return RULE_LABELS.map((_, index) => index + 1).filter((rule) => (value & (1 << (rule - 1))) !== 0)
}

function syncRules() {
  ruleSelection.value = rulesOf(current.value?.ruleMask)
}

async function saveRules() {
  if (!canEdit.value || !current.value) {
    return
  }
  const mask = maskOf(ruleSelection.value)
  if (mask === 0) {
    ElMessage.warning('至少保留一条判异规则')
    ruleSelection.value = rulesOf(current.value.ruleMask)
    return
  }
  await spcApi.updateMeasurement(current.value.id, { ruleMask: mask } as Partial<SpcMeasurement>)
  await load()
}

function selectAllRules() {
  ruleSelection.value = RULE_LABELS.map((_, index) => index + 1)
  saveRules()
}

/** 占位提示用脚本拼装：模板属性里写 &#10; 会被 HTML 解码成真实换行，导致表达式语法错误 */
const importPlaceholder = computed(() => (isAttribute(current.value?.chartType)
  ? '例如（不合格数, 样本量）：\n3, 100\n5, 100'
  : '例如（每组 5 个值）：\n10.01, 9.98, 10.02, 10.00, 9.99\n10.03, 10.01, 9.97, 10.02, 10.00'))

function openImport() {
  subgroupText.value = ''
  importVisible.value = true
}

async function importSubgroupData() {
  const measurement = current.value
  if (!canEdit.value || !measurement) return

  const lines = subgroupText.value.split(/\r?\n/).map((line) => line.trim()).filter(Boolean)
  if (lines.length < 2 || lines.length > 500) {
    ElMessage.warning('请输入 2–500 行子组数据')
    return
  }
  // 计数型控制图（P / NP / C / U）每组只存「不合格数 + 样本量」两个值
  const expected = isAttribute(measurement.chartType) ? 2 : measurement.subgroupSize
  const data: number[][] = []
  for (let index = 0; index < lines.length; index += 1) {
    const values = lines[index].split(/[\t,; ]+/).filter(Boolean).map(Number)
    if (values.length !== expected || values.some((value) => !Number.isFinite(value))) {
      ElMessage.warning(`第 ${index + 1} 行应包含 ${expected} 个有效数字`)
      return
    }
    data.push(values)
  }

  try {
    await ElMessageBox.confirm(
      `导入 ${data.length} 组数据会覆盖「${measurement.code} ${measurement.name}」当前全部子组记录。继续？`,
      '导入实际测量数据',
      { type: 'warning', confirmButtonText: '覆盖并导入', cancelButtonText: '取消' },
    )
  } catch {
    return
  }

  importing.value = true
  try {
    const labels = data.map((_, index) => `S${index + 1}`)
    const count = await spcApi.importSubgroups(measurement.id, labels, data)
    importVisible.value = false
    ElMessage.success(`已导入 ${count} 组实际测量数据`)
    await load()
    if (subgroupPanel.value.length) await loadSubgroups()
  } finally {
    importing.value = false
  }
}

const CPK_TYPE = (value: string | null, target: string): UiTagType => {
  if (value == null) {
    return 'info'
  }
  return Number(value) >= Number(target) ? 'success' : 'danger'
}

function toChartPoints(series: SpcResult['xbarChart'] | undefined): ChartPoint[] {
  if (!series) {
    return []
  }
  return series.points.map((point) => ({
    label: point.label,
    value: Number(point.value),
    violated: point.violated,
    reason: point.reason ?? undefined,
  }))
}

async function load() {
  if (!projectStore.currentId) {
    return
  }
  loading.value = true
  try {
    measurements.value = await spcApi.measurements(projectStore.currentId)
    summary.value = await spcApi.summary(projectStore.currentId)
    if (measurements.value.length && !measurements.value.some((item) => item.id === selectedId.value)) {
      selectedId.value = measurements.value[0].id
    }
    await compute()
  } finally {
    loading.value = false
  }
}

async function compute() {
  result.value = null
  attribute.value = null
  subgroups.value = []
  if (!selectedId.value) {
    return
  }
  const measurement = measurements.value.find((item) => item.id === selectedId.value)
  // 切换监控项时用该监控项自己保存的位数，避免上一个项的设置串过来
  decimalsInput.value = measurement?.decimalPlaces ?? undefined
  syncRules()
  if (isAttribute(measurement?.chartType)) {
    try {
      attribute.value = await spcApi.computeAttribute(selectedId.value)
    } catch {
      attribute.value = null
    }
    if (subgroupPanel.value.length) {
      await loadSubgroups()
    }
    return
  }
  try {
    result.value = await spcApi.compute(selectedId.value)
  } catch {
    result.value = null
  }
  if (subgroupPanel.value.length) {
    await loadSubgroups()
  }
}

/**
 * 从控制计划同步监控项。
 * 只有「已批准」的 CP 才会同步——草稿阶段的工序还在改，同步进来会让控制图对应不存在的工艺。
 */
async function syncFromCp() {
  if (!canEdit.value || !projectStore.currentId) {
    return
  }
  try {
    await ElMessageBox.confirm(
      '只同步「已发布」控制计划里的过程特性；草稿 CP 会被跳过。继续？',
      '从控制计划同步监控项',
      { type: 'warning' },
    )
  } catch {
    return
  }
  syncing.value = true
  try {
    const synced = await spcApi.syncControlPlan(projectStore.currentId)
    const noSpc = synced.skippedNoSpc ? `，未勾选 SPC 跳过 ${synced.skippedNoSpc}` : ''
    ElMessage.success(
      `同步完成：新增 ${synced.inserted}，更新 ${synced.updated}，已存在 ${synced.skipped}`
      + `${noSpc}（来自 ${synced.plans} 份已发布 CP）`,
    )
    if (synced.missingLimits > 0) {
      const names = synced.missingLimitItems.slice(0, 3).join('、')
      const more = synced.missingLimits > 3 ? ` 等 ${synced.missingLimits} 项` : ''
      ElMessage.warning({
        message: `有 ${synced.missingLimits} 个计量型监控项缺少数值规格限，Cpk 无法计算：${names}${more}。请在控制计划的 SPC 区填写 LSL/USL 后重新同步。`,
        duration: 8000,
      })
    }
    await load()
  } finally {
    syncing.value = false
  }
}

/** 导出 SPC 报告（A4 纵向归档件）。 */
async function exportReport(format: 'docx' | 'xlsx') {
  const measurement = current.value
  if (!measurement) {
    ElMessage.warning('请先选择监控项')
    return
  }
  try {
    await spcApi.exportReport(measurement.id, format, measurement.code)
    ElMessage.success(`已导出 ${format.toUpperCase()} 报告`)
  } catch (error) {
    ElMessage.error((error as Error).message || '导出失败')
  }
}

onMounted(async () => {
  if (!projectStore.projects.length) {
    await projectStore.load()
  }
  await load()
  ready.value = true
})

/** 顶栏切换项目后重新加载 */
watch(() => projectStore.currentId, (id) => {
  if (ready.value && id) {
    load()
  }
})
</script>

<template>
  <div class="page print-portrait">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">SPC 过程能力</h1>
        <p class="page-desc">
          控制图按 AIAG 公式计算控制限与 Cp / Cpk / Pp / Ppk，判异规则逐点标注；
          监控项来自勾选了「应用 SPC」的控制计划行。
        </p>
      </div>
      <div class="page-actions">
        <el-button v-if="canEdit" :disabled="!selectedId" @click="openImport">录入实际数据</el-button>
        <el-button v-if="canEdit" type="primary" plain :loading="syncing" @click="syncFromCp">
          从控制计划同步
        </el-button>
        <el-button :disabled="!selectedId || (!result && !attribute)" @click="exportReport('docx')">
          导出 Word
        </el-button>
        <el-button :disabled="!selectedId || (!result && !attribute)" @click="exportReport('xlsx')">
          导出 Excel
        </el-button>
        <el-button type="success" plain @click="router.push('/tools/spc/analyze')">
          Excel 临时分析
        </el-button>
      </div>
    </div>

    <div class="toolbar">
      <el-select v-model="selectedId" placeholder="选择监控项" class="toolbar-select-wide" @change="compute">
        <el-option v-for="item in measurements" :key="item.id"
                   :label="`${item.code} ${item.name}`" :value="item.id" />
      </el-select>

      <template v-if="selectedId">
        <span class="muted">显示位数</span>
        <el-input-number v-model="decimalsInput" :min="0" :max="6" :step="1" size="small"
                         style="width: 90px" placeholder="自动" controls-position="right"
                         :disabled="!canEdit" @change="saveDecimals" />
        <span class="muted">{{ decimalsInput === undefined ? '自动（按分辨率）' : '' }}</span>

        <el-popover v-model:visible="rulePanel" placement="bottom-start" :width="330" trigger="click">
          <template #reference>
            <el-button size="small" :disabled="!canEdit">
              判异规则（{{ ruleSelection.length }}/8）
            </el-button>
          </template>
          <div class="rule-panel">
            <div class="rule-panel-head">
              <span class="rule-panel-title">启用的判异规则</span>
              <el-button link type="primary" size="small" @click="selectAllRules">全选</el-button>
            </div>
            <el-checkbox-group v-model="ruleSelection" class="rule-list" @change="saveRules">
              <el-checkbox v-for="(label, index) in RULE_LABELS" :key="index" :value="index + 1">
                {{ label }}
              </el-checkbox>
            </el-checkbox-group>
            <div class="rule-panel-tip">
              关掉的规则不参与判定，页面标红与导出报告同步生效。
            </div>
          </div>
        </el-popover>

        <el-tag v-if="current && !isAttribute(current.chartType) && current.lsl == null && current.usl == null"
                type="warning" effect="plain">未设规格限</el-tag>
        <el-tag v-else-if="current && (current.lsl != null || current.usl != null)"
                type="info" effect="plain">
          规格限 {{ current.lsl ?? '—' }} ~ {{ current.usl ?? '—' }}
        </el-tag>
      </template>

      <span class="toolbar-spacer" />
      <span v-if="result" class="muted num">
        {{ result.subgroupCount }} 组 × n={{ result.subgroupSize }}
      </span>
    </div>

    <!-- 子组明细：默认收起，展开时才拉数据 -->
    <div v-if="selectedId && !attribute" class="card">
      <el-collapse v-model="subgroupPanel" @change="onPanelChange">
        <el-collapse-item name="subgroups"
                          :title="`子组数据${result ? `（${result.subgroupCount} 组）` : ''}`">
          <el-table v-loading="subgroupsLoading" :data="subgroupRows" size="small" border
                    max-height="360">
            <el-table-column prop="seq" label="序号" width="64" align="center" />
            <el-table-column prop="batchNo" label="批次" width="110" />
            <el-table-column v-for="index in subgroupColumns" :key="index"
                             :label="`x${index + 1}`" min-width="86" align="right">
              <template #default="{ row }">
                <span class="num">{{ format(row.values[index]) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="均值" width="100" align="right">
              <template #default="{ row }">
                <span class="num">{{ format(row.meanValue) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="极差" width="100" align="right">
              <template #default="{ row }">
                <span class="num">{{ format(row.rangeValue) }}</span>
              </template>
            </el-table-column>
          </el-table>
        </el-collapse-item>
      </el-collapse>
    </div>

    <div class="card card-flush">
      <el-table border :data="summary" size="small" highlight-current-row
                @current-change="(row: SpcSummaryItem) => { if (row) { selectedId = row.id; compute() } }">
        <el-table-column prop="code" label="编号" width="180" show-overflow-tooltip />
        <el-table-column prop="name" label="监控项" min-width="140" />
        <el-table-column prop="chartType" label="控制图" width="100" />
        <el-table-column prop="subgroupCount" label="子组数" width="80" align="center" />
        <el-table-column label="Cpk" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="CPK_TYPE(row.cpk, row.cpkTarget)">
              {{ row.cpk ?? '—' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="ppk" label="Ppk" width="80" align="center" />
        <el-table-column prop="sigmaWithin" label="组内 σ" width="90" align="center" />
        <el-table-column label="判异" width="80" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.violations" type="danger" size="small">{{ row.violations }}</el-tag>
            <span v-else class="muted">0</span>
          </template>
        </el-table-column>
        <el-table-column prop="verdict" label="判定" min-width="180" show-overflow-tooltip />
        <!-- 来源控制计划在其批准后被改过时，这里的结论建立在一个已经变过的前提上 -->
        <el-table-column label="来源" width="120" align="center">
          <template #default="{ row }">
            <el-tooltip v-if="row.staleReason" :content="row.staleReason" placement="left">
              <el-tag type="warning" size="small" effect="plain">来源已变更</el-tag>
            </el-tooltip>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <template v-if="result">
      <div class="card">
        <div class="card-head">
          <span class="card-title">{{ current?.name }} · {{ result.chartType }}</span>
          <span class="metric-tags">
            <el-tag effect="plain">n={{ result.subgroupSize }}</el-tag>
            <el-tag effect="plain">子组 {{ result.subgroupCount }}</el-tag>
            <el-tag type="info" effect="plain">Cp {{ format(result.cp) }}</el-tag>
            <el-tag :type="CPK_TYPE(result.cpk, result.cpkTarget)" effect="plain">
              Cpk {{ format(result.cpk) }}
            </el-tag>
            <el-tag type="info" effect="plain">Pp {{ format(result.pp) }}</el-tag>
            <el-tag :type="CPK_TYPE(result.ppk, result.cpkTarget)" effect="plain">
              Ppk {{ format(result.ppk) }}
            </el-tag>
            <el-tag type="warning" effect="plain">目标 Cpk ≥ {{ result.cpkTarget }}</el-tag>
            <el-tag :type="result.violations.length ? 'danger' : 'success'">
              {{ result.capabilityVerdict }}
            </el-tag>
          </span>
        </div>
        <SpcChart :points="toChartPoints(result.xbarChart)" :title="result.xbarChart.title"
                  :ucl="Number(result.xbarChart.ucl)" :cl="Number(result.xbarChart.center)"
                  :lcl="Number(result.xbarChart.lcl)" :unit="current?.unit ?? ''"
                  :decimals="result.decimals" />
      </div>

      <div class="card">
        <div class="card-head">
          <span class="card-title">{{ result.secondaryChart.title }}</span>
        </div>
        <SpcChart :points="toChartPoints(result.secondaryChart)" :title="result.secondaryChart.title"
                  :ucl="Number(result.secondaryChart.ucl)" :cl="Number(result.secondaryChart.center)"
                  :lcl="Number(result.secondaryChart.lcl)" :decimals="result.decimals" />
      </div>

      <div v-if="result.violations.length || result.secondaryViolations?.length
                 || result.diagnostics.length" class="card">
        <div class="card-head">
          <span class="card-title">判异与诊断</span>
          <span class="card-hint">
            均值图 {{ result.violations.length }} 段 · 副图 {{ result.secondaryViolations?.length ?? 0 }} 处
            （一段连续点只报一次）
          </span>
        </div>
        <ul class="diag-list">
          <li v-for="(item, index) in result.diagnostics" :key="`d${index}`" class="diag-item">
            {{ item }}
          </li>
          <li v-for="(item, index) in result.violations" :key="`v${index}`" class="diag-item diag-bad">
            {{ violationRange(item) }}：{{ item.type }}（末值 {{ format(item.value) }}）
          </li>
          <li v-for="(item, index) in result.secondaryViolations ?? []" :key="`sv${index}`"
              class="diag-item diag-warn">
            {{ violationRange(item) }}：{{ item.type }}（值 {{ format(item.value) }}）
          </li>
        </ul>
      </div>

      <!-- 正态性：Cp/Cpk 与 ±1σ/±2σ 判异区间都以正态为前提 -->
      <div class="card">
        <div class="card-head">
          <span class="card-title">正态性检验</span>
          <span class="metric-tags">
            <el-tag :type="result.normality.normal ? 'success' : 'warning'" effect="plain">
              {{ result.normality.verdict }}
            </el-tag>
            <el-tag type="info" effect="plain">A² {{ formatStat(result.normality.statistic) }}</el-tag>
            <el-tag type="info" effect="plain">p={{ formatStat(result.normality.pValue) }}</el-tag>
            <el-tag effect="plain">n={{ result.normality.sampleSize }}</el-tag>
          </span>
        </div>
        <p class="normality-note" :class="{ 'is-bad': !result.normality.normal }">
          Anderson–Darling 检验（参数由样本估计）。p ≥ 0.05 视为符合正态。
          <template v-if="!result.normality.normal">
            数据偏离正态时，Cp / Cpk / Pp / Ppk 与 ±1σ、±2σ 判异区间的理论依据不成立，
            结论只能作参考 —— 建议先查明原因（混批、双峰、截尾）或改用计数型控制图。
          </template>
        </p>
      </div>
    </template>

    <!-- 计数型：P / NP / C / U -->
    <template v-if="attribute">
      <div class="card">
        <div class="card-head">
          <span class="card-title">{{ current?.name }} · {{ attribute.chart.title }}</span>
          <span class="metric-tags">
            <el-tag effect="plain">子组数 {{ attribute.subgroupCount }}</el-tag>
            <el-tag type="info" effect="plain">平均不合格率 {{ attribute.averageRate }}%</el-tag>
            <el-tag type="warning" effect="plain">中心线 {{ attribute.chart.center }}</el-tag>
            <el-tag :type="attribute.violations.length ? 'danger' : 'success'">
              {{ attribute.verdict }}
            </el-tag>
          </span>
        </div>
        <ul class="diag-list">
          <li v-for="(item, index) in attribute.diagnostics" :key="`ad${index}`" class="diag-item">
            {{ item }}
          </li>
          <li v-for="(item, index) in attribute.violations" :key="`av${index}`" class="diag-item diag-bad">
            {{ item }}
          </li>
        </ul>
      </div>
    </template>

    <el-empty v-else-if="!loading && !result" description="暂无控制图数据" />

    <el-dialog v-model="importVisible" title="录入实际测量数据" width="620px">
      <el-alert type="warning" :closable="false" show-icon
                title="导入将覆盖当前监控项的全部子组数据，请先备份需要保留的数据。" />
      <p class="card-hint">
        每行一组，按逗号、空格或 Tab 分隔，不含批次号。
        <template v-if="isAttribute(current?.chartType)">
          计数型控制图每组填「不合格数 + 样本量」两个数字。
        </template>
        <template v-else>每行必须有 {{ current?.subgroupSize }} 个数字。</template>
      </p>
      <el-input v-model="subgroupText" type="textarea" :rows="10" resize="vertical"
                :placeholder="importPlaceholder" />
      <template #footer>
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" :loading="importing" :disabled="!selectedId" @click="importSubgroupData">
          覆盖并导入
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.metric-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.diag-list {
  margin: 0;
  padding-left: 18px;
  font-size: var(--apqp-font-sm);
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

/* 判异规则 popover：8 条规则竖排，勾选即保存 */
.rule-panel {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rule-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.rule-panel-title {
  font-size: var(--apqp-font-sm);
  font-weight: 600;
  color: var(--apqp-text);
}

.rule-list {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;

  :deep(.el-checkbox) {
    height: 26px;
    margin-right: 0;
    font-size: var(--apqp-font-sm);
  }
}

.rule-panel-tip {
  font-size: 12px;
  line-height: 1.6;
  color: var(--apqp-text-muted);
}

.normality-note {
  margin: 0;
  font-size: var(--apqp-font-sm);
  line-height: 1.7;
  color: var(--apqp-text-secondary);
}

.normality-note.is-bad {
  color: var(--apqp-danger);
}
</style>
