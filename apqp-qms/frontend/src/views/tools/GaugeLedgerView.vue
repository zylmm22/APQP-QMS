<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { gaugeApi, msaPlanApi, type CalibrationAlert, type MsaGauge, type MsaPlan } from '@/api/quality'
import { deptApi, type DeptNode } from '@/api/system'
import { useUserStore } from '@/stores/user'
import type { UiTagType } from '@/types/ui'

/**
 * 公司级量具台账。
 *
 * 量具不挂在项目下：同一台千分尺会被多个项目引用，参数与校准状态只维护一份，
 * 项目里的 MSA 计划从这里拉取（见 MSA 页面）。
 */
const userStore = useUserStore()
/** 台账增删改在后端要求 msa.gauge.edit；查看与预警不需要 */
const canEdit = computed(() => userStore.hasPermission('msa.gauge.edit'))

const rows = ref<MsaGauge[]>([])
const alerts = ref<CalibrationAlert[]>([])
const depts = ref<DeptNode[]>([])
const loading = ref(false)
const keyword = ref('')
const status = ref<string | null>('在用')

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const form = reactive({
  code: '',
  name: '',
  gaugeType: '长度',
  rangeMin: null as number | null,
  rangeMax: null as number | null,
  unit: 'mm',
  resolution: '',
  accuracy: '',
  deptId: null as string | null,
  owner: '',
  status: '在用',
  calibratedAt: '',
  nextCalibrate: '',
  remark: '',
})

const GAUGE_TYPES = ['长度', '质量', '电学', '力学', '环境', '光学', '其他']
const STATUS_OPTIONS = ['在用', '停用', '报废']

/** 各类型常用量程单位；“其他”不预置，允许输入自定义单位。 */
const UNIT_OPTIONS: Record<string, string[]> = {
  长度: ['μm', 'mm', 'cm', 'm'],
  质量: ['mg', 'g', 'kg', 't'],
  电学: ['μΩ', 'mΩ', 'Ω', 'kΩ', 'MΩ', 'μV', 'mV', 'V', 'μA', 'mA', 'A'],
  力学: ['N', 'kN', 'kgf', 'N·m', 'Pa', 'kPa', 'MPa'],
  环境: ['℃', '°F', 'K', '%RH', 'Pa', 'kPa', 'm/s', 'dB'],
  光学: ['nm', 'μm', 'mm', 'cm', 'lx', 'cd'],
  其他: [],
}

const unitOptions = computed(() => UNIT_OPTIONS[form.gaugeType] ?? [])
const resolutionPlaceholder = computed(() => `如 0.001 ${form.unit || 'mm'}`)

/** 切换类型时，若当前单位不属于新类型，自动落到该类型第一个常用单位。 */
function onTypeChange(gaugeType: string) {
  const options = UNIT_OPTIONS[gaugeType] ?? []
  if (form.unit && options.includes(form.unit)) return
  form.unit = options[0] ?? ''
}

/** 台账与 MSA 计划弹窗共用：量程 + 单位，缺省显示 —。 */
function rangeText(row: MsaGauge | null): string {
  if (!row || (row.rangeMin == null && row.rangeMax == null)) return '—'
  return `${row.rangeMin ?? '—'} – ${row.rangeMax ?? '—'}${row.unit ? ` ${row.unit}` : ''}`
}

const deptNameOf = (id: string | null) => depts.value.find((dept) => dept.id === id)?.deptName ?? '—'

const overdueCount = computed(() => alerts.value.filter((item) => item.level === '逾期').length)

/* ------------------------------ 公司级 MSA 计划 ------------------------------ */
const plans = ref<MsaPlan[]>([])
const planVisible = ref(false)
const planGauge = ref<MsaGauge | null>(null)
const planForm = reactive({
  charName: '',
  tolerance: null as number | null,
  plannedDate: '',
  owner: '',
  remark: '',
})

const pendingPlans = computed(() => plans.value.filter((item) => item.status !== '已完成'))

const STATUS_TAG: Record<string, UiTagType> = {
  计划: 'info',
  进行中: 'warning',
  已完成: 'success',
}

