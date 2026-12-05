<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  cpApi,
  type ControlPlan,
  type ControlPlanView,
  type CpGenerateResult,
  type CpRow,
  type CpRowPayload,
} from '@/api/quality'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import QualityExcelSheet, { type SheetColumn } from '@/components/QualityExcelSheet.vue'

const projectStore = useProjectStore()
const userStore = useUserStore()
const canEdit = computed(() => userStore.hasPermission('cp.edit'))
const canApprove = computed(() => userStore.hasPermission('cp.approve'))

const STAGES = [
  { value: 'PROTOTYPE', label: '样件' },
  { value: 'PRE_LAUNCH', label: '试生产' },
  { value: 'PRODUCTION', label: '量产' },
]

const stage = ref('PRE_LAUNCH')
const plans = ref<ControlPlan[]>([])
const view = ref<ControlPlanView | null>(null)
const loading = ref(false)
const generateResult = ref<CpGenerateResult | null>(null)
/** 首次加载完成后才响应顶栏项目切换，避免与 onMounted 重复请求 */
const ready = ref(false)

const currentPlan = computed(() => plans.value.find((plan) => plan.stage === stage.value) ?? null)
const approved = computed(() => view.value?.plan.status === '已批准')
/** 已批准锁定，或当前账号没有编辑权限，都按只读渲染 */
const readonly = computed(() => approved.value || !canEdit.value)

async function loadPlans() {
  if (!projectStore.currentId) {
    return
  }
  plans.value = await cpApi.plans(projectStore.currentId)
  const exists = plans.value.some((plan) => plan.stage === stage.value)
  if (!exists && plans.value.length > 0) {
    stage.value = plans.value[0].stage
  }
  await loadPlan()
}

async function loadPlan() {
  if (!projectStore.currentId || !plans.value.some((plan) => plan.stage === stage.value)) {
    view.value = null
    return
  }
  loading.value = true
  try {
    view.value = await cpApi.plan(projectStore.currentId, stage.value)
  } finally {
    loading.value = false
  }
}

/** 用户点「取消」时 ElMessageBox 会 reject，这里统一转成 false，避免控制台未处理异常。 */
async function confirmAction(message: string, title: string): Promise<boolean> {
  try {
    await ElMessageBox.confirm(message, title, { type: 'warning' })
    return true
  } catch {
    return false
  }
}

const createVisible = ref(false)
const createForm = reactive({ partNo: '', partName: '', customer: '' })

function openCreate() {
  const project = projectStore.current
  createForm.partNo = project?.partNo ?? ''
  createForm.partName = project?.productName ?? ''
  createForm.customer = project?.customer ?? ''
  createVisible.value = true
}

async function submitCreate() {
  if (!canEdit.value) return
  await cpApi.createPlan(projectStore.currentId!, stage.value, {
    partNo: createForm.partNo.trim(),
    partName: createForm.partName.trim(),
    customer: createForm.customer.trim(),
  })
  createVisible.value = false
  ElMessage.success('已创建控制计划')
  await loadPlans()
}

async function generate() {
  if (!canEdit.value) return
  if (!currentPlan.value) {
    return
  }
  if (!(await confirmAction('将按「PFMEA 分析行 × PFD 工序」自动生成控制计划行；已人工修改的行不会覆盖。继续？', '一键自动映射'))) {
    return
  }
  generateResult.value = await cpApi.generate(currentPlan.value.id)
  ElMessage.success(
    `新增 ${generateResult.value.inserted}，更新 ${generateResult.value.updated}，跳过 ${generateResult.value.skipped}`,
  )
  await loadPlan()
}

async function approve() {
  if (!canApprove.value) return
  if (!currentPlan.value) {
    return
  }
  if (!(await confirmAction('批准后控制计划不能再修改；需要修订时先撤回。确定？', '批准控制计划'))) {
    return
  }
  await cpApi.approve(currentPlan.value.id)
  ElMessage.success('已批准')
  await loadPlans()
}

async function withdraw() {
  if (!canApprove.value) return
  if (!currentPlan.value) {
    return
  }
  if (!(await confirmAction('撤回后控制计划回到草稿并升版，批准人/批准时间清空。确定？', '撤回进入修订'))) {
    return
  }
  await cpApi.withdraw(currentPlan.value.id)
  ElMessage.success('已撤回，可继续修订')
  await loadPlans()
}

