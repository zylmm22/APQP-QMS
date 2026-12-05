<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown } from '@element-plus/icons-vue'
import { ppapApi, type PpapGate, type PpapView } from '@/api/quality'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import { TOKEN_KEY } from '@/api/http'

const projectStore = useProjectStore()
const userStore = useUserStore()
/** 后端写接口的权限点：等级/要素/证据/打包要 ppap.edit，提交要 ppap.approve */
const canEdit = computed(() => userStore.hasPermission('ppap.edit'))
const canApprove = computed(() => userStore.hasPermission('ppap.approve'))

const view = ref<PpapView | null>(null)
const loading = ref(false)
const packaging = ref(false)
const submitting = ref(false)
const lastPackage = ref<{ zipName: string; fileCount: number; pkgHash: string; files: string[] } | null>(null)
/** 导出前置门禁：P1–P3 的必选交付物未全部批准归档时，只能只读预览 */
const gate = ref<PpapGate | null>(null)
const canExport = computed(() => gate.value?.unlocked === true)

/** 两条前置条件的口径说明：用户问过「两块提示是不是重复」，答案就写在这里 */
const GATE_TIP = '前置交付物：P1–P3 的必选交付物是否全部「已批准」。'
  + '未归档时整份 PPAP 只读，提交、导出与打包都会被拒绝。'
const ELEMENT_TIP = 'PPAP 要素：本表 18 项中，按当前提交等级要求必交的那些是否已完成。'
  + '它只看本表状态，与前置交付物是否批准无关。'

/** 两项都通过时整卡隐藏 */
const readiness = computed(() => ({
  passed: gate.value?.unlocked === true && view.value?.ready === true,
}))

const progress = computed(() => {
  if (!view.value || view.value.requiredCount === 0) {
    return 0
  }
  return Math.round((view.value.completedCount / view.value.requiredCount) * 100)
})

/** 首次加载完成后才响应顶栏项目切换，避免与 onMounted 重复请求 */
const ready = ref(false)

async function load() {
  if (!projectStore.currentId) {
    return
  }
  loading.value = true
  try {
    const [current, gateState] = await Promise.all([
      ppapApi.view(projectStore.currentId),
      ppapApi.gate(projectStore.currentId),
    ])
    view.value = current
    gate.value = gateState
  } finally {
    loading.value = false
  }
}

async function changeLevel(level: number) {
  if (!canEdit.value) return
  await ppapApi.updateLevel(projectStore.currentId!, level)
  ElMessage.success(`提交等级已改为 Level ${level}`)
  await load()
}

async function changeStatus(element: PpapView['elements'][number], status: string) {
  if (!canEdit.value) return
  await ppapApi.updateElement(element.id, { status, evidence: element.evidence ?? undefined })
  await load()
}

async function editEvidence(element: PpapView['elements'][number]) {
  if (!canEdit.value) return
  let value: string
  try {
    ({ value } = await ElMessageBox.prompt('证据 / 说明', element.name, {
      inputValue: element.evidence ?? '',
      inputType: 'textarea',
    }))
  } catch {
    return
  }
  await ppapApi.updateElement(element.id, { evidence: value })
  ElMessage.success('已保存')
  await load()
}

async function submit() {
  if (!canApprove.value || !view.value?.ready || !canExport.value
    || view.value.submission.status === '已提交') return
  try {
    await ElMessageBox.confirm('提交后 PPAP 进入「已提交」状态。继续？', '提交 PPAP', { type: 'warning' })
  } catch {
    return
  }
  submitting.value = true
  try {
    await ppapApi.submit(projectStore.currentId!)
    ElMessage.success('已提交')
    await load()
  } finally {
    submitting.value = false
  }
}

async function buildPackage() {
  if (!canEdit.value) return
  packaging.value = true
  try {
    lastPackage.value = await ppapApi.buildPackage(projectStore.currentId!)
    ElMessage.success(`已生成 ${lastPackage.value.fileCount} 个文件`)
  } finally {
    packaging.value = false
  }
}

function printPreview() {
  window.print()
}

