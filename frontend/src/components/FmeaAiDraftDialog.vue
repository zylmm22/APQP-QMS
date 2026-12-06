<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  fmeaAiApi,
  type FmeaAiCandidate,
  type FmeaAiCharacteristic,
  type FmeaAiCharacteristicRow,
  type FmeaAiFailureRow,
  type FmeaAiFunctionRef,
  type FmeaAiFunctionRow,
  type FmeaAiType,
} from '@/api/fmea'
import FmeaAiFunctionTable from './FmeaAiFunctionTable.vue'
import FmeaAiCharacteristicTable from './FmeaAiCharacteristicTable.vue'
import FmeaAiFailureTable from './FmeaAiFailureTable.vue'

interface StructureOption {
  id: string
  name: string
  nodeType: string
  depth: number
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
  saved: []
}>()

/** LAYERS：功能 → 特性 → 失效链；CAUSES：对已有失效模式推导原因。 */
const wizardMode = ref<'LAYERS' | 'CAUSES'>('LAYERS')
const step = ref(0)
const structureId = ref('')
const failureMode = ref('')
const knownSeverity = ref<number | null>(null)
const functions = ref<FmeaAiFunctionRow[]>([])
const characteristics = ref<FmeaAiCharacteristicRow[]>([])
const failures = ref<FmeaAiFailureRow[]>([])
const warnings = ref<string[]>([])
const modelName = ref('')
const busyLayer = ref<'functions' | 'characteristics' | 'failures' | null>(null)
const saving = ref(false)
let requestId = 0

const busy = computed(() => busyLayer.value !== null || saving.value)
const providerLabel = computed(() =>
  props.provider === 'OLLAMA' ? '本地 Ollama' : '云端兼容服务')
const currentStructure = computed(() =>
  props.structures.find((item) => item.id === structureId.value) ?? null)
const selectedFunctions = computed(() => functions.value.filter((item) => item.selected))
const selectedCharacteristics = computed(() =>
  characteristics.value.filter((item) => item.selected
    && selectedFunctions.value.some((fn) => fn.key === item.functionKey)))
const selectedFailures = computed(() => failures.value.filter((item) => item.selected))

watch(() => props.modelValue, (open) => {
  if (!open) return
  requestId += 1
  wizardMode.value = props.initialFailureMode ? 'CAUSES' : 'LAYERS'
  structureId.value = props.initialStructureId ?? props.structures[0]?.id ?? ''
  failureMode.value = props.initialFailureMode ?? ''
  knownSeverity.value = null
  resetDraft()
})

watch([structureId, wizardMode], () => {
  requestId += 1
  resetDraft()
})

watch([() => props.projectId, () => props.type], () => {
  if (!props.modelValue) return
  requestId += 1
  busyLayer.value = null
  resetDraft()
})

function resetDraft() {
  step.value = 0
  functions.value = []
  characteristics.value = []
  failures.value = []
  warnings.value = []
  modelName.value = ''
}

function close() {
  if (busy.value) return
  emit('update:modelValue', false)
}

function functionRef(item: FmeaAiFunctionRow): FmeaAiFunctionRef {
  return {
    functionDesc: item.functionDesc.trim(),
    functionCategory: item.functionCategory?.trim() || null,
    requirement: item.requirement?.trim() || null,
  }
}

function functionDescOf(item: FmeaAiCharacteristicRow): string {
  return functions.value.find((fn) => fn.key === item.functionKey)?.functionDesc.trim() ?? ''
}

function toCharacteristic(item: FmeaAiCharacteristicRow | FmeaAiCharacteristic): FmeaAiCharacteristic {
  const special = Boolean(item.isSpecial)
  return {
    code: item.code?.trim() || null,
    charName: item.charName.trim(),
    category: item.category?.trim() || null,
    technicalRequirement: item.technicalRequirement?.trim() || null,
    isSpecial: special,
    specialSymbol: special ? (item.specialSymbol?.trim() || 'CC/SC') : null,
  }
}

