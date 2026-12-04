<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  apqpApi,
  type Deliverable,
  type FormData,
  type FormSchema,
  type SyncPreview,
} from '@/api/apqp'
import FormRenderer from '@/components/FormRenderer.vue'
import { useUserStore } from '@/stores/user'
import { formatTime } from '@/utils/format'
import { DELIVERABLE_STATUS_TAG } from '@/utils/status'

/**
 * 交付物填写页。
 *
 * 纸质表单通常一屏放不下，弹窗里滚动很难受，因此改成独立路由页：
 * 整页宽度、可打印、可导出 Word / Excel；地址栏带 id，可直接分享给审批人。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const deliverableId = computed(() => String(route.params.id ?? ''))
const loading = ref(false)
const saving = ref(false)
const deliverable = ref<Deliverable | null>(null)
const schema = ref<FormSchema | null>(null)
const formData = ref<FormData>({ fields: {}, tables: {}, sign: {} })
const meta = reactive({ owner: '', isRequired: 1, content: '' })

/** 交付物权限：该份的 doc.<编号>.edit / .approve 任一命中，或粗粒度 doc.edit / doc.approve */
const canEdit = computed(() => {
  const code = deliverable.value?.code
  return !!code && (userStore.hasPermission(`doc.${code}.edit`) || userStore.hasPermission('doc.edit'))
})
const canApprove = computed(() => {
  const code = deliverable.value?.code
  return !!code && (userStore.hasPermission(`doc.${code}.approve`) || userStore.hasPermission('doc.approve'))
})
const locked = computed(
  () => deliverable.value?.status === '待审批' || deliverable.value?.status === '已批准',
)
const readonly = computed(() => locked.value || !canEdit.value)

const selfReviewBlocked = computed(() => {
  const operator = userStore.profile?.username ?? userStore.profile?.id
  const submittedBy = deliverable.value?.submittedBy
  return !userStore.isAdmin && Boolean(submittedBy && submittedBy === operator)
})

const STATUS_TYPE = DELIVERABLE_STATUS_TAG

/** 与后端 FormDataBinder.completeness 同规则的前端实时完整度 */
const progress = computed(() => {
  if (!schema.value) {
    return { filled: 0, total: 0, percent: 100, missing: [] as string[] }
  }
  let total = 0
  let filled = 0
  const missing: string[] = []
  for (const section of schema.value.sections) {
    if (section.type === 'fields') {
      for (const field of section.fields ?? []) {
        if (!field.required) continue
        total++
        if ((formData.value.fields[field.k] ?? '').trim()) {
          filled++
        } else {
          missing.push(field.label)
        }
      }
    } else if (section.type === 'table' && section.required) {
      const rows = formData.value.tables[section.key] ?? []
      const presetCount = section.defaultRows?.length ?? 0
      // 与后端 FormDataBinder.rowFilled 对齐：预置行只看「非模板列」，
      // 模板列包含 fixed（表格印好的内容）与 prefilled（给了可改的基线值）两类。
      // 之前这里只判了 fixed，带 prefilled 的清单会出现前端显示未完成、
      // 后端却允许提交的两套结论。
      const touched = (row: Record<string, string>, index: number) =>
        (section.columns ?? []).some(
          (column) =>
            (!(column.fixed || column.prefilled) || index >= presetCount) &&
            (row[column.k] ?? '').trim() !== '',
        )
      if (section.requireAllRows && rows.length) {
        total += rows.length
        rows.forEach((row, index) => {
          if (touched(row, index)) {
            filled++
          } else {
            const label = (section.columns ?? []).find((column) => column.fixed)
            missing.push(label ? `${section.title} · ${row[label.k]}` : `${section.title} · 第${index + 1}行`)
          }
        })
      } else {
        total++
        if (rows.some((row, index) => touched(row, index))) {
          filled++
        } else {
          missing.push(section.title)
        }
      }
    }
  }
  return {
    filled,
    total,
    percent: total === 0 ? 100 : Math.round((filled * 100) / total),
    missing,
  }
})

async function load() {
  loading.value = true
  try {
    const detail = await apqpApi.detail(deliverableId.value)
    deliverable.value = detail.deliverable
    const data: Partial<FormData> = detail.deliverable.data ?? {}
    // 先装数据再挂模板，让渲染器的骨架初始化作用在真实数据上
    formData.value = {
      fields: { ...(data.fields ?? {}) },
      tables: { ...(data.tables ?? {}) },
      sign: { ...(data.sign ?? {}) },
    }
    schema.value = detail.schema
    Object.assign(meta, {
      owner: detail.deliverable.owner ?? '',
      isRequired: detail.deliverable.isRequired ?? 1,
      content: detail.deliverable.content ?? '',
    })
  } finally {
    loading.value = false
  }
}

