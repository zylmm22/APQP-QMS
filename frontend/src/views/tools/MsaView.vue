<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown, QuestionFilled } from '@element-plus/icons-vue'
import MsaCharts from '@/components/MsaCharts.vue'
import {
  gaugeApi,
  msaApi,
  msaPlanApi,
  type GrrResult,
  type GrrAnovaResult,
  type MsaGauge,
  type MsaPlan,
  type MsaStudy,
} from '@/api/quality'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import type { UiTagType } from '@/types/ui'

const projectStore = useProjectStore()
const userStore = useUserStore()
/** 保存与删除研究在后端要求 msa.edit；查看、导出、试算不需要 */
const canEdit = computed(() => userStore.hasPermission('msa.edit'))

const studies = ref<MsaStudy[]>([])
const gauges = ref<MsaGauge[]>([])
/** 公司级 MSA 计划：立项点「带入」把量具与特性填进来，研究保存后自动回写 */
const plans = ref<MsaPlan[]>([])
const loading = ref(false)
/** 首次加载完成后才响应顶栏项目切换 */
const ready = ref(false)
const preview = ref<GrrResult | null>(null)
const anova = ref<GrrAnovaResult | null>(null)
const saving = ref(false)
/** 计算方法：均值-极差（快、传统）或 ANOVA（AIAG 第四版推荐，能拆交互作用） */
const method = ref<'XR' | 'ANOVA'>('ANOVA')

const JUDGMENT_TYPE: Record<string, UiTagType> = {
  接受: 'success',
  条件接受: 'warning',
  不接受: 'danger',
}

const header = reactive({
  code: 'MSA-' + String(Date.now()).slice(-6),
  gaugeId: '' as string,
  gaugeName: '数显千分尺',
  gaugeCode: 'G-001',
  charName: '阻值精度',
  tolerance: 2.0,
})

/** 从台账选量具：名称 / 编号 / 分辨力都由台账带出，不在这里手输。 */
function onGaugeChange(id: string) {
  const gauge = gauges.value.find((item) => item.id === id)
  if (!gauge) {
    return
  }
  header.gaugeName = gauge.name
  header.gaugeCode = gauge.code
}

/** 3 评价人 × 3 次 × 10 零件，空值以 0 占位，保存时校验。 */
const PARTS = 10
const OPERATORS = 3
const TRIALS = 3

const data = ref<number[][][]>(
  Array.from({ length: OPERATORS }, () =>
    Array.from({ length: TRIALS }, () => Array.from({ length: PARTS }, () => 0)),
  ),
)

const flatRows = computed(() => {
  const rows: { operator: number; trial: number; values: number[] }[] = []
  for (let operator = 0; operator < OPERATORS; operator++) {
    for (let trial = 0; trial < TRIALS; trial++) {
      rows.push({ operator, trial, values: data.value[operator][trial] })
    }
  }
  return rows
})

async function load() {
  if (!projectStore.currentId) {
    return
  }
  loading.value = true
  try {
    const [list, gaugeList, planList] = await Promise.all([
      msaApi.studies(projectStore.currentId),
      gaugeApi.list({ status: '在用' }),
      msaPlanApi.list({}),
    ])
    studies.value = list
    gauges.value = gaugeList
    plans.value = planList
  } finally {
    loading.value = false
  }
}

/** 待完成的公司级计划（已完成的留在台账页查看） */
const pendingPlans = computed(() => plans.value.filter((item) => item.status !== '已完成'))

/** 计划面板默认收起：它是台账下发来的任务，不是这个页面的主线 */
const planPanel = ref<string[]>([])

/** 从公司级计划立项：量具、特性、公差一次带出，不用重录 */
function usePlan(plan: MsaPlan) {
  if (plan.gaugeId) {
    header.gaugeId = plan.gaugeId
  }
  header.gaugeName = plan.gaugeName ?? header.gaugeName
  header.gaugeCode = plan.gaugeCode ?? header.gaugeCode
  header.charName = plan.charName ?? header.charName
  header.tolerance = plan.tolerance == null ? header.tolerance : Number(plan.tolerance)
  ElMessage.success(`已带入计划 ${plan.code}，录入测量数据后保存即可回写`)
}

