<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  apqpApi,
  type Deliverable,
  type ProjectOverview,
  type StageView,
} from '@/api/apqp'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import { formatTime } from '@/utils/format'
import { DELIVERABLE_STATUS_TAG, STAGE_STATUS_TAG } from '@/utils/status'

const projectStore = useProjectStore()
const userStore = useUserStore()
const router = useRouter()
const route = useRoute()

const loading = ref(false)
const overview = ref<ProjectOverview | null>(null)
const activePhase = ref(1)

const STATUS_TYPE = DELIVERABLE_STATUS_TAG
const STAGE_TAG = STAGE_STATUS_TAG

/** 门径判定要 gate.decide；交付物按份授权 doc.<编号>.edit / .approve，粗粒度权限兼容旧角色 */
const canDecide = computed(() => userStore.hasPermission('gate.decide'))
const canEditDoc = (code: string) =>
  userStore.hasPermission(`doc.${code}.edit`) || userStore.hasPermission('doc.edit')
const canApproveDoc = (code: string) =>
  userStore.hasPermission(`doc.${code}.approve`) || userStore.hasPermission('doc.approve')

const currentStage = computed<StageView | null>(
  () => overview.value?.stages.find((stage) => stage.phase === activePhase.value) ?? null,
)

/** 交付物批准率，用于页头说明 */
const progressPercent = computed(() => {
  if (!overview.value || overview.value.totalDeliverables === 0) {
    return 0
  }
  return Math.round((overview.value.approvedDeliverables / overview.value.totalDeliverables) * 100)
})

/**
 * resetPhase=true 时跳到当前阶段：只在首次进入和切换项目时用，
 * 否则保存完某个表单就被拽回 P1，正在填的阶段直接丢了焦点。
 * 从表单页返回时 URL 带 ?phase=N，优先按它定位。
 */
async function load(resetPhase = false) {
  if (!projectStore.currentId) {
    return
  }
  loading.value = true
  try {
    overview.value = await apqpApi.overview(projectStore.currentId)
    const fromQuery = Number(route.query.phase)
    const queryPhase = Number.isInteger(fromQuery) && fromQuery >= 1 && fromQuery <= 5 ? fromQuery : null
    const stillThere = overview.value.stages.some((stage) => stage.phase === activePhase.value)
    if (queryPhase) {
      activePhase.value = queryPhase
    } else if (resetPhase || !stillThere) {
      activePhase.value = overview.value.currentPhase
    }
  } finally {
    loading.value = false
  }
}

/** 切换阶段时同步到地址栏，刷新或返回都能停在原阶段 */
function selectPhase(phase: number) {
  activePhase.value = phase
  router.replace({ path: route.path, query: { ...route.query, phase: String(phase) } })
}

/* ------------------------------ 交付物表单 ------------------------------ */
/** 纸质表单内容多，弹窗里滚动很难受——直接进独立页面填写 */
function openEdit(row: Deliverable) {
  router.push({ path: `/apqp/deliverables/${row.id}`, query: { phase: String(activePhase.value) } })
}

async function submit(row: Deliverable) {
  if (!canEditDoc(row.code)) return
  if (row.formAvailable && row.percent < 100) {
    ElMessage.warning(`表单还有 ${row.requiredTotal - row.filled} 项必填未完成，请先完善`)
    return
  }
  if (!row.formAvailable && !row.content) {
    ElMessage.warning('请先填写交付物内容')
    return
  }
  try {
    await apqpApi.submit(row.id)
    ElMessage.success('已提交审批')
    await load()
  } catch {
    // 拦截器已提示缺项
  }
}

function selfReviewBlocked(row: Deliverable) {
  // 与后端 operator() 一致：登录名优先，缺失时回退用户 ID，而不是显示姓名。
  const operator = userStore.profile?.username ?? userStore.profile?.id
  return !userStore.isAdmin && Boolean(row.submittedBy && row.submittedBy === operator)
}

async function approve(row: Deliverable) {
  if (!canApproveDoc(row.code) || selfReviewBlocked(row)) return
  await apqpApi.approve(row.id)
  ElMessage.success('已批准')
  await load()
}

async function reject(row: Deliverable) {
  if (!canApproveDoc(row.code) || selfReviewBlocked(row)) return
  const { value } = await ElMessageBox.prompt('请填写退回原因', `退回 ${row.code}`, {
    inputType: 'textarea',
    inputPattern: /\S+/,
    inputErrorMessage: '退回原因不能为空',
  })
  await apqpApi.reject(row.id, value)
  ElMessage.success('已退回')
  await load()
}

/* ------------------------------ 导出归档 ------------------------------ */
/** 纸质归档需要 Word / Excel；带登录态下载，直接 window.open 不会带 satoken */
async function exportDeliverable(row: Deliverable, format: 'docx' | 'xlsx') {
  try {
    const filename = await apqpApi.exportDeliverable(row.id, format, row.code)
    ElMessage.success(`已导出 ${filename}`)
  } catch (error) {
    ElMessage.error(`导出失败：${(error as Error).message}`)
  }
}

