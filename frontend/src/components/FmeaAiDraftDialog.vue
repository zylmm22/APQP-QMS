<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  fmeaAiApi,
  type FmeaAiCandidate,
  type FmeaAiCharacteristic,
  type FmeaAiConfirmResult,
  type FmeaAiDraft,
  type FmeaAiMode,
  type FmeaAiType,
} from '@/api/fmea'

interface StructureOption {
  id: string
  name: string
  nodeType: string
  depth: number
}

interface CandidateDraft extends FmeaAiCandidate {
  selected: boolean
  apVersion: number
}

const props = defineProps<{
  modelValue: boolean
  projectId: string
  type: FmeaAiType
  structures: StructureOption[]
  initialStructureId?: string | null
  initialFailureMode?: string | null
  aiConfigured: boolean
  provider: 'OPENAI_COMPATIBLE' | 'OLLAMA'
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: [result: FmeaAiConfirmResult]
}>()

const mode = ref<FmeaAiMode>('FULL')
const structureId = ref('')
const failureMode = ref('')
const knownSeverity = ref<number | null>(null)
const busy = ref(false)
const candidates = ref<CandidateDraft[]>([])
const warnings = ref<string[]>([])
const modelName = ref('')
let requestId = 0

const providerLabel = computed(() => props.provider === 'OLLAMA' ? '本地 Ollama' : '云端兼容服务')
const selectedCount = computed(() => candidates.value.filter((item) => item.selected).length)
const allSelected = computed(() =>
  candidates.value.length > 0 && candidates.value.every((item) => item.selected))
const currentStructure = computed(() =>
  props.structures.find((item) => item.id === structureId.value) ?? null)

watch(() => props.modelValue, (open) => {
  if (!open) return
  requestId += 1
  mode.value = props.initialFailureMode ? 'CAUSES' : 'FULL'
  structureId.value = props.initialStructureId
    ?? props.structures[0]?.id
    ?? ''
  failureMode.value = props.initialFailureMode ?? ''
  knownSeverity.value = null
  candidates.value = []
  warnings.value = []
  modelName.value = ''
})

watch([() => props.projectId, () => props.type], () => {
  if (!props.modelValue) return
  requestId += 1
  busy.value = false
  candidates.value = []
  warnings.value = []
  modelName.value = ''
})

watch([structureId, mode], () => {
  candidates.value = []
  warnings.value = []
  modelName.value = ''
})

function close() {
  if (busy.value) return
  emit('update:modelValue', false)
}

function draftFrom(candidate: FmeaAiCandidate): CandidateDraft {
  return {
    ...candidate,
    characteristics: candidate.characteristics.map((item) => ({ ...item })),
    selected: true,
    apVersion: 0,
  }
}

async function generate() {
  if (!props.projectId || !structureId.value || busy.value) return
  if (mode.value === 'CAUSES' && !failureMode.value.trim()) {
    ElMessage.warning('请输入当前失效模式')
    return
  }
  const currentRequest = ++requestId
  busy.value = true
  try {
    const result: FmeaAiDraft = mode.value === 'FULL'
      ? await fmeaAiApi.analyze(props.projectId, props.type, structureId.value)
      : await fmeaAiApi.inferCauses(props.projectId, props.type, {
        structureId: structureId.value,
        failureMode: failureMode.value.trim(),
        severity: knownSeverity.value,
      })
    if (currentRequest !== requestId || !props.modelValue) return
    candidates.value = result.candidates.map(draftFrom)
    warnings.value = result.warnings ?? []
    modelName.value = result.model
  } catch {
    // 请求层已显示具体错误；保留本次输入和已有草稿。
  } finally {
    if (currentRequest === requestId) busy.value = false
  }
}