/* ------------------------------ 演示数据 ------------------------------ */
/** 弹窗参数：按目标 %GRR 反推，结果可复现（seed 固定时同一套数据） */
const demoVisible = ref(false)
const demoLoading = ref(false)
const demoForm = reactive({
  partBase: 100,
  tolerance: 0.2,
  targetPctGrr: 10,
  seed: Date.now() % 100000,
})

function openDemo() {
  demoForm.tolerance = header.tolerance || 0.2
  demoVisible.value = true
}

async function runDemo(random = false) {
  demoLoading.value = true
  try {
    const matrix = await msaApi.demo({
      partBase: demoForm.partBase,
      tolerance: demoForm.tolerance,
      targetPctGrr: demoForm.targetPctGrr,
      parts: PARTS,
      operators: OPERATORS,
      trials: TRIALS,
      seed: random ? Math.floor(Math.random() * 1_000_000) : demoForm.seed,
    })
    data.value = matrix.map((operator) =>
      operator.map((trial) => trial.map((value) => Number(value))))
    demoVisible.value = false
    ElMessage.success(`已按目标 %GRR=${demoForm.targetPctGrr}% 生成数据，点「试算」查看结果`)
  } finally {
    demoLoading.value = false
  }
}

async function doPreview() {
  chartData.value = data.value
  preview.value = await msaApi.preview({
    tolerance: header.tolerance,
    data: data.value,
  })
  anova.value = method.value === 'ANOVA'
    ? await msaApi.previewAnova({ tolerance: header.tolerance, data: data.value })
    : null
}

/* ------------------------------ 导出 ------------------------------ */
const exporting = ref<'docx' | 'xlsx' | 'plan-docx' | 'plan-xlsx' | null>(null)
/** 最近一次查看的研究，导出按钮用它 */
const activeStudy = ref<MsaStudy | null>(null)

async function exportStudy(study: MsaStudy | null, format: 'docx' | 'xlsx') {
  const target = study
  if (!target) {
    ElMessage.warning('请先在「历史研究」里选择一条记录，或保存当前研究后导出')
    return
  }
  exporting.value = format
  try {
    await msaApi.exportStudy(target.id, format, target.code)
    ElMessage.success(`已导出 ${format.toUpperCase()} 报告`)
  } catch (error) {
    ElMessage.error((error as Error).message || '导出失败')
  } finally {
    exporting.value = null
  }
}

async function exportPlans(format: 'docx' | 'xlsx') {
  exporting.value = format === 'docx' ? 'plan-docx' : 'plan-xlsx'
  try {
    await msaPlanApi.exportPlans(format)
    ElMessage.success(`已导出 MSA 计划（${format.toUpperCase()}）`)
  } catch (error) {
    ElMessage.error((error as Error).message || '导出失败')
  } finally {
    exporting.value = null
  }
}

async function save() {
  if (!canEdit.value) return
  if (!preview.value) {
    await doPreview()
  }
  saving.value = true
  try {
    await msaApi.create(projectStore.currentId!, {
      code: header.code,
      gaugeId: header.gaugeId || null,
      gaugeName: header.gaugeName,
      gaugeCode: header.gaugeCode,
      charName: header.charName,
      tolerance: header.tolerance,
      method: method.value,
      data: data.value,
    })
    ElMessage.success('研究已保存')
    await load()
    // 保存后把刚存的那条设为导出目标
    activeStudy.value = studies.value.find((item) => item.code === header.code) ?? activeStudy.value
  } finally {
    saving.value = false
  }
}