/* ------------------------------ 门径评审 ------------------------------ */
const gateDialog = ref(false)
const gateForm = reactive({ decision: '已通过' as '已通过' | '已退回', comment: '' })

function openGate() {
  if (!canDecide.value) return
  gateForm.decision = '已通过'
  gateForm.comment = ''
  gateDialog.value = true
}

async function submitGate() {
  if (!canDecide.value || !currentStage.value) {
    return
  }
  try {
    await apqpApi.review(currentStage.value.id, gateForm.decision, gateForm.comment)
    gateDialog.value = false
    ElMessage.success(gateForm.decision === '已通过' ? '阶段门径已通过' : '已退回该阶段')
    await load()
  } catch {
    // 错误信息由 axios 拦截器提示（含阻塞交付物清单）
  }
}

const blockingItems = computed(() =>
  (currentStage.value?.deliverables ?? []).filter(
    (item) => item.isRequired === 1 && item.status !== '已批准',
  ),
)

const ready = ref(false)

onMounted(async () => {
  // 先加载项目列表，顶栏项目下拉才有内容
  if (!projectStore.projects.length) {
    await projectStore.load()
  }
  await load(true)
  ready.value = true
})

/** 顶栏切换项目后重新拉概览 */
watch(() => projectStore.currentId, (id) => {
  if (ready.value && id) {
    load(true)
  }
})