async function generateFunctions() {
  if (!props.projectId || !structureId.value || busy.value) return
  const token = ++requestId
  busyLayer.value = 'functions'
  try {
    const result = await fmeaAiApi.inferFunctions(props.projectId, props.type, structureId.value)
    if (token !== requestId || !props.modelValue) return
    functions.value = result.functions.map((item, index) => ({
      ...item,
      key: `fn-${index}`,
      selected: true,
    }))
    characteristics.value = []
    failures.value = []
    warnings.value = result.warnings ?? []
    modelName.value = result.model
  } catch {
    // 请求层已提示失败原因，保留已有草稿
  } finally {
    if (token === requestId) busyLayer.value = null
  }
}

async function generateCharacteristics() {
  if (!props.projectId || !structureId.value || busy.value) return
  if (!selectedFunctions.value.length) {
    ElMessage.warning('请先勾选至少一个功能')
    return
  }
  const token = ++requestId
  busyLayer.value = 'characteristics'
  try {
    const result = await fmeaAiApi.inferCharacteristics(props.projectId, props.type,
      structureId.value, selectedFunctions.value.map(functionRef))
    if (token !== requestId || !props.modelValue) return
    const keyByDesc = new Map(selectedFunctions.value.map((item) => [item.functionDesc.trim(), item.key]))
    characteristics.value = result.characteristics.map((item, index) => ({
      ...item,
      key: `ch-${index}`,
      functionKey: keyByDesc.get(item.functionDesc.trim()) ?? selectedFunctions.value[0].key,
      selected: true,
    }))
    failures.value = []
    warnings.value = result.warnings ?? []
    modelName.value = result.model
  } catch {
    // 请求层已提示
  } finally {
    if (token === requestId) busyLayer.value = null
  }
}

async function generateFailures() {
  if (!props.projectId || !structureId.value || busy.value) return
  if (!selectedFunctions.value.length) {
    ElMessage.warning('请先勾选至少一个功能')
    return
  }
  const token = ++requestId
  busyLayer.value = 'failures'
  try {
    const result = await fmeaAiApi.inferFailures(props.projectId, props.type, structureId.value,
      selectedFunctions.value.map(functionRef),
      selectedCharacteristics.value.map((item) => ({
        functionDesc: functionDescOf(item),
        characteristic: toCharacteristic(item),
      })))
    if (token !== requestId || !props.modelValue) return
    failures.value = result.candidates.map((item, index) => ({
      ...item,
      key: `fm-${index}`,
      selected: true,
      apVersion: 0,
    }))
    warnings.value = result.warnings ?? []
    modelName.value = result.model
  } catch {
    // 请求层已提示
  } finally {
    if (token === requestId) busyLayer.value = null
  }
}

async function generateCauses() {
  if (!props.projectId || !structureId.value || busy.value) return
  if (!failureMode.value.trim()) {
    ElMessage.warning('请输入当前失效模式')
    return
  }
  const token = ++requestId
  busyLayer.value = 'failures'
  try {
    const result = await fmeaAiApi.inferCauses(props.projectId, props.type, {
      structureId: structureId.value,
      failureMode: failureMode.value.trim(),
      severity: knownSeverity.value,
    })
    if (token !== requestId || !props.modelValue) return
    failures.value = result.candidates.map((item, index) => ({
      ...item,
      key: `fm-${index}`,
      selected: true,
      apVersion: 0,
    }))
    warnings.value = result.warnings ?? []
    modelName.value = result.model
  } catch {
    // 请求层已提示
  } finally {
    if (token === requestId) busyLayer.value = null
  }
}

async function recalcAp(row: FmeaAiFailureRow) {
  const version = ++row.apVersion
  if (!row.severity || !row.occurrence || !row.detection) {
    row.actionPriority = null
    return
  }
  try {
    const ap = await fmeaAiApi.resolveAp(row.severity, row.occurrence, row.detection)
    if (version === row.apVersion) row.actionPriority = ap
  } catch {
    if (version === row.apVersion) row.actionPriority = null
  }
}

function toggleFunctions() {
  const select = !selectedFunctions.value.length
  functions.value.forEach((item) => { item.selected = select })
}

function toggleCharacteristics() {
  const select = !selectedCharacteristics.value.length
  characteristics.value.forEach((item) => { item.selected = select })
}

function nextStep() {
  if (step.value === 0 && !selectedFunctions.value.length) {
    ElMessage.warning('请至少勾选一个功能')
    return
  }
  step.value = Math.min(2, step.value + 1)
}

function prevStep() {
  step.value = Math.max(0, step.value - 1)
}