/** ANOVA 表的数据行：来源 / SS / df / MS / F / P。 */
const anovaRows = computed(() => {
  if (!anova.value) {
    return []
  }
  const a = anova.value
  return [
    { source: '评价人 Operator', ss: a.ssOper, df: a.dfOper, ms: a.msOper, f: '', p: '' },
    { source: '零件 Part', ss: a.ssParts, df: a.dfParts, ms: a.msParts, f: a.fValue, p: a.pValue },
    { source: '交互 Operator×Part', ss: a.ssInter, df: a.dfInter, ms: a.msInter, f: '', p: '' },
    { source: '重复性 Error', ss: a.ssError, df: a.dfError, ms: a.msError, f: '', p: '' },
  ]
})

function printReport() {
  window.print()
}

/** 当前展示的图对应哪份数据：试算用录入网格，查看历史用该研究的矩阵 */
const chartData = ref<number[][][] | null>(null)

function parseStudyData(study: MsaStudy): number[][][] | null {
  if (!study.dataJson) {
    return null
  }
  try {
    const parsed = JSON.parse(study.dataJson)
    return Array.isArray(parsed) ? parsed : null
  } catch {
    return null
  }
}

async function viewStudy(study: MsaStudy) {
  activeStudy.value = study
  chartData.value = parseStudyData(study)
  preview.value = {
    ev: study.evValue,
    av: study.avValue,
    grr: study.grrValue,
    pv: study.pvValue,
    tv: study.tvValue,
    pctEv: study.pctEv,
    pctAv: study.pctAv,
    pctGrr: study.pctGrr,
    pctTol: study.pctTol,
    pctOverall: study.pctOverall,
    ndc: study.ndc,
    judgment: study.judgment,
    reason: study.judgmentReason,
    warnings: [],
  }
}

/** %PV：零件变差占总变差的比例，由已存的 PV / TV 精确算出（不再用 100−%GRR² 近似） */
const pctPv = computed(() => {
  const current = preview.value
  if (!current) {
    return '—'
  }
  const tv = Number(current.tv)
  const pv = Number(current.pv)
  if (!Number.isFinite(tv) || tv <= 0) {
    return '—'
  }
  return ((pv / tv) * 100).toFixed(4)
})