/** 侧边栏「APQP 阶段」下按阶段直达：同一路由只变 query，需要手动跟随 */
watch(() => route.query.phase, (value) => {
  const phase = Number(value)
  if (Number.isInteger(phase) && phase >= 1 && phase <= 5) {
    activePhase.value = phase
  }
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">APQP 阶段与门径</h1>
        <p class="page-desc">
          五阶段依次推进；本阶段全部必选交付物「已批准」后，门径评审才能通过并解锁下一阶段。
          <span v-if="overview">当前批准率 {{ progressPercent }}%。</span>
        </p>
      </div>
      <div class="page-actions">
        <template v-if="overview">
          <el-tag type="primary" effect="plain">当前 P{{ overview.currentPhase }}</el-tag>
          <el-tag type="success" effect="plain">
            已批准 {{ overview.approvedDeliverables }}/{{ overview.totalDeliverables }}
          </el-tag>
          <el-tag v-if="overview.pendingReviewDeliverables" type="warning" effect="plain">
            待审批 {{ overview.pendingReviewDeliverables }}
          </el-tag>
        </template>
        <el-button v-if="canDecide" type="primary" :disabled="!currentStage" @click="openGate">
          门径评审
        </el-button>
      </div>
    </div>

    <div v-loading="loading">
      <div v-if="overview" class="card stages-card">
        <el-steps :active="activePhase - 1" finish-status="success" align-center process-status="process">
          <el-step v-for="stage in overview.stages" :key="stage.id"
                   :title="`P${stage.phase} ${stage.name}`"
                   :description="`${stage.approvedCount}/${stage.totalCount} · ${stage.status}`"
                   style="cursor: pointer" @click="selectPhase(stage.phase)" />
        </el-steps>
      </div>

      <div v-if="currentStage" class="card card-flush">
        <div class="stage-head">
          <div class="stage-title-row">
            <span class="stage-title">P{{ currentStage.phase }} {{ currentStage.name }}</span>
            <el-tag :type="STAGE_TAG[currentStage.status]" size="small" effect="plain">
              {{ currentStage.status }}
            </el-tag>
            <el-tag :type="currentStage.gateStatus === '已通过' ? 'success' : 'info'" size="small" effect="plain">
              门径：{{ currentStage.gateStatus }}
            </el-tag>
          </div>
          <div class="stage-actions">
            <span class="muted">
              必选 {{ currentStage.requiredApprovedCount }}/{{ currentStage.requiredCount }} 已批准
            </span>
          </div>
        </div>
        <div class="stage-body">
          <p class="muted stage-objective">{{ currentStage.objective }}</p>
          <p v-if="currentStage.gateComment" class="muted stage-objective">
            评审意见：{{ currentStage.gateComment }}
            <span v-if="currentStage.gateReviewer">（{{ currentStage.gateReviewer }}）</span>
          </p>
        </div>

        <el-table :data="currentStage.deliverables" size="small">
          <el-table-column prop="code" label="编号" width="76" />
          <el-table-column prop="name" label="交付物" min-width="180" />
          <el-table-column prop="owner" label="责任" width="84" />
          <el-table-column label="必选" width="62">
            <template #default="{ row }">
              <el-tag v-if="row.isRequired === 1" size="small" type="danger" effect="plain">必选</el-tag>
              <span v-else class="muted">可选</span>
            </template>
          </el-table-column>
          <el-table-column label="完整度" width="112">
            <template #default="{ row }">
              <template v-if="row.formAvailable">
                <div class="pct-line">
                  <span class="pct-value">{{ row.percent }}%</span>
                  <span class="muted pct-count">{{ row.filled }}/{{ row.requiredTotal }}</span>
                </div>
                <el-progress :percentage="row.percent" :stroke-width="6" :show-text="false"
                             :status="row.percent === 100 ? 'success' : undefined" />
              </template>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="86">
            <template #default="{ row }">
              <el-tag size="small" :type="STATUS_TYPE[row.status]">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="审批信息" min-width="130">
            <template #default="{ row }">
              <span v-if="row.status === '已批准'" class="muted">{{ row.approvedBy }} · {{ formatTime(row.approvedAt) }}</span>
              <span v-else-if="row.status === '待审批'" class="muted">
                {{ row.submittedBy }} 提交<span v-if="selfReviewBlocked(row)">（本人提交，不能自审）</span>
              </span>
              <span v-else-if="row.status === '已退回'" class="reject-reason">
                {{ row.rejectedBy }} 退回<span v-if="row.rejectedAt"> · {{ formatTime(row.rejectedAt) }}</span><span
                  v-if="row.rejectReason">：{{ row.rejectReason }}</span>
              </span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="212" fixed="right">
            <template #default="{ row }">
              <div class="row-actions">
                <el-button link type="primary" size="small" @click="openEdit(row)">
                  {{ row.status === '待审批' || row.status === '已批准' || !canEditDoc(row.code) ? '查看' : '填表' }}
                </el-button>
                <el-button v-if="(row.status === '编制中' || row.status === '未开始' || row.status === '已退回')
                               && canEditDoc(row.code)"
                           link type="primary" size="small" @click="submit(row)">提交</el-button>
                <el-button v-if="row.status === '待审批' && canApproveDoc(row.code)"
                           link type="success" size="small"
                           :disabled="selfReviewBlocked(row)" @click="approve(row)">批准</el-button>
                <el-button v-if="row.status === '待审批' && canApproveDoc(row.code)"
                           link type="danger" size="small"
                           :disabled="selfReviewBlocked(row)" @click="reject(row)">退回</el-button>
                <el-dropdown trigger="click" @command="(format: 'docx' | 'xlsx') => exportDeliverable(row, format)">
                  <el-button link type="info" size="small">导出</el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="docx">导出 Word（.docx）</el-dropdown-item>
                      <el-dropdown-item command="xlsx">导出 Excel（.xlsx）</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </div>

    <el-dialog v-model="gateDialog" title="阶段门径评审" width="560px">
      <el-alert v-if="blockingItems.length" type="warning" :closable="false" show-icon
                :title="`还有 ${blockingItems.length} 项必选交付物未批准，无法通过门径`"
                style="margin-bottom: 12px">
        <div v-for="item in blockingItems" :key="item.id" class="blocking-item">
          {{ item.code }} {{ item.name }} —— {{ item.status }}
        </div>
      </el-alert>
      <el-form label-width="96px">
        <el-form-item label="评审结论">
          <el-radio-group v-model="gateForm.decision">
            <el-radio value="已通过">通过</el-radio>
            <el-radio value="已退回">退回</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="评审意见">
          <el-input v-model="gateForm.comment" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="gateDialog = false">取消</el-button>
        <el-button type="primary" :disabled="gateForm.decision === '已通过' && blockingItems.length > 0"
                   @click="submitGate">提交结论</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.stages-card {
  padding: 20px 12px 10px;
}

.stage-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 14px 20px;
  border-bottom: 1px solid var(--apqp-border);
}

.stage-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.stage-title {
  font-size: var(--apqp-font-lg);
  font-weight: 600;
}

.stage-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.stage-body {
  padding: 10px 20px 12px;
}

.stage-objective {
  margin: 0;
}

.stage-objective + .stage-objective {
  margin-top: 4px;
}

.reject-reason {
  color: var(--apqp-danger);
  font-size: var(--apqp-font-xs);
}

.blocking-item {
  font-size: var(--apqp-font-xs);
  line-height: 1.8;
}

.pct-line {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  line-height: 1.2;
  margin-bottom: 2px;
}

.pct-value {
  font-size: var(--apqp-font-xs);
  color: var(--apqp-text);
}

.pct-count {
  font-size: 11px;
}

/*
 * 操作列：`填表/提交` 是 el-button，`导出` 被 el-dropdown 包了一层。
 * Element Plus 用 `.el-button + .el-button` 加左外边距，跨过下拉容器后间距就断了；
 * 而 inline-block 基线对齐又让下拉里的按钮偏高。统一交给 flex 管对齐与间距。
 */
.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  white-space: nowrap;

  :deep(.el-button) {
    margin-left: 0;
  }

  :deep(.el-dropdown) {
    display: inline-flex;
    align-items: center;
    line-height: 1;
  }
}
</style>