/* ------------------------------ 行编辑 ------------------------------ */
const dialogVisible = ref(false)
const editing = ref<CpRow | null>(null)
const form = reactive<CpRowPayload>({
  stepNo: '',
  stepName: '',
  processChar: '',
  specialSymbol: '',
  productChar: '',
  specTol: '',
  controlMethod: '',
  sampleSize: '5',
  freqValue: 1,
  freqUnit: '批',
  freqTrigger: '每批',
  controlMethodType: '计量',
  reactionPlan: '',
  spcApplied: false,
  spcChartType: 'XBAR-R',
  spcNote: '',
  spcTarget: null,
  spcLsl: null,
  spcUsl: null,
})

/** 控制图类型选项：计量型 3 种 + 计数型 4 种 */
const SPC_CHARTS = [
  { value: 'XBAR-R', label: 'X̄-R 均值极差图' },
  { value: 'XBAR-S', label: 'X̄-S 均值标准差图' },
  { value: 'X-MR', label: 'X-MR 单值移动极差图' },
  { value: 'P', label: 'P 不合格品率图' },
  { value: 'NP', label: 'NP 不合格品数图' },
  { value: 'C', label: 'C 缺陷数图' },
  { value: 'U', label: 'U 单位缺陷数图' },
]

/** 抽样要求 / 规范要求：由行里已有的样本容量、频次、规格实时拼，避免再录一遍 */
const samplingText = computed(() => {
  const size = form.sampleSize?.trim()
  if (!size) {
    return '未填写样本容量'
  }
  const freq = form.freqValue
    ? `${form.freqValue}${form.freqUnit ?? ''}${form.freqTrigger ? `（${form.freqTrigger}）` : ''}`
    : form.freqTrigger ?? ''
  return `每批抽 ${size} 件${freq ? `，频次 ${freq}` : ''}`
})

const specText = computed(() => form.specTol?.trim() || '未填写规格/公差')
/** 计数型控制图不使用 LSL/USL，只按不合格率判定。 */
const isSpcAttribute = computed(() => ['P', 'NP', 'C', 'U'].includes(form.spcChartType ?? ''))

function openEdit(row?: CpRow) {
  editing.value = row ?? null
  Object.assign(form, {
    stepNo: row?.stepNo ?? '',
    stepName: row?.stepName ?? '',
    processChar: row?.processChar ?? '',
    specialSymbol: row?.specialSymbol ?? '',
    productChar: row?.productChar ?? '',
    specTol: row?.specTol ?? '',
    controlMethod: row?.controlMethod ?? '',
    sampleSize: row?.sampleSize ?? '5',
    freqValue: row?.freqValue ?? 1,
    freqUnit: row?.freqUnit ?? '批',
    freqTrigger: row?.freqTrigger ?? '每批',
    controlMethodType: row?.controlMethodType ?? '计量',
    reactionPlan: row?.reactionPlan ?? '',
    spcApplied: row?.spcApplied === 1,
    spcChartType: row?.spcChartType ?? 'XBAR-R',
    spcNote: row?.spcNote ?? '',
    spcTarget: row?.spcTarget == null ? null : Number(row.spcTarget),
    spcLsl: row?.spcLsl == null ? null : Number(row.spcLsl),
    spcUsl: row?.spcUsl == null ? null : Number(row.spcUsl),
  })
  dialogVisible.value = true
}

async function save() {
  if (readonly.value) return
  if (!form.processChar?.trim()) {
    ElMessage.warning('过程特性不能为空')
    return
  }
  if (form.spcApplied && !isSpcAttribute.value
    && form.spcLsl != null && form.spcUsl != null && form.spcLsl >= form.spcUsl) {
    ElMessage.warning('SPC 规格下限必须小于上限')
    return
  }
  if (editing.value) {
    await cpApi.updateRow(editing.value.id, { ...form })
  } else {
    await cpApi.addRow(currentPlan.value!.id, { ...form })
  }
  dialogVisible.value = false
  ElMessage.success('已保存')
  await loadPlan()
}

async function remove(row: CpRow) {
  if (readonly.value) return
  if (!(await confirmAction(`删除工序 ${row.stepNo}「${row.processChar}」这一行？`, '删除控制计划行'))) {
    return
  }
  await cpApi.deleteRow(row.id)
  ElMessage.success('已删除')
  await loadPlan()
}