async function remove(study: MsaStudy) {
  if (!canEdit.value) return
  await ElMessageBox.confirm(`删除研究 ${study.code}？`, '提示', { type: 'warning' })
  await msaApi.remove(study.id)
  ElMessage.success('已删除')
  await load()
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
        <h1 class="page-title">MSA 测量系统分析</h1>
        <p class="page-desc">
          录入重复测量数据，算出重复性、再现性与可区分类别数；判定按 %综合 与 ndc 分档。
        </p>
      </div>
      <div class="page-actions">
        <el-button @click="planPanel = planPanel.length ? [] : ['plans']">
          公司级 MSA 计划<span v-if="pendingPlans.length" class="plan-count">{{ pendingPlans.length }}</span>
        </el-button>
        <el-dropdown trigger="click">
          <el-button :loading="exporting === 'plan-docx' || exporting === 'plan-xlsx'">
            导出计划<el-icon class="el-icon--right"><ArrowDown /></el-icon>
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item @click="exportPlans('docx')">Word（含签批栏）</el-dropdown-item>
              <el-dropdown-item @click="exportPlans('xlsx')">Excel（12 月矩阵）</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </div>

    <div class="toolbar">
      <el-radio-group v-model="method">
        <el-radio-button value="ANOVA">ANOVA 方差分析</el-radio-button>
        <el-radio-button value="XR">均值-极差法</el-radio-button>
      </el-radio-group>
    </div>

    <div v-if="plans.length" class="card">
      <el-collapse v-model="planPanel">
        <el-collapse-item name="plans"
                          :title="`公司级 MSA 计划（待完成 ${pendingPlans.length} / 共 ${plans.length}）`">
          <p class="card-hint plan-hint">点「带入」把量具与特性填进下面的研究表单；研究保存后自动回写计划状态。</p>
      <el-table :data="pendingPlans" size="small">
        <el-table-column prop="code" label="计划编号" width="130" />
        <el-table-column label="量具" min-width="150">
          <template #default="{ row }">{{ row.gaugeCode }} {{ row.gaugeName }}</template>
        </el-table-column>
        <el-table-column prop="charName" label="测量特性" min-width="130" />
        <el-table-column prop="tolerance" label="公差" width="90" align="right" />
        <el-table-column prop="plannedDate" label="计划日期" width="110" />
        <el-table-column prop="status" label="状态" width="90" />
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="usePlan(row)">带入</el-button>
          </template>
        </el-table-column>
      </el-table>
        </el-collapse-item>
      </el-collapse>
    </div>

    <div class="card msa-study-card">
      <div class="card-head">
        <span class="card-title">新建 GR&amp;R 研究（{{ OPERATORS }} 评价人 × {{ TRIALS }} 次 × {{ PARTS }} 零件）</span>
        <span class="card-hint">从台账选量具后自动带出名称与编号</span>
      </div>
      <el-form label-width="96px" size="small" class="msa-form">
        <el-form-item label="编号">
          <el-input v-model="header.code" />
        </el-form-item>
        <el-form-item label="量具（台账）">
          <el-select v-model="header.gaugeId" filterable clearable placeholder="从台账选择"
                     @change="onGaugeChange">
            <el-option v-for="gauge in gauges" :key="gauge.id"
                       :label="`${gauge.code} ${gauge.name}`" :value="gauge.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="量具名称">
          <el-input v-model="header.gaugeName" />
        </el-form-item>
        <el-form-item label="量具编号">
          <el-input v-model="header.gaugeCode" />
        </el-form-item>
        <el-form-item label="特性">
          <el-input v-model="header.charName" />
        </el-form-item>
        <el-form-item label="公差">
          <el-input-number v-model="header.tolerance" :min="0" :precision="4" />
        </el-form-item>
        <el-form-item>
          <el-button @click="openDemo">生成演示数据</el-button>
          <el-button type="primary" @click="doPreview">试算</el-button>
          <el-button v-if="canEdit" type="success" :loading="saving" @click="save">保存研究</el-button>
        </el-form-item>
      </el-form>

      <div class="data-grid">
        <div v-for="row in flatRows" :key="`${row.operator}-${row.trial}`" class="data-row">
          <span class="data-label">评价人{{ row.operator + 1 }}·第{{ row.trial + 1 }}次</span>
          <el-input v-for="(_, part) in row.values" :key="part" v-model.number="data[row.operator][row.trial][part]"
                    size="small" class="data-cell" />
        </div>
      </div>
    </div>

    <div v-if="preview" class="card msa-result-card">
      <div class="card-head">
        <span class="card-title">GR&amp;R 结果</span>
        <span class="head-tags">
          <el-tag :type="JUDGMENT_TYPE[preview.judgment]" effect="dark">{{ preview.judgment }}</el-tag>
          <el-tag type="info" effect="plain">ndc = {{ preview.ndc }}</el-tag>
        </span>
      </div>
      <el-descriptions :column="4" border size="small">
        <el-descriptions-item label="EV 重复性">{{ preview.ev }}</el-descriptions-item>
        <el-descriptions-item label="AV 再现性">{{ preview.av }}</el-descriptions-item>
        <el-descriptions-item label="GRR">{{ preview.grr }}</el-descriptions-item>
        <el-descriptions-item label="PV 零件变差">{{ preview.pv }}</el-descriptions-item>
        <el-descriptions-item label="TV 总变差">{{ preview.tv }}</el-descriptions-item>
        <el-descriptions-item label="%EV">{{ preview.pctEv }}%</el-descriptions-item>
        <el-descriptions-item label="%AV">{{ preview.pctAv }}%</el-descriptions-item>
        <el-descriptions-item label="%GRR">{{ preview.pctGrr }}%</el-descriptions-item>
        <el-descriptions-item label="%PV">{{ pctPv }}%</el-descriptions-item>
        <el-descriptions-item label="%公差">{{ preview.pctTol }}%</el-descriptions-item>
        <el-descriptions-item label="%综合">
          {{ preview.pctOverall }}%
          <el-tooltip placement="top"
                      content="%综合 = max(%GRR, %公差)：按「占过程变差」与「占公差」两条口径取更严者，判定以它为准">
            <el-icon class="label-help"><QuestionFilled /></el-icon>
          </el-tooltip>
        </el-descriptions-item>
        <el-descriptions-item label="可区分类别数">{{ preview.ndc }}</el-descriptions-item>
      </el-descriptions>
      <p class="judge-note">
        判定：{{ preview.reason }}。阈值 %综合 &lt;10 接受 / 10–30 条件接受（需书面批准）/ &gt;30 不接受；ndc &lt; 5 视为不足以用于过程控制。
      </p>
      <div v-if="preview.warnings.length" class="warn-list">
        <el-alert v-for="item in preview.warnings" :key="item" type="warning" :closable="false"
                  :title="item" style="margin-top: 8px" />
      </div>


      <div class="section-title">统计图</div>
      <MsaCharts :data="chartData" :pct-ev="Number(preview.pctEv)"
                 :pct-av="Number(preview.pctAv)" :pct-grr="Number(preview.pctGrr)"
                 :pct-pv="Number(pctPv) || 0" />

      <template v-if="anova">
        <div class="section-title">ANOVA 方差分析表</div>
        <el-table :data="anovaRows" size="small">
          <el-table-column prop="source" label="变差来源" width="140" />
          <el-table-column prop="ss" label="平方和 SS" align="right" />
          <el-table-column prop="df" label="自由度" width="90" align="right" />
          <el-table-column prop="ms" label="均方 MS" align="right" />
          <el-table-column prop="f" label="F 值" width="110" align="right" />
          <el-table-column prop="p" label="P 值" width="90" align="right" />
        </el-table>
        <p class="muted" style="margin: 8px 0 0">
          评价人 %AV={{ anova.pctAv }}%，交互作用 {{ anova.pctInter }}%，GRR {{ anova.pctGrr }}%。
          交互作用显著（P &lt; 0.05）时均值-极差法会低估 GRR，应以本表为准。
        </p>
      </template>

      <!-- 打印：GR&amp;R 报告按 A4 纵向归档 -->
      <div class="toolbar no-print" style="margin-top: 12px">
        <el-button size="small" @click="printReport">打印 GR&amp;R 报告</el-button>
        <el-button size="small" :loading="exporting === 'docx'" :disabled="!activeStudy"
                   @click="exportStudy(activeStudy, 'docx')">导出 Word</el-button>
        <el-button size="small" :loading="exporting === 'xlsx'" :disabled="!activeStudy"
                   @click="exportStudy(activeStudy, 'xlsx')">导出 Excel</el-button>
      </div>
    </div>

    <div class="card msa-history-card">
      <div class="card-head">
        <span class="card-title">历史研究</span>
        <span class="card-hint">点「查看」把结果与统计图重新载入上面；导出按所选研究生成</span>
      </div>
      <el-table v-loading="loading" :data="studies" size="small" max-height="240">
        <el-table-column prop="code" label="编号" width="120" />
        <el-table-column prop="gaugeName" label="量具" min-width="140" />
        <el-table-column prop="charName" label="特性" width="130" />
        <el-table-column label="规格" width="100">
          <template #default="{ row }">{{ row.parts }}×{{ row.operators }}×{{ row.trials }}</template>
        </el-table-column>
        <el-table-column prop="pctGrr" label="%GRR" width="90" align="center" />
        <el-table-column prop="pctOverall" label="%综合" width="90" align="center" />
        <el-table-column prop="ndc" label="ndc" width="70" align="center" />
        <el-table-column label="判定" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="JUDGMENT_TYPE[row.judgment]" size="small">{{ row.judgment }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="viewStudy(row)">查看</el-button>
            <el-button v-if="canEdit" link type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 演示数据：按目标 %GRR 反推零件与测量变差，结果可复现 -->
    <el-dialog v-model="demoVisible" title="生成演示数据" width="520px">
      <el-alert type="info" :closable="false" show-icon class="alert-block"
                title="按「零件基准值 + 公差 + 目标 %GRR」反推：测量变差占 70%、零件变差占 70% 以外的总变差。同一随机种子生成同一套数据。" />
      <el-form label-width="112px">
        <el-form-item label="零件基准值">
          <el-input-number v-model="demoForm.partBase" :precision="3" :step="1" style="width: 100%" />
        </el-form-item>
        <el-form-item label="公差">
          <el-input-number v-model="demoForm.tolerance" :min="0.0001" :precision="4"
                           :step="0.01" style="width: 100%" />
        </el-form-item>
        <el-form-item label="目标 %GRR">
          <el-input-number v-model="demoForm.targetPctGrr" :min="1" :max="30" :step="1"
                           style="width: 100%" />
        </el-form-item>
        <el-form-item label="随机种子">
          <el-input-number v-model="demoForm.seed" :min="1" :step="1" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="demoVisible = false">取消</el-button>
        <el-button :loading="demoLoading" @click="runDemo(true)">随机一套</el-button>
        <el-button type="primary" :loading="demoLoading" @click="runDemo(false)">生成</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
/*
 * 单屏布局：页头 / 工具栏 / 历史研究固定高度，
 * “新建研究”卡片吃掉剩余空间，数据矩阵在卡片内部滚动。
 * 试算结果卡片出现时页面才允许整体滚动，避免默认状态就出现长滚动条。
 */
.page {
  display: flex;
  flex-direction: column;
  /* .main 的可视高度 = 视口 - 顶栏 - 上下内边距 */
  height: calc(100vh - var(--header-height) - var(--space-6) - var(--space-8));
  min-height: 0;
}

.page > .page-head,
.page > .toolbar {
  flex: none;
}

.page > .card {
  flex: none;
}

.page > .msa-study-card {
  display: flex;
  flex: 1 1 auto;
  flex-direction: column;
  min-height: 300px;
}

.data-grid {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 5px;
  min-height: 96px;
  overflow: auto;
  padding: 4px 2px;
}

.data-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.data-label {
  width: 120px;
  flex: 0 0 120px;
  font-size: var(--apqp-font-xs);
  color: var(--apqp-text-muted);
}

.data-cell {
  width: 86px;
}

.warn-list {
  margin-top: 4px;
}

.plan-count {
  display: inline-block;
  min-width: 18px;
  margin-left: 6px;
  padding: 0 5px;
  border-radius: 9px;
  background: var(--apqp-warning-soft);
  color: var(--apqp-warning);
  font-size: 11px;
  line-height: 18px;
  text-align: center;
}

.plan-hint {
  margin: 0 0 8px;
}

.head-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

/* 新建研究表单：两列对齐，不再挤成一行 */
.msa-form {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  column-gap: 16px;
}

.msa-form :deep(.el-form-item) {
  margin-bottom: 10px;
}

.msa-form :deep(.el-form-item__content) > * {
  flex: 1;
}

.section-title {
  margin: 20px 0 8px;
  font-size: var(--apqp-font-sm);
  font-weight: 600;
  color: var(--apqp-text-secondary);
}

/* %综合 的口径问号：跟标签同一行、更小一号 */
.label-help {
  margin-left: 4px;
  vertical-align: -2px;
  font-size: 13px;
  color: var(--apqp-text-muted);
  cursor: help;
}

/* 判定说明：原来是右上角的一行小字，现在放到指标表下方，不与指标混排 */
.judge-note {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--apqp-text-muted);
}
</style>