/** 带登录态的下载：直接 window.open 不会带 satoken，改用 fetch + Blob。 */
async function download(url: string, filename: string) {
  const token = localStorage.getItem(TOKEN_KEY) ?? ''
  const response = await fetch(url, { headers: { satoken: token } })
  if (!response.ok) {
    const text = await response.text()
    ElMessage.error(`下载失败：${text.slice(0, 200)}`)
    return
  }
  const blob = await response.blob()
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = filename
  link.click()
  URL.revokeObjectURL(link.href)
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
        <h1 class="page-title">PPAP 提交</h1>
        <p class="page-desc">
          按提交等级逐项完成 18 项要素并留存证据；P1–P3 必选交付物未全部批准归档前，导出与打包锁定。
        </p>
      </div>
      <div class="page-actions">
        <template v-if="view">
          <el-button type="primary"
                     :disabled="!view.ready || !canExport || !canApprove || view.submission.status === '已提交'"
                     :loading="submitting" @click="submit">提交 PPAP</el-button>
          <el-button type="success" :disabled="!view.ready || !canExport || !canEdit" :loading="packaging"
                     @click="buildPackage">冻结并打包</el-button>
          <el-dropdown trigger="click">
            <el-button :disabled="!canExport">
              导出<el-icon class="el-icon--right"><ArrowDown /></el-icon>
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item
                  @click="download(ppapApi.cpExportUrl(projectStore.currentId!), '控制计划.xlsx')">
                  控制计划（.xlsx）
                </el-dropdown-item>
                <el-dropdown-item
                  @click="download(ppapApi.fmeaExportUrl(projectStore.currentId!), 'PFMEA.xlsx')">
                  PFMEA（.xlsx）
                </el-dropdown-item>
                <el-dropdown-item divided :disabled="!view.ready || !canExport || !canEdit"
                                  @click="download(ppapApi.downloadUrl(projectStore.currentId!), 'PPAP.zip')">
                  PPAP 打包（.zip）
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-button @click="printPreview">打印预览</el-button>
        </template>
      </div>
    </div>

    <div class="toolbar">
      <template v-if="view">
        <span class="muted">提交等级</span>
        <el-radio-group :model-value="view.submission.level" :disabled="!canEdit"
                        @change="changeLevel($event as number)">
          <el-radio-button v-for="level in [1, 2, 3, 4, 5]" :key="level" :value="level">
            L{{ level }}
          </el-radio-button>
        </el-radio-group>
        <el-divider direction="vertical" />
        <el-tag :type="view.ready ? 'success' : 'warning'" effect="plain">
          必交 {{ view.completedCount }}/{{ view.requiredCount }}（{{ progress }}%）
        </el-tag>
        <el-tag :type="view.submission.status === '已提交' ? 'success' : 'info'" effect="plain">
          {{ view.submission.status }}
        </el-tag>
        <el-tag v-if="!canEdit" type="warning" effect="plain">只读：没有 PPAP 编辑权限</el-tag>
      </template>
    </div>

    <!--
      就绪检查：两条前置条件口径不同，合并成一张卡两行说明，避免两个色块重复占地方。
      红块查的是 apqp_deliverable（P1–P3 必选交付物），黄块查的是 ppap_element（18 项要素本身）。
    -->
    <div v-if="view && !readiness.passed" class="card readiness">
      <div class="card-head">
        <span class="card-title">就绪检查</span>
        <span class="card-hint">两项都通过才能提交与打包</span>
      </div>

      <div class="check-row" :class="gate?.unlocked ? 'is-ok' : 'is-bad'">
        <el-tooltip placement="top" :content="GATE_TIP">
          <span class="check-name">前置交付物</span>
        </el-tooltip>
        <span class="check-value num">
          {{ gate ? `${gate.approvedRequired} / ${gate.totalRequired} 已批准` : '—' }}
        </span>
        <el-tag :type="gate?.unlocked ? 'success' : 'danger'" size="small" effect="plain">
          {{ gate?.unlocked ? '已归档' : '未归档' }}
        </el-tag>
        <el-popover v-if="gate && !gate.unlocked" placement="bottom-start" :width="420" trigger="click">
          <template #reference>
            <el-button link type="danger" size="small">
              查看 {{ gate.blocking.length }} 项缺项
            </el-button>
          </template>
          <ul class="miss-list">
            <li v-for="item in gate.blocking" :key="item">{{ item }}</li>
          </ul>
        </el-popover>
        <span v-else class="check-hint">P1–P3 必选交付物已全部批准</span>
      </div>

      <div class="check-row" :class="view.ready ? 'is-ok' : 'is-bad'">
        <el-tooltip placement="top" :content="ELEMENT_TIP">
          <span class="check-name">PPAP 要素</span>
        </el-tooltip>
        <span class="check-value num">
          {{ view.requiredCount - view.missing.length }} / {{ view.requiredCount }} 必交完成
        </span>
        <el-tag :type="view.ready ? 'success' : 'warning'" size="small" effect="plain">
          {{ view.ready ? '已齐备' : '有缺项' }}
        </el-tag>
        <el-popover v-if="!view.ready" placement="bottom-start" :width="420" trigger="click">
          <template #reference>
            <el-button link type="warning" size="small">查看 {{ view.missing.length }} 项缺项</el-button>
          </template>
          <ul class="miss-list">
            <li v-for="item in view.missing" :key="item">{{ item }}</li>
          </ul>
        </el-popover>
        <span v-else class="check-hint">按所选提交等级，必交要素均已完成</span>
      </div>
    </div>

    <el-alert v-if="lastPackage" type="success" :closable="true" show-icon class="alert-block"
              @close="lastPackage = null">
      <template #title>
        已打包：{{ lastPackage.zipName }}（{{ lastPackage.fileCount }} 个文件）
      </template>
      <div class="muted">ZIP 哈希 SHA-256：{{ lastPackage.pkgHash }}</div>
      <div class="muted">包含：{{ lastPackage.files.join('、') }}</div>
    </el-alert>

    <div v-if="view" class="card">
      <div class="card-head">
        <span class="card-title">PPAP 18 项要素</span>
        <span class="card-hint">状态可直接在行内修改；证据用于链接归档文件或说明</span>
      </div>

      <el-table v-loading="loading" :data="view.elements" size="small">
        <el-table-column prop="elementNo" label="序号" width="70" />
        <el-table-column prop="name" label="PPAP 要素" min-width="200" />
        <el-table-column label="是否必交" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="row.isRequired === 1 ? 'danger' : 'info'" effect="plain">
              {{ row.isRequired === 1 ? '必交' : '选交' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="等级要求" width="90">
          <template #default="{ row }">≥ L{{ row.minLevel }}</template>
        </el-table-column>
        <el-table-column label="状态" width="130">
          <template #default="{ row }">
            <el-select :model-value="row.status" size="small" style="width: 100%"
                       :disabled="!canEdit"
                       @change="changeStatus(row, $event as string)">
              <el-option label="未完成" value="未完成" />
              <el-option label="进行中" value="进行中" />
              <el-option label="已完成" value="已完成" />
              <el-option label="不适用" value="不适用" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="证据 / 说明" min-width="260">
          <template #default="{ row }">
            <span class="muted">{{ row.evidence || row.note || '—' }}</span>
            <el-button v-if="canEdit" link type="primary" size="small"
                       @click="editEvidence(row)">编辑</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div v-else-if="!loading" class="card empty-block">
      <el-empty description="该项目还没有 PPAP 提交记录" :image-size="96" />
    </div>
  </div>
</template>

<style scoped lang="scss">
:deep(.el-alert__description) {
  margin-top: 4px;
}

/* 就绪检查：一卡两行，每行一个前置条件 */
.readiness {
  margin-bottom: var(--apqp-space-4);
}

.check-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--apqp-space-3);
  padding: 10px 12px;
  border-radius: 6px;
  border: 1px solid var(--apqp-border);
}

.check-row + .check-row {
  margin-top: 8px;
}

.check-row.is-ok {
  background: var(--apqp-success-soft);
  border-color: #bbf7d0;
}

.check-row.is-bad {
  background: var(--apqp-warning-soft);
  border-color: #fde68a;
}

.check-name {
  min-width: 88px;
  font-weight: 600;
  color: var(--apqp-text);
  cursor: help;
  border-bottom: 1px dashed var(--apqp-border-strong);
}

.check-value {
  font-size: var(--apqp-font-sm);
  color: var(--apqp-text-secondary);
}

.check-hint {
  font-size: var(--apqp-font-xs);
  color: var(--apqp-text-muted);
}

.miss-list {
  margin: 0;
  padding-left: 18px;
  max-height: 240px;
  overflow-y: auto;
  font-size: var(--apqp-font-xs);
  line-height: 1.8;
}
</style>