async function recalcAp(candidate: CandidateDraft) {
  const version = ++candidate.apVersion
  if (!candidate.severity || !candidate.occurrence || !candidate.detection) {
    candidate.actionPriority = null
    return
  }
  try {
    const ap = await fmeaAiApi.resolveAp(
      candidate.severity, candidate.occurrence, candidate.detection)
    if (version === candidate.apVersion) candidate.actionPriority = ap
  } catch {
    if (version === candidate.apVersion) candidate.actionPriority = null
  }
}

function toggleAll() {
  const selected = !allSelected.value
  candidates.value.forEach((item) => { item.selected = selected })
}

function addCharacteristic(candidate: CandidateDraft) {
  candidate.characteristics.push({
    code: null,
    charName: '',
    category: props.type === 'PFMEA' ? '过程特性' : '产品特性',
    technicalRequirement: '',
    isSpecial: false,
    specialSymbol: null,
  })
}

function removeCharacteristic(candidate: CandidateDraft, index: number | string) {
  candidate.characteristics.splice(Number(index), 1)
}

function characteristicSummary(candidate: CandidateDraft): string {
  return candidate.characteristics
    .map((item) => `${item.code ? `[${item.code}] ` : ''}${item.charName.trim()}`
      + `${item.isSpecial ? ` ${item.specialSymbol || 'CC/SC'}` : ''}`)
    .filter(Boolean)
    .join('；')
}

function normalizedPayload(candidate: CandidateDraft): FmeaAiCandidate {
  const characteristics: FmeaAiCharacteristic[] = candidate.characteristics
    .filter((item) => item.charName.trim())
    .map((item) => ({
      ...item,
      code: item.code?.trim() || null,
      charName: item.charName.trim(),
      technicalRequirement: item.technicalRequirement?.trim() || null,
      category: item.category?.trim() || null,
      specialSymbol: item.isSpecial ? item.specialSymbol?.trim() || 'CC/SC' : null,
    }))
  return {
    ...candidate,
    functionDesc: candidate.functionDesc.trim(),
    functionCategory: candidate.functionCategory?.trim() || null,
    requirement: candidate.requirement?.trim() || null,
    characteristics,
    effectDescription: candidate.effectDescription.trim(),
    failureMode: candidate.failureMode.trim(),
    causeCategory: causeCategory(candidate.causeType) ?? candidate.causeCategory,
    causeDescription: candidate.causeDescription.trim(),
    preventionControls: candidate.preventionControls.trim(),
    detectionControls: candidate.detectionControls.trim(),
    suggestedOptimization: candidate.suggestedOptimization.trim(),
    rationale: candidate.rationale.trim(),
  }
}

function causeCategory(type: string | null): string | null {
  return {
    MAN: '人',
    MACHINE: '机',
    MATERIAL: '料',
    METHOD: '法',
    ENVIRONMENT: '环',
  }[type ?? ''] ?? null
}

function syncCauseCategory(candidate: CandidateDraft) {
  candidate.causeCategory = causeCategory(candidate.causeType)
}

function syncWorkElementCategory(candidate: CandidateDraft) {
  candidate.causeType = candidate.workElementCategory
  candidate.causeCategory = causeCategory(candidate.causeType)
}

async function save() {
  if (busy.value) return
  const selected = candidates.value.filter((item) => item.selected)
  if (!selected.length) {
    ElMessage.warning('请至少勾选一条候选')
    return
  }
  for (const item of selected) {
    if (props.type === 'PFMEA' && currentStructure.value?.nodeType !== '工作要素'
        && !item.workElementName?.trim()) {
      ElMessage.warning('每条候选都必须填写结构 3 工作要素')
      return
    }
    if (!item.failureMode.trim() || !item.causeDescription.trim()) {
      ElMessage.warning('每条候选都必须填写失效模式 FM 和失效原因 FC')
      return
    }
    if (!item.severity || !item.occurrence || !item.detection) {
      ElMessage.warning('请为每条选中候选填写 S/O/D')
      return
    }
  }
  busy.value = true
  try {
    const result = await fmeaAiApi.confirm(
      props.projectId, props.type, selected.map(normalizedPayload),
    )
    emit('saved', result)
    emit('update:modelValue', false)
    ElMessage.success(
      `已写入 ${result.workElementsCreated} 个结构 3、${result.rowsCreated} 条分析行、`
        + `${result.characteristicsCreated} 条特性`
        + `${result.actionsCreated ? `、${result.actionsCreated} 条措施` : ''}`,
    )
  } catch {
    // 请求层显示失败原因；保留草稿供工程师继续修改。
  } finally {
    busy.value = false
  }
}