function openPlan(gauge: MsaGauge) {
  if (!canEdit.value) return
  planGauge.value = gauge
  Object.assign(planForm, {
    charName: '',
    tolerance: null,
    plannedDate: '',
    owner: gauge.owner ?? '',
    remark: '',
  })
  planVisible.value = true
}

/**
 * 台账下发计划：只填「测什么、公差多少、什么时候做」，
 * 具体测量数据在项目的 MSA 页面录入，完成后回写这条计划。
 */
async function submitPlan() {
  if (!canEdit.value) return
  if (!planGauge.value || !planForm.charName.trim()) {
    ElMessage.warning('被测量特性不能为空')
    return
  }
  await msaPlanApi.addFromGauge({
    gaugeId: planGauge.value.id,
    charName: planForm.charName.trim(),
    tolerance: planForm.tolerance,
    plannedDate: planForm.plannedDate || null,
    owner: planForm.owner || undefined,
    remark: planForm.remark || undefined,
  })
  planVisible.value = false
  ElMessage.success('已加入公司级 MSA 计划')
  await loadPlans()
}

async function removePlan(plan: MsaPlan) {
  if (!canEdit.value) return
  await ElMessageBox.confirm(`删除 MSA 计划 ${plan.code}？`, '提示', { type: 'warning' })
  await msaPlanApi.remove(plan.id)
  ElMessage.success('已删除')
  await loadPlans()
}

async function loadPlans() {
  plans.value = await msaPlanApi.list({})
}

async function markInProgress(plan: MsaPlan) {
  if (!canEdit.value) return
  await msaPlanApi.updateStatus(plan.id, '进行中')
  await loadPlans()
}

async function load() {
  loading.value = true
  try {
    const [gauges, alertList] = await Promise.all([
      gaugeApi.list({ keyword: keyword.value || undefined, status: status.value || undefined }),
      gaugeApi.alerts(),
    ])
    rows.value = gauges
    alerts.value = alertList
  } finally {
    loading.value = false
  }
}

function openCreate() {
  if (!canEdit.value) return
  editingId.value = null
  Object.assign(form, {
    code: '', name: '', gaugeType: '长度', rangeMin: null, rangeMax: null, unit: 'mm',
    resolution: '', accuracy: '', deptId: null, owner: '', status: '在用',
    calibratedAt: '', nextCalibrate: '', remark: '',
  })
  dialogVisible.value = true
}

function openEdit(row: MsaGauge) {
  if (!canEdit.value) return
  editingId.value = row.id
  Object.assign(form, {
    code: row.code,
    name: row.name,
    gaugeType: row.gaugeType ?? '长度',
    rangeMin: row.rangeMin == null ? null : Number(row.rangeMin),
    rangeMax: row.rangeMax == null ? null : Number(row.rangeMax),
    unit: row.unit ?? '',
    resolution: row.resolution ?? '',
    accuracy: row.accuracy ?? '',
    deptId: row.deptId,
    owner: row.owner ?? '',
    status: row.status ?? '在用',
    calibratedAt: row.calibratedAt ?? '',
    nextCalibrate: row.nextCalibrate ?? '',
    remark: row.remark ?? '',
  })
  dialogVisible.value = true
}

async function submit() {
  if (!canEdit.value || !form.code || !form.name) {
    ElMessage.warning('量具编号与名称必填')
    return
  }
  if (!form.unit) {
    ElMessage.warning('请选择量程单位')
    return
  }
  if (form.rangeMin != null && form.rangeMax != null && form.rangeMin >= form.rangeMax) {
    ElMessage.warning('量程下限必须小于上限')
    return
  }
  const payload = {
    ...form,
    rangeMin: form.rangeMin,
    rangeMax: form.rangeMax,
    calibratedAt: form.calibratedAt || null,
    nextCalibrate: form.nextCalibrate || null,
  }
  if (editingId.value == null) {
    await gaugeApi.create(payload)
  } else {
    await gaugeApi.update(editingId.value, payload)
  }
  ElMessage.success('已保存')
  dialogVisible.value = false
  await load()
}