async function saveProfile() {
  if (busy.value) return
  const fn = selectedFunctions.value[0]
  if (!fn) {
    ElMessage.warning('请先勾选一个功能')
    return
  }
  saving.value = true
  try {
    const result = await fmeaAiApi.applyProfile(props.projectId, props.type, {
      structureId: structureId.value,
      functionDesc: fn.functionDesc.trim() || null,
      functionCategory: fn.functionCategory?.trim() || null,
      requirement: fn.requirement?.trim() || null,
      characteristics: selectedCharacteristics.value.map(toCharacteristic),
    })
    emit('saved')
    ElMessage.success(`已保存功能/特性：新增 ${result.characteristicsCreated} 条特性`
      + (result.characteristicsSkipped ? `，跳过 ${result.characteristicsSkipped} 条重复` : ''))
  } catch {
    // 请求层已提示
  } finally {
    saving.value = false
  }
}

function toCandidate(row: FmeaAiFailureRow): FmeaAiCandidate {
  const fn = functions.value.find((item) =>
    item.functionDesc.trim() === (row.functionDesc ?? '').trim())
  const characteristicsForRow = selectedCharacteristics.value
    .filter((item) => functionDescOf(item) === (fn?.functionDesc ?? row.functionDesc ?? ''))
    .map(toCharacteristic)
  return {
    structureId: structureId.value,
    workElementName: null,
    workElementCategory: null,
    processStepFunction: props.type === 'PFMEA'
      ? (fn?.functionDesc ?? row.functionDesc) : null,
    functionDesc: fn?.functionDesc ?? row.functionDesc,
    functionCategory: fn?.functionCategory ?? row.functionCategory,
    requirement: fn?.requirement ?? row.requirement,
    characteristics: characteristicsForRow.length
      ? characteristicsForRow : (row.characteristics ?? []),
    effectLevel: row.effectLevel,
    impactScope: row.impactScope,
    effectDescription: row.effectDescription.trim(),
    severity: row.severity,
    failureMode: row.failureMode.trim(),
    causeType: row.causeType,
    causeCategory: row.causeCategory,
    causeDescription: row.causeDescription.trim(),
    preventionControls: row.preventionControls.trim(),
    occurrence: row.occurrence,
    detectionControls: row.detectionControls.trim(),
    detection: row.detection,
    actionPriority: row.actionPriority,
    suggestedOptimization: row.suggestedOptimization.trim(),
    actionType: row.actionType,
    rationale: row.rationale.trim(),
  }
}