const causeTypeOptions = [
  { label: '人 MAN', value: 'MAN' },
  { label: '机 MACHINE', value: 'MACHINE' },
  { label: '料 MATERIAL', value: 'MATERIAL' },
  { label: '法 METHOD', value: 'METHOD' },
  { label: '环 ENVIRONMENT', value: 'ENVIRONMENT' },
]
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="AI 辅助推导（确认后才写入）"
    width="min(1360px, 98vw)"
    top="3vh"
    append-to-body
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert
      type="warning"
      :closable="false"
      show-icon
      :title="`当前内容会发送到${providerLabel}；生成结果只是草稿，AP 由服务端矩阵重算。`"
      style="margin-bottom: 12px"
    />
    <el-alert
      v-if="!aiConfigured"
      type="error"
      :closable="false"
      title="AI 未配置，请到“系统管理 → AI 配置”启用模型"
      style="margin-bottom: 12px"
    />

    <div class="ai-toolbar">
      <el-select v-model="structureId" placeholder="选择结构节点" style="width: 330px; max-width: 100%">
        <el-option
          v-for="item in structures"
          :key="item.id"
          :label="`${'　'.repeat(item.depth)}${item.nodeType} ${item.name}`"
          :value="item.id"
        />
      </el-select>
      <el-radio-group v-model="mode">
        <el-radio-button value="FULL">完整推导</el-radio-button>
        <el-radio-button value="CAUSES">原因推导</el-radio-button>
      </el-radio-group>
      <template v-if="mode === 'CAUSES'">
        <el-input v-model="failureMode" placeholder="当前失效模式 FM" style="width: 260px" />
        <el-input-number
          v-model="knownSeverity"
          :min="1"
          :max="10"
          controls-position="right"
          placeholder="S"
          style="width: 100px"
        />
      </template>
      <el-button
        type="primary"
        :loading="busy"
        :disabled="!aiConfigured || !structureId"
        @click="generate"
      >
        {{ candidates.length ? '重新生成' : '生成候选' }}
      </el-button>
      <span class="ai-model">
        {{ currentStructure ? `${currentStructure.nodeType} ${currentStructure.name}` : '—' }}
        · {{ modelName || '尚未生成' }}
      </span>
    </div>

    <el-alert
      v-for="(warning, index) in warnings"
      :key="index"
      type="warning"
      :closable="false"
      :title="warning"
      style="margin-bottom: 6px"
    />

    <div v-if="candidates.length" class="draft-actions">
      <el-button link type="primary" @click="toggleAll">
        {{ allSelected ? '取消全选' : '全选' }}
      </el-button>
      <span>已选 {{ selectedCount }} / {{ candidates.length }}</span>
    </div>

    <el-table
      v-if="candidates.length"
      :data="candidates"
      border
      size="small"
      max-height="560"
    >
      <el-table-column type="expand" width="42">
        <template #default="{ row }">
          <div class="draft-detail">
            <section class="draft-section">
              <h4>结构 3、功能 2 与功能 3</h4>
              <div class="detail-grid two-column">
                <el-form-item label="结构 3 工作要素">
                  <el-input v-model="row.workElementName" />
                </el-form-item>
                <el-form-item label="4M 分类">
                  <el-select v-model="row.workElementCategory"
                             @change="syncWorkElementCategory(row)">
                    <el-option
                      v-for="item in causeTypeOptions"
                      :key="item.value"
                      :label="item.label"
                      :value="item.value"
                    />
                  </el-select>
                </el-form-item>
                <el-form-item label="功能 2 过程步骤" class="span-two">
                  <el-input v-model="row.processStepFunction" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
                <el-form-item label="功能 3 工作要素">
                  <el-input v-model="row.functionDesc" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
                <el-form-item label="功能分类">
                  <el-input v-model="row.functionCategory" />
                </el-form-item>
                <el-form-item label="可测量要求" class="span-two">
                  <el-input v-model="row.requirement" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
              </div>
              <div class="characteristic-list">
                <div v-for="(characteristic, index) in row.characteristics" :key="index"
                     class="characteristic-row">
                  <el-input v-model="characteristic.code" placeholder="特性编号" />
                  <el-input v-model="characteristic.charName" placeholder="特性名称" />
                  <el-input v-model="characteristic.category" placeholder="产品/过程特性" />
                  <el-input v-model="characteristic.technicalRequirement" placeholder="目标值/公差" />
                  <el-checkbox v-model="characteristic.isSpecial">特殊特性</el-checkbox>
                  <el-input v-if="characteristic.isSpecial"
                            v-model="characteristic.specialSymbol" placeholder="CC/SC" />
                  <el-button link type="danger" @click="removeCharacteristic(row, index)">移除</el-button>
                </div>
                <el-button link type="primary" @click="addCharacteristic(row)">增加特性</el-button>
              </div>
            </section>

            <section class="draft-section">
              <h4>失效影响</h4>
              <div class="detail-grid two-column">
                <el-form-item label="影响层级">
                  <el-select v-model="row.effectLevel">
                    <el-option label="本工位/下工步" value="LINE" />
                    <el-option label="下游工厂/客户工厂" value="PLANT" />
                    <el-option label="终端用户" value="USER" />
                  </el-select>
                </el-form-item>
                <el-form-item label="严重度 S">
                  <el-input-number v-model="row.severity" :min="1" :max="10" controls-position="right" />
                </el-form-item>
                <el-form-item label="影响描述" class="span-two">
                  <el-input v-model="row.effectDescription" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
              </div>
            </section>

            <section class="draft-section">
              <h4>失效原因与控制</h4>
              <div class="detail-grid two-column">
                <el-form-item label="4M1E 分类">
                  <el-select v-model="row.causeType" clearable @change="syncCauseCategory(row)">
                    <el-option
                      v-for="item in causeTypeOptions"
                      :key="item.value"
                      :label="item.label"
                      :value="item.value"
                    />
                  </el-select>
                </el-form-item>
                <el-form-item label="频度 O">
                  <el-input-number v-model="row.occurrence" :min="1" :max="10" controls-position="right" />
                </el-form-item>
                <el-form-item label="失效原因 FC" class="span-two">
                  <el-input v-model="row.causeDescription" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
                <el-form-item label="预防控制建议 PC">
                  <el-input v-model="row.preventionControls" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
                <el-form-item label="探测控制建议 DC">
                  <el-input v-model="row.detectionControls" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
                <el-form-item label="探测度 D">
                  <el-input-number v-model="row.detection" :min="1" :max="10" controls-position="right" />
                </el-form-item>
                <el-form-item label="措施类型">
                  <el-select v-model="row.actionType">
                    <el-option label="预防" value="预防" />
                    <el-option label="探测" value="探测" />
                  </el-select>
                </el-form-item>
                <el-form-item label="优化措施" class="span-two">
                  <el-input v-model="row.suggestedOptimization" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
                <el-form-item label="推荐依据" class="span-two">
                  <el-input v-model="row.rationale" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
                </el-form-item>
              </div>
            </section>
          </div>
        </template>
      </el-table-column>
      <el-table-column width="46" align="center">
        <template #default="{ row }">
          <el-checkbox v-model="row.selected" />
        </template>
      </el-table-column>
      <el-table-column label="结构 3 工作要素" min-width="160">
        <template #default="{ row }">
          <span class="table-text">{{ row.workElementName || '—' }}</span>
          <el-tag v-if="row.workElementCategory" size="small" effect="plain">
            {{ row.workElementCategory }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="功能 3" min-width="180">
        <template #default="{ row }">
          <el-input v-model="row.functionDesc" type="textarea" :autosize="{ minRows: 1, maxRows: 3 }" />
        </template>
      </el-table-column>
      <el-table-column label="特性" min-width="160">
        <template #default="{ row }">
          <span class="table-text">{{ characteristicSummary(row) || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="影响 FE" min-width="180">
        <template #default="{ row }">
          <el-input v-model="row.effectDescription" type="textarea" :autosize="{ minRows: 1, maxRows: 3 }" />
          <el-tag size="small" effect="plain">{{ row.effectLevel }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="失效模式 FM" min-width="150">
        <template #default="{ row }">
          <el-input v-model="row.failureMode" type="textarea" :autosize="{ minRows: 1, maxRows: 3 }" />
        </template>
      </el-table-column>
      <el-table-column label="失效原因 FC" min-width="170">
        <template #default="{ row }">
          <el-input v-model="row.causeDescription" type="textarea" :autosize="{ minRows: 1, maxRows: 3 }" />
          <el-tag v-if="row.causeCategory" size="small" effect="plain">{{ row.causeCategory }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="S" width="78">
        <template #default="{ row }">
          <el-input-number v-model="row.severity" :min="1" :max="10" size="small"
                           controls-position="right" style="width: 100%" @change="recalcAp(row)" />
        </template>
      </el-table-column>
      <el-table-column label="O" width="78">
        <template #default="{ row }">
          <el-input-number v-model="row.occurrence" :min="1" :max="10" size="small"
                           controls-position="right" style="width: 100%" @change="recalcAp(row)" />
        </template>
      </el-table-column>
      <el-table-column label="D" width="78">
        <template #default="{ row }">
          <el-input-number v-model="row.detection" :min="1" :max="10" size="small"
                           controls-position="right" style="width: 100%" @change="recalcAp(row)" />
        </template>
      </el-table-column>
      <el-table-column label="AP" width="66" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.actionPriority" size="small" effect="plain">
            {{ row.actionPriority }}
          </el-tag>
          <span v-else class="muted">待算</span>
        </template>
      </el-table-column>
    </el-table>

    <el-empty
      v-else-if="!busy && aiConfigured"
      :image-size="68"
      description="尚未生成候选"
    />

    <template #footer>
      <el-button :disabled="busy" @click="close">取消</el-button>
      <el-button
        type="primary"
        :loading="busy"
        :disabled="!selectedCount"
        @click="save"
      >
        采纳选中（{{ selectedCount }}）
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped lang="scss">
.ai-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}

.ai-model {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-xs);
}

.draft-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  margin: var(--space-2) 0;
  color: var(--color-text-tertiary);
  font-size: var(--font-size-xs);
}

.draft-detail {
  padding: var(--space-3) var(--space-5) var(--space-5);
  background: var(--color-bg-subtle);
}

.draft-section {
  padding: var(--space-3) 0 var(--space-4);
  border-bottom: 1px solid var(--color-border-subtle);

  &:last-child {
    border-bottom: 0;
  }

  h4 {
    margin: 0 0 var(--space-3);
    color: var(--color-text-primary);
    font-size: var(--font-size-sm);
  }
}

.detail-grid {
  display: grid;
  gap: var(--space-3) var(--space-4);

  &.two-column {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .span-two {
    grid-column: 1 / -1;
  }
}

.characteristic-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin-top: var(--space-3);
}

.characteristic-row {
  display: grid;
  grid-template-columns: 0.7fr 1.2fr 0.8fr 1.2fr auto 0.7fr auto;
  align-items: center;
  gap: var(--space-2);
}

.table-text {
  color: var(--color-text-secondary);
  white-space: normal;
}

@media (max-width: 900px) {
  .detail-grid.two-column,
  .characteristic-row {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