function payload() {
  // isRequired 不随保存提交：后端已从请求体移除该字段，由种子数据/模板决定
  if (!schema.value) {
    return {
      owner: meta.owner,
      content: meta.content,
    }
  }
  return {
    owner: meta.owner,
    content: meta.content,
    fields: formData.value.fields,
    tables: formData.value.tables,
    sign: formData.value.sign,
  }
}

async function save(silent = false) {
  if (!deliverable.value || readonly.value) return false
  saving.value = true
  try {
    await apqpApi.updateDeliverable(deliverableId.value, payload())
    if (!silent) ElMessage.success('已保存')
    return true
  } finally {
    saving.value = false
  }
}

/** 返回门径页时带回阶段，否则会跳回当前阶段而不是刚才那一阶段 */
function backToGate() {
  const phase = route.query.phase
  router.push({ path: '/apqp/gate', query: phase ? { phase: String(phase) } : {} })
}

async function saveAndBack() {
  if (await save()) backToGate()
}

async function submit() {
  if (!canEdit.value) return
  if (!(await save(true))) return
  try {
    await apqpApi.submit(deliverableId.value)
    ElMessage.success('已提交审批')
    await load()
  } catch {
    // 缺项清单由 axios 拦截器提示
  }
}

async function approve() {
  if (!canApprove.value || selfReviewBlocked.value) return
  await apqpApi.approve(deliverableId.value)
  ElMessage.success('已批准')
  await load()
}

async function reject() {
  if (!canApprove.value || selfReviewBlocked.value) return
  const { value } = await ElMessageBox.prompt('请填写退回原因', '退回交付物', {
    inputType: 'textarea',
    inputPattern: /\S+/,
    inputErrorMessage: '退回原因不能为空',
  })
  await apqpApi.reject(deliverableId.value, value)
  ElMessage.success('已退回')
  await load()
}

/* ------------------------------ 导出 ------------------------------ */
const exporting = ref<'docx' | 'xlsx' | null>(null)

async function exportAs(format: 'docx' | 'xlsx') {
  exporting.value = format
  try {
    const filename = await apqpApi.exportDeliverable(
      deliverableId.value, format, deliverable.value?.code ?? 'deliverable')
    ElMessage.success(`已导出 ${filename}`)
  } catch (error) {
    ElMessage.error(`导出失败：${(error as Error).message}`)
  } finally {
    exporting.value = null
  }
}

function printPage() {
  window.print()
}

/* ------------------------------ 工具数据联动 ------------------------------ */
/**
 * 同步只搬数字，不改审批状态：
 * fill 只填空单元格，overwrite 才覆盖；fixed 列永远不写。
 */
const syncPreview = ref<SyncPreview | null>(null)
const syncDialog = ref(false)
const syncMode = ref<'fill' | 'overwrite'>('fill')
const syncing = ref(false)
const pushing = ref(false)

async function loadSyncPreview() {
  try {
    syncPreview.value = await apqpApi.syncPreview(deliverableId.value)
  } catch {
    syncPreview.value = null
  }
}

async function openSync() {
  await loadSyncPreview()
  if (!syncPreview.value) {
    ElMessage.warning('该交付物暂不支持工具同步')
    return
  }
  syncMode.value = 'fill'
  syncDialog.value = true
}

async function doSync() {
  syncing.value = true
  try {
    const result = await apqpApi.syncDeliverable(deliverableId.value, syncMode.value)
    ElMessage.success(result.message)
    syncDialog.value = false
    await load()
    await loadSyncPreview()
  } catch (error) {
    ElMessage.error((error as Error).message || '同步失败')
  } finally {
    syncing.value = false
  }
}

/** P3-09：把计划行下发到 MSA 模块，并把状态回填到本表 */
async function pushMsaPlan() {
  pushing.value = true
  try {
    const result = await apqpApi.pushMsaPlan(deliverableId.value)
    ElMessage.success(result.message)
    if (result.messages.length) {
      ElMessage.info(result.messages.join('；'))
    }
    await load()
    await loadSyncPreview()
  } catch (error) {
    ElMessage.error((error as Error).message || '下发失败')
  } finally {
    pushing.value = false
  }
}

const isMsaPlan = computed(() => deliverable.value?.code === 'P3-09')

onMounted(async () => {
  await load()
  await loadSyncPreview()
})
</script>