async function saveFailures() {
  if (busy.value) return
  const selected = selectedFailures.value
  if (!selected.length) {
    ElMessage.warning('请至少勾选一条候选')
    return
  }
  for (const item of selected) {
    if (!item.failureMode.trim() || !item.causeDescription.trim()) {
      ElMessage.warning('每条候选都必须填写失效模式 FM 和失效原因 FC')
      return
    }
    if (!item.severity || !item.occurrence || !item.detection) {
      ElMessage.warning('请为每条选中候选填写 S/O/D')
      return
    }
  }
  saving.value = true
  try {
    const result = await fmeaAiApi.confirm(props.projectId, props.type,
      selected.map(toCandidate))
    emit('saved')
    emit('update:modelValue', false)
    ElMessage.success(`已写入 ${result.rowsCreated} 条分析行、${result.characteristicsCreated} 条特性`
      + (result.rowsSkipped ? `，跳过 ${result.rowsSkipped} 条重复` : ''))
    if (result.functionCollapsed) {
      ElMessage.warning('同一节点只能保存第一条功能，其余功能仅用于推导')
    }
  } catch {
    // 请求层已提示
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="wizardMode === 'LAYERS' ? 'AI 分层推导（确认后才写入）' : 'AI 原因推导（确认后才写入）'"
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
      <template v-if="wizardMode === 'CAUSES'">
        <el-input v-model="failureMode" placeholder="当前失效模式 FM" style="width: 260px" />
        <el-input-number
          v-model="knownSeverity"
          :min="1"
          :max="10"
          controls-position="right"
          placeholder="S"
          style="width: 100px"
        />
        <el-button type="primary" :loading="busyLayer === 'failures'"
                   :disabled="!aiConfigured || !structureId || busy" @click="generateCauses">
          {{ failures.length ? '重新生成' : '生成原因候选' }}
        </el-button>
      </template>
      <span class="ai-model">
        {{ currentStructure ? `${currentStructure.nodeType} ${currentStructure.name}` : '—' }}
        · {{ modelName || '尚未生成' }}
      </span>
    </div>

    <template v-if="wizardMode === 'LAYERS'">
      <el-steps :active="step" finish-status="success" simple style="margin-bottom: 12px">
        <el-step title="功能" :description="`已选 ${selectedFunctions.length} 条`" />
        <el-step title="特性" :description="`已选 ${selectedCharacteristics.length} 条`" />
        <el-step title="失效链" :description="`已选 ${selectedFailures.length} 条`" />
      </el-steps>

      <div v-if="step === 0" class="layer-toolbar">
        <el-button type="primary" :loading="busyLayer === 'functions'"
                   :disabled="!aiConfigured || !structureId || busy" @click="generateFunctions">
          {{ functions.length ? '重新生成功能' : '生成功能候选' }}
        </el-button>
        <el-button v-if="functions.length" link type="primary" @click="toggleFunctions">
          {{ selectedFunctions.length ? '取消全选' : '全选' }}
        </el-button>
        <span class="layer-hint">
          当前节点只能保存一个功能，多选仅用于生成特性/失效链，采纳时取第一条。
        </span>
      </div>

      <div v-else-if="step === 1" class="layer-toolbar">
        <el-button type="primary" :loading="busyLayer === 'characteristics'"
                   :disabled="!aiConfigured || !structureId || busy" @click="generateCharacteristics">
          {{ characteristics.length ? '重新生成特性' : '生成特性候选' }}
        </el-button>
        <el-button v-if="characteristics.length" link type="primary" @click="toggleCharacteristics">
          {{ selectedCharacteristics.length ? '取消全选' : '全选' }}
        </el-button>
        <span class="layer-hint">
          特性归属于上面勾选的功能；可不选特性直接进入失效链。
        </span>
      </div>

      <div v-else class="layer-toolbar">
        <el-button type="primary" :loading="busyLayer === 'failures'"
                   :disabled="!aiConfigured || !structureId || busy" @click="generateFailures">
          {{ failures.length ? '重新生成失效链' : '生成失效链' }}
        </el-button>
        <span class="layer-hint">
          失效链会直接挂到当前工序节点，AP 由服务端矩阵重算。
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

      <FmeaAiFunctionTable v-if="step === 0 && functions.length" :rows="functions" :disabled="busy" />
      <FmeaAiCharacteristicTable v-else-if="step === 1 && characteristics.length"
                                 :rows="characteristics" :disabled="busy" />
      <FmeaAiFailureTable v-else-if="step === 2 && failures.length" :rows="failures"
                          :disabled="busy" @recalc="recalcAp" />
      <el-empty v-else :image-size="68" description="尚未生成候选" />
    </template>

    <template v-else>
      <el-alert
        v-for="(warning, index) in warnings"
        :key="index"
        type="warning"
        :closable="false"
        :title="warning"
        style="margin-bottom: 6px"
      />
      <FmeaAiFailureTable v-if="failures.length" :rows="failures" :disabled="busy" @recalc="recalcAp" />
      <el-empty v-else-if="!busy" :image-size="68" description="尚未生成原因候选" />
    </template>

    <template #footer>
      <el-button :disabled="busy" @click="close">取消</el-button>
      <template v-if="wizardMode === 'LAYERS'">
        <el-button v-if="step > 0" :disabled="busy" @click="prevStep">上一步</el-button>
        <el-button v-if="step === 1" :disabled="busy || !selectedFunctions.length"
                   @click="saveProfile">
          只保存功能/特性
        </el-button>
        <el-button v-if="step < 2" type="primary" :disabled="busy || !selectedFunctions.length"
                   @click="nextStep">
          下一步
        </el-button>
        <el-button v-else type="primary" :loading="saving"
                   :disabled="!selectedFailures.length" @click="saveFailures">
          采纳选中（{{ selectedFailures.length }}）
        </el-button>
      </template>
      <el-button v-else type="primary" :loading="saving"
                 :disabled="!selectedFailures.length" @click="saveFailures">
        采纳选中（{{ selectedFailures.length }}）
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

.layer-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}

.layer-hint {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-xs);
}

.ai-model {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-xs);
}
</style>