const frequency = (row: CpRow) =>
  row.freqValue == null ? row.freqTrigger ?? ''
    : `${row.freqValue}${row.freqUnit ?? ''}${row.freqTrigger ? `（${row.freqTrigger}）` : ''}`

/* ------------------------------ Excel 视图 ------------------------------ */
const showSheet = ref(false)

const sheetColumns: SheetColumn[] = [
  { title: '序号', width: 60 },
  { title: '工序号', width: 70 },
  { title: '工序名称', width: 110 },
  { title: '过程特性', width: 110 },
  { title: '特殊特性', width: 70 },
  { title: '产品特性', width: 110 },
  { title: '规格/公差', width: 110 },
  { title: '控制方法', width: 160 },
  { title: '样本容量', width: 70 },
  { title: '频次', width: 90 },
  { title: '控制图类型', width: 110 },
  { title: '反应计划', width: 160 },
]

const sheetData = computed(() =>
  (view.value?.rows ?? []).map((row) => [
    row.seq,
    row.stepNo ?? '',
    row.stepName ?? '',
    row.processChar,
    row.specialSymbol ?? '',
    row.productChar ?? '',
    row.specTol ?? '',
    row.controlMethod ?? '',
    row.sampleSize ?? '',
    frequency(row),
    row.spcApplied === 1 ? row.spcChartType ?? '' : '',
    row.reactionPlan ?? '',
  ] as (string | number | null)[]),
)

onMounted(async () => {
  if (!projectStore.projects.length) {
    await projectStore.load()
  }
  await loadPlans()
  ready.value = true
})

/** 顶栏切换项目后重新加载 */
watch(() => projectStore.currentId, (id) => {
  if (ready.value && id) {
    loadPlans()
  }
})
</script>