<template>
  <div v-loading="loading" class="deliverable-page print-portrait">
    <!-- 顶栏 -->
    <div class="page-head">
      <div class="head-left">
        <el-button link @click="backToGate">← 返回门径</el-button>
        <span class="title">{{ deliverable?.code }} {{ deliverable?.name }}</span>
        <el-tag v-if="deliverable" size="small" :type="STATUS_TYPE[deliverable.status]">
          {{ deliverable.status }}
        </el-tag>
        <el-tag v-if="deliverable?.formRev" size="small" type="info" effect="plain">
          表单 Rev.{{ deliverable.formRev }}
        </el-tag>
      </div>
      <div class="head-actions">
        <el-button v-if="syncPreview?.pullSupported && !readonly" type="primary" plain
                   @click="openSync">
          同步工具数据
        </el-button>
        <el-button v-if="isMsaPlan && !readonly" type="primary" plain
                   :loading="pushing" @click="pushMsaPlan">
          下发到 MSA 计划
        </el-button>
        <el-button :loading="exporting === 'docx'" @click="exportAs('docx')">导出 Word</el-button>
        <el-button :loading="exporting === 'xlsx'" @click="exportAs('xlsx')">导出 Excel</el-button>
        <el-button @click="printPage">打印</el-button>
      </div>
    </div>

    <el-alert v-if="deliverable?.status === '待审批' && selfReviewBlocked" type="warning" :closable="false" show-icon
              title="这是您本人提交的交付物，不能自审；请由其他审批人批准或退回。" style="margin-bottom: 12px" />

    <el-alert v-if="deliverable?.status === '已退回' && deliverable.rejectReason"
              type="error" :closable="false" show-icon
              :title="`退回原因：${deliverable.rejectReason}`" style="margin-bottom: 12px" />

    <!-- 工具数据状态：来源、上次同步时间、是否已过期 -->
    <el-alert v-if="syncPreview?.pullSupported" :closable="false" show-icon
              :type="syncPreview.stale ? 'warning' : syncPreview.available ? 'info' : 'info'"
              style="margin-bottom: 12px">
      <template #title>
        <span>
          数据来源：{{ syncPreview.providerLabel }}
          <template v-if="syncPreview.syncAt"> ｜ 上次同步：{{ syncPreview.syncAt.replace('T', ' ').slice(0, 16) }}</template>
          <template v-else> ｜ 尚未同步</template>
          <template v-if="syncPreview.stale"> ｜ <b>工具数据已更新，建议重新同步</b></template>
        </span>
      </template>
      <div v-for="(note, index) in syncPreview.notes" :key="index" class="muted">{{ note }}</div>
    </el-alert>

    <!-- 操作条 -->
    <div class="action-bar">
      <div class="bar-item">
        <span class="bar-label">责任岗位</span>
        <el-input v-model="meta.owner" size="small" style="width: 120px" :disabled="readonly" />
      </div>
      <!-- 是否必选由模板/种子数据决定，是门径卡点的判定依据；仅展示，不提供修改入口 -->
      <div class="bar-item">
        <span class="bar-label">必选交付物</span>
        <el-tag size="small" :type="meta.isRequired === 1 ? 'danger' : 'info'" effect="plain">
          {{ meta.isRequired === 1 ? '必选' : '条件性' }}
        </el-tag>
      </div>
      <div class="bar-item">
        <span class="bar-label">完整度</span>
        <el-progress :percentage="progress.percent" :stroke-width="10" style="width: 200px"
                     :status="progress.percent === 100 ? 'success' : undefined" />
      </div>
      <el-popover v-if="progress.missing.length" placement="bottom-start" :width="360" trigger="click">
        <template #reference>
          <el-button link type="danger" size="small">缺 {{ progress.missing.length }} 项必填</el-button>
        </template>
        <ul class="miss-list">
          <li v-for="item in progress.missing" :key="item">{{ item }}</li>
        </ul>
      </el-popover>

      <div class="bar-spacer" />

      <template v-if="!readonly">
        <el-button size="small" :loading="saving" @click="save()">保存</el-button>
        <el-button type="primary" size="small" @click="saveAndBack">保存并返回</el-button>
        <el-button v-if="deliverable && deliverable.status !== '已批准'"
                   type="success" size="small" @click="submit">提交审批</el-button>
      </template>
      <template v-if="deliverable?.status === '待审批' && canApprove">
        <el-button type="success" size="small" :disabled="selfReviewBlocked" @click="approve">批准</el-button>
        <el-button type="danger" size="small" :disabled="selfReviewBlocked" @click="reject">退回</el-button>
      </template>
      <el-tag v-if="!canEdit" type="warning" size="small" effect="plain">只读</el-tag>
    </div>

    <!-- 表单 -->
    <FormRenderer v-if="schema" v-model="formData" :schema="schema" :readonly="readonly"
                  :missing="progress.missing" class="paper-area" />

    <el-card v-else-if="!loading" shadow="never" style="margin-top: 16px">
      <p class="muted" style="margin: 0 0 12px">该交付物暂无标准表单模板，按自由文本填写正文。</p>
      <el-input v-model="meta.content" type="textarea" :rows="16" :disabled="readonly"
                placeholder="填写交付物正文" />
    </el-card>

    <!-- 结论摘要 -->
    <div v-if="schema" class="summary-row">
      <span class="bar-label">结论摘要</span>
      <el-input v-model="meta.content" size="small" :disabled="readonly"
                placeholder="一句话结论，用于列表与门径评审摘要（可选）" />
    </div>

    <div v-if="deliverable?.submittedAt || deliverable?.approvedAt || deliverable?.rejectedAt"
         class="audit-line muted">
      <span v-if="deliverable.submittedBy">提交：{{ deliverable.submittedBy }} · {{ formatTime(deliverable.submittedAt) }}</span>
      <span v-if="deliverable.status === '已批准' && deliverable.approvedBy">
        批准：{{ deliverable.approvedBy }} · {{ formatTime(deliverable.approvedAt) }}
      </span>
      <span v-if="deliverable.status === '已退回' && deliverable.rejectedBy">
        退回：{{ deliverable.rejectedBy }} · {{ formatTime(deliverable.rejectedAt) }}
      </span>
    </div>

    <!-- 同步预览：先看清会写哪些单元格，再决定是否覆盖 -->
    <el-dialog v-model="syncDialog" title="同步工具数据" width="760px" top="8vh">
      <div v-if="syncPreview" class="sync-body">
        <p class="sync-summary">
          来源：<b>{{ syncPreview.providerLabel }}</b>
          ｜ 可写入单元格 <b>{{ syncPreview.fillable }}</b> 个
          ｜ 已有内容 <b>{{ syncPreview.overwrite - syncPreview.fillable }}</b> 个
        </p>
        <el-radio-group v-model="syncMode" style="margin-bottom: 10px">
          <el-radio value="fill">只填空单元格（默认，已填内容不动）</el-radio>
          <el-radio value="overwrite">覆盖全部（人工改过的也会被替换）</el-radio>
        </el-radio-group>
        <el-alert v-for="(note, index) in syncPreview.notes" :key="index" type="info"
                  :closable="false" :title="note" style="margin-bottom: 6px" />
        <el-table :data="syncPreview.sample" border size="small" max-height="320">
          <el-table-column prop="section" label="分区" width="110" />
          <el-table-column prop="row" label="行" width="60">
            <template #default="{ row }">{{ row.row ?? '字段' }}</template>
          </el-table-column>
          <el-table-column prop="label" label="单元格" width="150" />
          <el-table-column prop="value" label="工具数据值" min-width="240" show-overflow-tooltip />
          <el-table-column label="本次动作" width="110">
            <template #default="{ row }">
              <el-tag size="small" :type="row.willWrite ? 'success' : 'info'">
                {{ row.willWrite ? '写入' : syncMode === 'overwrite' ? '覆盖' : '跳过' }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
        <p class="muted" style="margin-top: 8px">
          仅展示前 {{ syncPreview.sample.length }} 个单元格。同步不会改变审批状态，提交与批准仍由人工完成。
        </p>
      </div>
      <template #footer>
        <el-button @click="syncDialog = false">取消</el-button>
        <el-button type="primary" :loading="syncing" @click="doSync">开始同步</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.deliverable-page {
  max-width: 1280px;
  margin: 0 auto;
}

.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.head-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.title {
  font-size: 16px;
  font-weight: 600;
}

.head-actions {
  display: flex;
  gap: 8px;
}

.action-bar {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
  padding: 10px 14px;
  margin-bottom: 12px;
  background: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 6px;
  position: sticky;
  top: 0;
  z-index: 5;
}

.bar-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.bar-label {
  font-size: 12px;
  color: #606266;
  white-space: nowrap;
}

.bar-spacer {
  flex: 1;
}

.miss-list {
  margin: 0;
  padding-left: 18px;
  font-size: 12px;
  line-height: 1.8;
  max-height: 260px;
  overflow-y: auto;
}

.summary-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
}

.audit-line {
  display: flex;
  gap: 24px;
  margin-top: 10px;
  font-size: 12px;
}

@media print {
  .page-head,
  .action-bar,
  .summary-row,
  .audit-line {
    display: none;
  }
}
</style>