async function remove(row: MsaGauge) {
  if (!canEdit.value) return
  await ElMessageBox.confirm(`删除量具 ${row.code} ${row.name}？已引用它的 MSA 研究不受影响。`,
    '提示', { type: 'warning' })
  await gaugeApi.remove(row.id)
  ElMessage.success('已删除')
  await load()
}

onMounted(async () => {
  depts.value = await deptApi.tree()
  await Promise.all([load(), loadPlans()])
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">量具设备台账</h1>
        <p class="page-desc">
          公司级量具与校准记录；项目 MSA 从这里选量具，研究保存后自动回写对应的 MSA 计划。
        </p>
      </div>
      <div class="page-actions">
        <el-button v-if="canEdit" type="primary" @click="openCreate">新增量具</el-button>
      </div>
    </div>

    <div class="toolbar">
      <el-input v-model="keyword" placeholder="搜索编号 / 名称 / 类型" clearable
                class="toolbar-select" @change="load" />
      <el-select v-model="status" placeholder="状态" clearable style="width: 120px" @change="load">
        <el-option v-for="item in STATUS_OPTIONS" :key="item" :label="item" :value="item" />
      </el-select>
      <span class="toolbar-spacer" />
      <el-tag type="info" effect="plain">台账 {{ rows.length }} 台</el-tag>
      <el-tag v-if="alerts.length" type="warning" effect="plain">校准临期 {{ alerts.length }}</el-tag>
      <el-tag v-if="overdueCount" type="danger" effect="plain">已逾期 {{ overdueCount }}</el-tag>
    </div>

    <el-alert v-if="pendingPlans.length" type="info" :closable="false" show-icon class="alert-block"
              :title="`公司级 MSA 计划有 ${pendingPlans.length} 项待完成，项目里做完研究后会自动回写`" />

    <el-alert v-if="alerts.length" type="warning" :closable="false" show-icon class="alert-block"
              :title="`有 ${alerts.length} 台量具 30 天内到期或已逾期，请安排校准`">
      <div v-for="item in alerts" :key="item.id" class="alert-line">
        {{ item.code }} {{ item.name }} —— 下次校准 {{ item.nextCalibrate }}
        <span :class="item.level === '逾期' ? 'overdue' : 'muted'">
          （{{ item.level }}，{{ item.daysLeft }} 天）
        </span>
      </div>
    </el-alert>

    <div class="card card-flush">
      <el-table v-loading="loading" :data="rows" size="small">
      <el-table-column prop="code" label="编号" width="110" />
      <el-table-column prop="name" label="名称" min-width="150" />
      <el-table-column prop="gaugeType" label="类型" width="90" />
      <el-table-column label="量程" width="160">
        <template #default="{ row }">{{ rangeText(row) }}</template>
      </el-table-column>
      <el-table-column prop="resolution" label="分辨力" width="110" />
      <el-table-column prop="accuracy" label="精度" width="110" />
      <el-table-column label="归属部门" width="120">
        <template #default="{ row }">{{ deptNameOf(row.deptId) }}</template>
      </el-table-column>
      <el-table-column prop="owner" label="责任人" width="100" />
      <el-table-column label="状态" width="80">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status === '在用' ? 'success' : row.status === '停用' ? 'info' : 'danger'">
            {{ row.status }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="nextCalibrate" label="下次校准" width="120" />
      <el-table-column label="操作" width="240" fixed="right">
        <template #default="{ row }">
          <el-button v-if="canEdit" link type="primary" @click="openPlan(row)">加入 MSA 计划</el-button>
          <el-button v-if="canEdit" link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button v-if="canEdit" link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
      </el-table>
    </div>

    <!-- 公司级 MSA 计划：台账下发 → 项目研究 → 回写结论 -->
    <div class="card">
      <div class="card-head">
        <span class="card-title">公司级 MSA 计划</span>
        <span class="head-tags">
          <el-tag type="info" effect="plain">共 {{ plans.length }} 项</el-tag>
          <el-tag v-if="pendingPlans.length" type="warning" effect="plain">待完成 {{ pendingPlans.length }}</el-tag>
          <span class="card-hint">项目 MSA 研究保存后自动回写对应计划</span>
        </span>
      </div>
      <el-table :data="plans" size="small">
        <el-table-column prop="code" label="计划编号" width="130" />
        <el-table-column label="量具" min-width="150">
          <template #default="{ row }">{{ row.gaugeCode }} {{ row.gaugeName }}</template>
        </el-table-column>
        <el-table-column prop="charName" label="测量特性" min-width="130" />
        <el-table-column prop="tolerance" label="公差" width="90" align="right" />
        <el-table-column prop="plannedDate" label="计划日期" width="110" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="STATUS_TAG[row.status]">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="source" label="来源" width="80" />
        <el-table-column label="项目" min-width="150">
          <template #default="{ row }">{{ row.projectName ?? '—' }}</template>
        </el-table-column>
        <el-table-column prop="owner" label="责任人" width="90" />
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button v-if="canEdit && row.status === '计划'" link type="warning" @click="markInProgress(row)">
              开始
            </el-button>
            <el-button v-if="canEdit" link type="danger" @click="removePlan(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="planVisible" title="加入公司级 MSA 计划" width="520px">
      <el-form :model="planForm" label-width="96px">
        <el-form-item label="量具">
          <span>{{ planGauge?.code }} {{ planGauge?.name }}</span>
          <span class="muted" style="margin-left: 8px">
            分辨力 {{ planGauge?.resolution ?? '—' }} · 量程 {{ rangeText(planGauge) }}
          </span>
        </el-form-item>
        <el-form-item label="测量特性" required>
          <el-input v-model="planForm.charName" placeholder="如 阻值厚度 / 阻值示值误差" />
        </el-form-item>
        <el-form-item label="公差">
          <el-input-number v-model="planForm.tolerance" :min="0" :precision="4" style="width: 100%" />
        </el-form-item>
        <el-form-item label="计划日期">
          <el-date-picker v-model="planForm.plannedDate" type="date" value-format="YYYY-MM-DD"
                          style="width: 100%" />
        </el-form-item>
        <el-form-item label="责任人">
          <el-input v-model="planForm.owner" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="planForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="planVisible = false">取消</el-button>
        <el-button type="primary" @click="submitPlan">加入计划</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="dialogVisible" :title="editingId == null ? '新增量具' : '编辑量具'" width="640px">
      <el-form :model="form" label-width="96px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="量具编号" required>
              <el-input v-model="form.code" placeholder="如 G-001" :disabled="editingId != null" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="量具名称" required>
              <el-input v-model="form.name" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="类型">
              <el-select v-model="form.gaugeType" style="width: 100%" @change="onTypeChange">
                <el-option v-for="item in GAUGE_TYPES" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="状态">
              <el-select v-model="form.status" style="width: 100%">
                <el-option v-for="item in STATUS_OPTIONS" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="量程下限">
              <el-input-number v-model="form.rangeMin" :precision="4" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="量程上限">
              <el-input-number v-model="form.rangeMax" :precision="4" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="单位" required>
              <el-select v-model="form.unit" filterable allow-create default-first-option
                         placeholder="请选择单位" style="width: 100%">
                <el-option v-for="item in unitOptions" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="分辨力">
              <el-input v-model="form.resolution" :placeholder="resolutionPlaceholder" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="精度">
              <el-input v-model="form.accuracy" placeholder="如 ±0.02 或 ±0.5%FS" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="归属部门">
              <el-select v-model="form.deptId" clearable style="width: 100%">
                <el-option v-for="dept in depts" :key="dept.id" :label="dept.deptName" :value="dept.id" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="责任人">
              <el-input v-model="form.owner" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="上次校准">
              <el-date-picker v-model="form.calibratedAt" type="date" value-format="YYYY-MM-DD"
                              style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="下次校准">
              <el-date-picker v-model="form.nextCalibrate" type="date" value-format="YYYY-MM-DD"
                              style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.alert-line {
  font-size: var(--apqp-font-xs);
  line-height: 1.8;
}

.overdue {
  color: var(--apqp-danger);
  font-weight: 600;
}

.head-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
</style>