<template>
  <div class="page print-landscape">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">控制计划 CP</h1>
        <p class="page-desc">
          按阶段维护过程特性、控制方法与反应计划；「一键自动映射」从 PFMEA 与 PFD 生成，人工修改过的行不会被覆盖。
        </p>
      </div>
      <div class="page-actions">
        <el-button v-if="!currentPlan && canEdit" type="primary" @click="openCreate">
          创建该阶段控制计划
        </el-button>
        <template v-else>
          <el-button v-if="!readonly" @click="openEdit()">新增行</el-button>
          <el-button v-if="!readonly" type="primary" @click="generate">一键自动映射</el-button>
          <el-button v-if="!approved && canApprove" type="success" @click="approve">批准</el-button>
          <el-button v-if="approved && canApprove" @click="withdraw">撤回修订</el-button>
          <el-tag v-if="!canEdit" type="warning" effect="plain">只读</el-tag>
          <el-button @click="showSheet = !showSheet">{{ showSheet ? '表格视图' : 'Excel 视图' }}</el-button>
        </template>
      </div>
    </div>

    <div class="toolbar">
      <el-radio-group v-model="stage" @change="loadPlan">
        <el-radio-button v-for="item in STAGES" :key="item.value" :value="item.value">
          {{ item.label }}
        </el-radio-button>
      </el-radio-group>
      <el-tag v-if="currentPlan" :type="readonly ? 'success' : 'info'" effect="plain">
        {{ currentPlan.status }} · {{ currentPlan.version }}
      </el-tag>
      <!-- 已批准但上游改过：结论的前提变了，重新批准会清掉这个标记 -->
      <el-tooltip v-if="currentPlan?.staleReason" :content="currentPlan.staleReason" placement="bottom">
        <el-tag type="warning" effect="plain">来源已变更 · 待复核</el-tag>
      </el-tooltip>
      <span class="toolbar-spacer" />
      <span class="muted">{{ view?.rows.length ?? 0 }} 行</span>
    </div>

    <el-alert v-if="generateResult" type="success" :closable="true" show-icon class="alert-block"
              @close="generateResult = null">
      <template #title>
        自动映射完成：新增 {{ generateResult.inserted }} / 更新 {{ generateResult.updated }} / 跳过
        {{ generateResult.skipped }}
      </template>
      <div v-for="item in generateResult.skippedItems" :key="item" class="muted">{{ item }}</div>
    </el-alert>

    <div v-if="!view" class="card empty-block">
      <el-empty description="该阶段还没有控制计划" :image-size="96" />
    </div>

    <template v-else>
      <div v-if="!showSheet" class="card card-flush">
        <el-table v-loading="loading" :data="view.rows" size="small" border>
          <el-table-column prop="seq" label="序号" width="60" />
          <el-table-column prop="stepNo" label="工序号" width="80" />
          <el-table-column prop="stepName" label="工序名称" width="110" />
          <el-table-column prop="processChar" label="过程特性" min-width="120" />
          <el-table-column prop="specialSymbol" label="特殊特性" width="90" />
          <el-table-column prop="productChar" label="产品特性" min-width="110" show-overflow-tooltip />
          <el-table-column prop="specTol" label="规格/公差" min-width="110" show-overflow-tooltip />
          <el-table-column prop="controlMethod" label="控制方法" min-width="160" show-overflow-tooltip />
          <el-table-column prop="sampleSize" label="样本容量" width="90" />
          <el-table-column label="频次" width="130">
            <template #default="{ row }">{{ frequency(row) }}</template>
          </el-table-column>
          <el-table-column label="SPC" width="90" align="center">
            <template #default="{ row }">
              <el-tooltip v-if="row.spcApplied === 1" placement="top"
                          :content="`控制图：${row.spcChartType ?? '未指定'}${row.spcNote ? ` · ${row.spcNote}` : ''}`">
                <el-tag size="small" type="success" effect="plain">SPC</el-tag>
              </el-tooltip>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column prop="reactionPlan" label="反应计划" min-width="150" show-overflow-tooltip />
          <el-table-column label="来源" width="90">
            <template #default="{ row }">
              <el-tag v-if="row.manualOverride === 1" size="small" type="warning" effect="plain">人工</el-tag>
              <el-tag v-else size="small" type="info" effect="plain">自动</el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!readonly" label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
              <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div v-else class="card">
        <QualityExcelSheet :model-value="sheetData" :columns="sheetColumns" :height="460" />
        <p class="card-hint sheet-note">
          Excel 视图为只读预览；编辑请切回表格视图。导出 xlsx 见「PPAP / 导出」。
        </p>
      </div>
    </template>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑控制计划行' : '新增控制计划行'"
               width="860px" top="6vh" class="cp-row-dialog">
      <el-form :model="form" label-width="96px" label-position="right" class="cp-form">
        <!-- 分块一：工序归属 -->
        <div class="form-block">
          <div class="block-title">工序归属</div>
          <el-row :gutter="16">
            <el-col :span="12">
              <el-form-item label="工序号">
                <el-input v-model="form.stepNo" placeholder="如 030" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="工序名称">
                <el-input v-model="form.stepName" placeholder="如 成膜" />
              </el-form-item>
            </el-col>
          </el-row>
        </div>

        <!-- 分块二：特性 -->
        <div class="form-block">
          <div class="block-title">被控特性</div>
          <el-row :gutter="16">
            <el-col :span="12">
              <el-form-item label="过程特性" required>
                <el-input v-model="form.processChar" placeholder="如 膜厚" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="产品特性">
                <el-input v-model="form.productChar" placeholder="如 阻值精度" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="特殊特性">
                <el-input v-model="form.specialSymbol" placeholder="CC / SC，无则留空" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="规格/公差">
                <el-input v-model="form.specTol" placeholder="如 2.0 ±0.1" />
              </el-form-item>
            </el-col>
          </el-row>
        </div>

        <!-- 分块三：控制方法 -->
        <div class="form-block">
          <div class="block-title">控制方法</div>
          <el-row :gutter="16">
            <el-col :span="12">
              <el-form-item label="控制类型">
                <el-radio-group v-model="form.controlMethodType">
                  <el-radio value="计量">计量</el-radio>
                  <el-radio value="计数">计数</el-radio>
                </el-radio-group>
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="样本容量">
                <el-input v-model="form.sampleSize" placeholder="如 5" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="控制方法">
                <el-input v-model="form.controlMethod" placeholder="如 千分尺测量 / 首件检验 / 防错" />
              </el-form-item>
            </el-col>
          </el-row>
        </div>

        <!-- 分块三之二：是否应用 SPC。打开后才同步进 SPC 监控项 -->
        <div class="form-block">
          <div class="block-title">统计过程控制（SPC）</div>
          <el-row :gutter="16">
            <el-col :span="24">
              <el-form-item label="应用 SPC">
                <el-switch v-model="form.spcApplied" active-text="该特性用控制图监控" />
              </el-form-item>
            </el-col>
            <template v-if="form.spcApplied">
              <el-col :span="12">
                <el-form-item label="控制图类型">
                  <el-select v-model="form.spcChartType" style="width: 100%">
                    <el-option v-for="item in SPC_CHARTS" :key="item.value"
                               :label="item.label" :value="item.value" />
                  </el-select>
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="抽样要求">
                  <el-input :model-value="samplingText" readonly />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="规范要求">
                  <el-input :model-value="specText" readonly />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="SPC 备注">
                  <el-input v-model="form.spcNote" placeholder="如 连续 7 点趋势即停线" />
                </el-form-item>
              </el-col>
              <template v-if="!isSpcAttribute">
                <el-col :span="24">
                  <p class="card-hint spc-hint">
                    数值规格供 SPC 计算 Cp/Cpk；上面的「规范要求」只是文本展示，不参与计算。
                  </p>
                </el-col>
                <el-col :span="8">
                  <el-form-item label="目标值">
                    <el-input-number v-model="form.spcTarget" :precision="4" :step="0.1"
                                     placeholder="如 10.0000" style="width: 100%" />
                  </el-form-item>
                </el-col>
                <el-col :span="8">
                  <el-form-item label="下限 LSL">
                    <el-input-number v-model="form.spcLsl" :precision="4" :step="0.1"
                                     placeholder="如 9.9000" style="width: 100%" />
                  </el-form-item>
                </el-col>
                <el-col :span="8">
                  <el-form-item label="上限 USL">
                    <el-input-number v-model="form.spcUsl" :precision="4" :step="0.1"
                                     placeholder="如 10.1000" style="width: 100%" />
                  </el-form-item>
                </el-col>
              </template>
            </template>
            <el-col :span="24">
              <p class="card-hint spc-hint">
                抽样要求与规范要求取自上面的样本容量、频次与规格/公差；只有打开本开关的行，才会在「从控制计划同步」时生成 SPC 监控项。
                数值 LSL/USL 留空时同步仍会建项，但 Cpk 无法计算。
              </p>
            </el-col>
          </el-row>
        </div>

        <!-- 分块四：抽样与反应 -->
        <div class="form-block">
          <div class="block-title">抽样频次与反应计划</div>
          <el-row :gutter="16">
            <el-col :span="8">
              <el-form-item label="频次数值">
                <el-input-number v-model="form.freqValue" :min="0" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="频次单位">
                <el-select v-model="form.freqUnit" style="width: 100%">
                  <el-option label="批" value="批" />
                  <el-option label="小时" value="小时" />
                  <el-option label="班" value="班" />
                  <el-option label="天" value="天" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="触发条件">
                <el-input v-model="form.freqTrigger" placeholder="如 每批首件" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="反应计划">
                <el-input v-model="form.reactionPlan" type="textarea" :rows="3"
                          placeholder="超出控制限 / 不合格时的停线、隔离、追溯与通知动作" />
              </el-form-item>
            </el-col>
          </el-row>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="createVisible" title="创建控制计划" width="520px">
      <el-form :model="createForm" label-width="96px">
        <el-form-item label="阶段">
          <el-tag effect="plain">{{ STAGES.find((item) => item.value === stage)?.label }}</el-tag>
          <span class="muted create-hint">切换阶段请关闭后重新选择</span>
        </el-form-item>
        <el-form-item label="零件号">
          <el-input v-model="createForm.partNo" placeholder="默认带入当前项目零件号" />
        </el-form-item>
        <el-form-item label="产品名称">
          <el-input v-model="createForm.partName" placeholder="默认带入当前项目产品名" />
        </el-form-item>
        <el-form-item label="客户">
          <el-input v-model="createForm.customer" placeholder="默认带入当前项目客户" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
/* 控制计划行编辑：分块两列，比一整列十几个字段更容易扫读 */
.cp-form :deep(.el-form-item) {
  margin-bottom: 14px;
}

.form-block {
  padding: 12px 16px 2px;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  margin-bottom: 12px;
  background: var(--apqp-bg-subtle);
}

.block-title {
  font-size: var(--apqp-font-xs);
  font-weight: 600;
  color: var(--apqp-text-secondary);
  margin-bottom: 10px;
  padding-left: 8px;
  border-left: 3px solid var(--apqp-primary);
}

.sheet-note {
  margin: 10px 0 0;
}

.spc-hint {
  margin: 0;
  line-height: 1.6;
}
</style>
