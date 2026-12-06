<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FmeaRow } from '@/api/quality'
import {
  fmeaAiApi,
  type FmeaAiCharacteristic,
  type FmeaAiCharacteristicRow,
  type FmeaAiFunctionRef,
  type FmeaAiFunctionRow,
  type FmeaAiNodeKind,
  type FmeaAiNodeRow,
  type FmeaAiStructureKind,
  type FmeaAiStructureRow,
  type FmeaAiType,
} from '@/api/fmea'
import FmeaAiFunctionTable from './FmeaAiFunctionTable.vue'
import FmeaAiCharacteristicTable from './FmeaAiCharacteristicTable.vue'
import FmeaAiNodeTable from './FmeaAiNodeTable.vue'
import FmeaAiStructureTable from './FmeaAiStructureTable.vue'

interface StructureOption {
  id: string
  name: string
  nodeType: string
  depth: number
  functionDesc?: string | null
  functionCategory?: string | null
  requirement?: string | null
}

type AiActionKey = FmeaAiStructureKind | 'function' | 'characteristic' | FmeaAiNodeKind

interface AiAction {
  key: AiActionKey
  label: string
  hint: string
}

const DFMEA_ACTIONS: AiAction[] = [
  { key: 'structureChild', label: 'AI 下级', hint: '分解下一级系统 / 零件' },
  { key: 'function', label: 'AI 功能', hint: '生成 4 条功能与要求' },
  { key: 'characteristic', label: 'AI 特性', hint: '生成 4 条产品特性' },
  { key: 'failureMode', label: 'AI 失效', hint: '生成 4 条失效模式' },
  { key: 'failureCause', label: 'AI 原因', hint: '生成 4 条失效原因' },
  { key: 'failureEffect', label: 'AI 后果', hint: '生成 4 条失效后果' },
  { key: 'preventionControl', label: 'AI 预防措施', hint: '生成 4 条预防控制' },
  { key: 'detectionControl', label: 'AI 探测措施', hint: '生成 4 条探测控制' },
]

const PFMEA_ACTIONS: AiAction[] = [
  { key: 'processStep', label: 'AI 工序', hint: '把过程项分解为 4 道工序' },
  { key: 'workElement', label: 'AI 要素', hint: '按 4M 分解 4 个工作要素' },
  { key: 'function', label: 'AI 功能', hint: '生成 4 条功能与要求' },
  { key: 'characteristic', label: 'AI 特性', hint: '生成 4 条过程特性' },
  { key: 'failureMode', label: 'AI 失效', hint: '生成 4 条失效模式' },
  { key: 'failureCause', label: 'AI 原因', hint: '生成 4 条失效原因' },
  { key: 'failureEffect', label: 'AI 后果', hint: '生成 4 条失效后果' },
  { key: 'preventionControl', label: 'AI 预防措施', hint: '生成 4 条预防控制' },
  { key: 'detectionControl', label: 'AI 探测措施', hint: '生成 4 条探测控制' },
]

const NODE_KINDS: FmeaAiNodeKind[] = [
  'failureMode', 'failureEffect', 'failureCause', 'preventionControl', 'detectionControl',
]
const STRUCTURE_KINDS: FmeaAiStructureKind[] = ['structureChild', 'processStep', 'workElement']

function isNodeKind(value: AiActionKey | null): value is FmeaAiNodeKind {
  return value !== null && (NODE_KINDS as string[]).includes(value)
}

function isStructureKind(value: AiActionKey | null): value is FmeaAiStructureKind {
  return value !== null && (STRUCTURE_KINDS as string[]).includes(value)
}

const props = withDefaults(defineProps<{
  modelValue: boolean
  projectId: string
  type: FmeaAiType
  structures: StructureOption[]
  rows?: FmeaRow[]
  initialStructureId?: string | null
  initialNodeKind?: string | null
  initialRowId?: string | null
  aiConfigured: boolean
  provider: 'OPENAI_COMPATIBLE' | 'OLLAMA'
}>(), {
  rows: () => [],
  initialStructureId: null,
  initialNodeKind: null,
  initialRowId: null,
})

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: []
}>()

const activeKey = ref<AiActionKey | null>(null)
const structureId = ref('')
const fmDesc = ref('')
const fcRowId = ref('')
const functions = ref<FmeaAiFunctionRow[]>([])
const characteristics = ref<FmeaAiCharacteristicRow[]>([])
const failureModes = ref<FmeaAiNodeRow[]>([])
const failureEffects = ref<FmeaAiNodeRow[]>([])
const failureCauses = ref<FmeaAiNodeRow[]>([])
const preventionControls = ref<FmeaAiNodeRow[]>([])
const detectionControls = ref<FmeaAiNodeRow[]>([])
const structureCandidates = ref<FmeaAiStructureRow[]>([])
const structureChildType = ref('')
const warnings = ref<string[]>([])
const modelName = ref('')
const busy = ref(false)
const saving = ref(false)
let requestId = 0

const busyAll = computed(() => busy.value || saving.value)
const providerLabel = computed(() =>
  props.provider === 'OLLAMA' ? '本地 Ollama' : '云端兼容服务')
const actions = computed(() => props.type === 'PFMEA' ? PFMEA_ACTIONS : DFMEA_ACTIONS)
const currentStructure = computed(() =>
  props.structures.find((item) => item.id === structureId.value) ?? null)
const currentAction = computed(() =>
  actions.value.find((item) => item.key === activeKey.value) ?? null)
const currentFunction = computed<FmeaAiFunctionRef | null>(() => {
  const structure = currentStructure.value
  if (!structure?.functionDesc) return null
  return {
    functionDesc: structure.functionDesc,
    functionCategory: structure.functionCategory ?? null,
    requirement: structure.requirement ?? null,
  }
})
const structureRows = computed(() =>
  props.rows.filter((row) => row.structureId === structureId.value))
const fmOptions = computed(() => {
  const seen = new Set<string>()
  return structureRows.value
    .map((row) => (row.fmDesc ?? '').trim())
    .filter((text) => {
      if (!text || seen.has(text)) return false
      seen.add(text)
      return true
    })
    .map((text) => ({ value: text, label: text }))
})
const fcOptions = computed(() => {
  const seen = new Set<string>()
  const options: Array<{ value: string; label: string }> = []
  structureRows.value.forEach((row) => {
    const text = (row.fcDesc ?? '').trim()
    if (!text || seen.has(text)) return
    seen.add(text)
    options.push({
      value: row.id,
      label: row.fmDesc ? `${row.fmDesc} → ${text}` : text,
    })
  })
  return options
})
const nodeRows = computed<Record<FmeaAiNodeKind, FmeaAiNodeRow[]>>(() => ({
  failureMode: failureModes.value,
  failureEffect: failureEffects.value,
  failureCause: failureCauses.value,
  preventionControl: preventionControls.value,
  detectionControl: detectionControls.value,
}))
const currentNodeRows = computed(() =>
  isNodeKind(activeKey.value) ? nodeRows.value[activeKey.value] : [])
const selectedCount = computed(() => {
  if (activeKey.value === 'function') {
    return functions.value.filter((item) => item.selected).length
  }
  if (activeKey.value === 'characteristic') {
    return characteristics.value.filter((item) => item.selected).length
  }
  if (isStructureKind(activeKey.value)) {
    return structureCandidates.value.filter((item) => item.selected).length
  }
  return currentNodeRows.value.filter((item) => item.selected).length
})

watch(() => props.modelValue, (open) => {
  if (!open) return
  requestId += 1
  busy.value = false
  activeKey.value = null
  resetCandidates()
  structureId.value = props.initialStructureId ?? props.structures[0]?.id ?? ''
  syncParentSelections()
})

watch(structureId, () => {
  requestId += 1
  busy.value = false
  resetCandidates()
  syncParentSelections()
})

watch(() => props.rows, () => {
  if (!props.modelValue) return
  syncParentSelections()
})

function syncParentSelections() {
  const row = props.initialRowId
    ? props.rows.find((item) => item.id === props.initialRowId) : null
  const fms = fmOptions.value.map((item) => item.value)
  if (!fms.includes(fmDesc.value)) {
    const fromRow = row?.fmDesc?.trim()
    fmDesc.value = fromRow && fms.includes(fromRow) ? fromRow : fms[0] ?? ''
  }
  const fcs = fcOptions.value.map((item) => item.value)
  if (!fcs.includes(fcRowId.value)) {
    fcRowId.value = row && fcs.includes(row.id) ? row.id : fcs[0] ?? ''
  }
}

function resetCandidates() {
  functions.value = []
  characteristics.value = []
  failureModes.value = []
  failureEffects.value = []
  failureCauses.value = []
  preventionControls.value = []
  detectionControls.value = []
  structureCandidates.value = []
  structureChildType.value = ''
  warnings.value = []
  modelName.value = ''
}

function setNodeRows(kind: FmeaAiNodeKind, rows: FmeaAiNodeRow[]) {
  if (kind === 'failureMode') failureModes.value = rows
  else if (kind === 'failureEffect') failureEffects.value = rows
  else if (kind === 'failureCause') failureCauses.value = rows
  else if (kind === 'preventionControl') preventionControls.value = rows
  else detectionControls.value = rows
}

function actionDisabled(action: AiAction): boolean {
  const nodeType = currentStructure.value?.nodeType ?? ''
  if (action.key === 'structureChild') {
    return props.type !== 'DFMEA' || !['系统', '子系统', '零件'].includes(nodeType)
  }
  if (action.key === 'processStep') {
    return props.type !== 'PFMEA' || nodeType !== '过程项'
  }
  if (action.key === 'workElement') {
    return props.type !== 'PFMEA' || nodeType !== '过程步骤'
  }
  if (action.key === 'characteristic') {
    return !currentFunction.value
  }
  if (action.key === 'failureCause' || action.key === 'failureEffect') {
    return !fmOptions.value.length
  }
  if (action.key === 'preventionControl' || action.key === 'detectionControl') {
    return !fcOptions.value.length
  }
  return false
}

function disabledReason(action: AiAction): string {
  if (action.key === 'structureChild') return '请选择 DFMEA 的系统 / 子系统 / 零件节点'
  if (action.key === 'processStep') return '请选择 PFMEA 的过程项节点'
  if (action.key === 'workElement') return '请选择 PFMEA 的过程步骤节点'
  if (action.key === 'characteristic') return '当前节点还没有功能，请先采纳 AI 功能'
  if (action.key === 'failureCause' || action.key === 'failureEffect') {
    return '当前节点还没有失效模式，请先生成失效'
  }
  return '当前节点还没有失效原因，请先生成原因'
}

function parentRowIdForNode(kind: FmeaAiNodeKind): string | null {
  if (kind === 'failureMode') return null
  if (kind === 'failureEffect' || kind === 'failureCause') {
    return structureRows.value.find((row) => (row.fmDesc ?? '').trim() === fmDesc.value)?.id ?? null
  }
  return fcRowId.value || null
}

function toCharacteristic(item: FmeaAiCharacteristicRow): FmeaAiCharacteristic {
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

function close() {
  if (busyAll.value) return
  emit('update:modelValue', false)
}

async function chooseAction(action: AiAction) {
  if (busyAll.value || actionDisabled(action)) return
  activeKey.value = action.key
  warnings.value = []
  await generate()
}

async function generate() {
  if (!props.projectId || !structureId.value || busyAll.value || !activeKey.value) return
  const key = activeKey.value
  if (key === 'characteristic' && !currentFunction.value) {
    ElMessage.warning('当前节点还没有功能，请先采纳 AI 功能')
    return
  }
  if ((key === 'failureEffect' || key === 'failureCause') && !fmDesc.value) {
    ElMessage.warning('请先选择失效模式，或先生成失效')
    return
  }
  if ((key === 'preventionControl' || key === 'detectionControl') && !fcRowId.value) {
    ElMessage.warning('请先选择失效原因，或先生成原因')
    return
  }
  const token = ++requestId
  busy.value = true
  try {
    if (key === 'function') {
      const result = await fmeaAiApi.inferFunctions(props.projectId, props.type, structureId.value)
      if (token !== requestId || !props.modelValue) return
      functions.value = result.functions.map((item, index) => ({
        ...item,
        key: `fn-${index}`,
        selected: true,
      }))
      warnings.value = result.warnings ?? []
      modelName.value = result.model
    } else if (key === 'characteristic') {
      const result = await fmeaAiApi.inferCharacteristics(props.projectId, props.type,
        structureId.value, [currentFunction.value as FmeaAiFunctionRef])
      if (token !== requestId || !props.modelValue) return
      characteristics.value = result.characteristics.map((item, index) => ({
        ...item,
        key: `ch-${index}`,
        functionKey: 'current',
        selected: true,
      }))
      warnings.value = result.warnings ?? []
      modelName.value = result.model
    } else if (isStructureKind(key)) {
      const result = await fmeaAiApi.inferStructures(props.projectId, props.type, {
        structureId: structureId.value,
        kind: key,
      })
      if (token !== requestId || !props.modelValue) return
      structureCandidates.value = result.candidates.map((item, index) => ({
        ...item,
        key: `${key}-${index}`,
        selected: true,
      }))
      structureChildType.value = result.childNodeType
      warnings.value = result.warnings ?? []
      modelName.value = result.model
    } else {
      const result = await fmeaAiApi.inferNodes(props.projectId, props.type, {
        structureId: structureId.value,
        sourceRowId: parentRowIdForNode(key),
        kind: key,
        failureMode: fmDesc.value || null,
      })
      if (token !== requestId || !props.modelValue) return
      setNodeRows(key, result.candidates.map((item, index) => ({
        ...item,
        key: `${key}-${index}`,
        selected: true,
      })))
      warnings.value = result.warnings ?? []
      modelName.value = result.model
    }
  } catch {
    // 请求层已提示失败原因，保留已有候选
  } finally {
    if (token === requestId) busy.value = false
  }
}

async function applySelection() {
  if (busyAll.value || !activeKey.value) return
  const key = activeKey.value
  if (key === 'function') {
    const fn = functions.value.find((item) => item.selected)
    if (!fn) {
      ElMessage.warning('请至少勾选一条功能候选')
      return
    }
    saving.value = true
    try {
      const result = await fmeaAiApi.applyProfile(props.projectId, props.type, {
        structureId: structureId.value,
        functionDesc: fn.functionDesc.trim() || null,
        functionCategory: fn.functionCategory?.trim() || null,
        requirement: fn.requirement?.trim() || null,
        characteristics: [],
      })
      emit('saved')
      functions.value = []
      ElMessage.success(result.functionApplied
        ? '功能已写入当前节点'
        : '当前节点已有功能，未覆盖；可修改结构节点后再次采纳')
    } catch {
      // 请求层已提示
    } finally {
      saving.value = false
    }
    return
  }
  if (key === 'characteristic') {
    const selected = characteristics.value.filter((item) => item.selected)
    if (!selected.length) {
      ElMessage.warning('请至少勾选一条特性候选')
      return
    }
    saving.value = true
    try {
      const result = await fmeaAiApi.applyProfile(props.projectId, props.type, {
        structureId: structureId.value,
        functionDesc: currentFunction.value?.functionDesc ?? null,
        functionCategory: currentFunction.value?.functionCategory ?? null,
        requirement: currentFunction.value?.requirement ?? null,
        characteristics: selected.map(toCharacteristic),
      })
      emit('saved')
      characteristics.value = []
      ElMessage.success(`已追加 ${result.characteristicsCreated} 条特性`
        + (result.characteristicsSkipped ? `，跳过 ${result.characteristicsSkipped} 条重复` : ''))
    } catch {
      // 请求层已提示
    } finally {
      saving.value = false
    }
    return
  }
  if (isStructureKind(key)) {
    const selected = structureCandidates.value.filter((item) => item.selected)
    if (!selected.length) {
      ElMessage.warning('请至少勾选一条结构候选')
      return
    }
    if (selected.some((item) => !item.name.trim())) {
      ElMessage.warning('结构名称不能为空')
      return
    }
    saving.value = true
    try {
      const result = await fmeaAiApi.applyStructures(props.projectId, props.type, {
        parentId: structureId.value,
        items: selected.map((item) => ({
          name: item.name.trim(),
          category: item.category ?? null,
        })),
      })
      emit('saved')
      structureCandidates.value = []
      ElMessage.success(`已写入 ${result.created} 个${result.nodeType}`
        + (result.skipped ? `，跳过 ${result.skipped} 条重复` : ''))
    } catch {
      // 请求层已提示
    } finally {
      saving.value = false
    }
    return
  }
  const selected = currentNodeRows.value.filter((item) => item.selected)
  if (!selected.length) {
    ElMessage.warning('请至少勾选一条候选')
    return
  }
  if (selected.some((item) => !item.description.trim())) {
    ElMessage.warning('候选描述不能为空')
    return
  }
  saving.value = true
  try {
    const result = await fmeaAiApi.applyNodes(props.projectId, props.type, {
      structureId: structureId.value,
      sourceRowId: parentRowIdForNode(key),
      kind: key,
      items: selected.map((item) => ({
        description: item.description.trim(),
        impactScope: item.impactScope ?? null,
        severity: item.severity ?? null,
        occurrence: item.occurrence ?? null,
        detection: item.detection ?? null,
        causeCategory: item.causeCategory ?? null,
      })),
    })
    emit('saved')
    setNodeRows(key, [])
    ElMessage.success(`已写入 ${result.created} 条${currentAction.value?.label ?? ''}节点`
      + (result.skipped ? `，跳过 ${result.skipped} 条重复` : ''))
  } catch {
    // 请求层已提示
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    :title="`AI 识别 · ${currentStructure ? currentStructure.nodeType + ' ' + currentStructure.name : '未选择节点'}`"
    size="640px"
    append-to-body
    :close-on-click-modal="!busyAll"
    :close-on-press-escape="!busyAll"
    :show-close="!busyAll"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="drawer-body">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        :title="`内容会发送到${providerLabel}；候选确认后才写入，AP 由服务端矩阵重算。`"
        style="margin-bottom: 12px"
      />
      <el-alert
        v-if="!aiConfigured"
        type="error"
        :closable="false"
        title="AI 未配置，请到“系统管理 → AI 配置”启用模型"
        style="margin-bottom: 12px"
      />

      <el-select v-model="structureId" placeholder="选择结构节点" style="width: 100%"
                 :disabled="busyAll">
        <el-option
          v-for="item in structures"
          :key="item.id"
          :label="`${'　'.repeat(item.depth)}${item.nodeType} ${item.name}`"
          :value="item.id"
        />
      </el-select>

      <div class="action-grid">
        <button v-for="action in actions" :key="action.key" type="button"
                class="action-item" :class="{ active: activeKey === action.key,
                  disabled: actionDisabled(action) }"
                :disabled="busyAll || actionDisabled(action)"
                :title="actionDisabled(action) ? disabledReason(action) : action.hint"
                @click="chooseAction(action)">
          <span class="action-label">{{ action.label }}</span>
          <small>{{ action.hint }}</small>
        </button>
      </div>

      <template v-if="activeKey">
        <el-divider content-position="left">
          {{ currentAction?.label }}候选
          <span v-if="structureChildType"> · {{ structureChildType }}</span>
        </el-divider>

        <div v-if="activeKey === 'failureEffect' || activeKey === 'failureCause'"
             class="parent-bar">
          <span class="parent-label">失效模式</span>
          <el-select v-model="fmDesc" placeholder="选择失效模式" style="width: 100%"
                     :disabled="busyAll">
            <el-option v-for="item in fmOptions" :key="item.value" :label="item.label"
                       :value="item.value" />
          </el-select>
        </div>
        <div v-else-if="activeKey === 'preventionControl' || activeKey === 'detectionControl'"
             class="parent-bar">
          <span class="parent-label">失效原因</span>
          <el-select v-model="fcRowId" placeholder="选择失效原因" style="width: 100%"
                     :disabled="busyAll">
            <el-option v-for="item in fcOptions" :key="item.value" :label="item.label"
                       :value="item.value" />
          </el-select>
        </div>
        <div v-else-if="activeKey === 'characteristic'" class="parent-bar">
          <span class="parent-label">所属功能</span>
          <span class="parent-value">{{ currentFunction?.functionDesc || '未填写' }}</span>
        </div>

        <div class="result-toolbar">
          <el-button size="small" :loading="busy" :disabled="!aiConfigured || busyAll"
                     @click="generate">重新生成 4 条</el-button>
          <span class="model-name">{{ modelName || '尚未生成' }}</span>
        </div>

        <el-alert
          v-for="(warning, index) in warnings"
          :key="index"
          type="warning"
          :closable="false"
          :title="warning"
          style="margin-bottom: 6px"
        />

        <template v-if="activeKey === 'function'">
          <FmeaAiFunctionTable v-if="functions.length" :rows="functions" :disabled="busyAll" />
          <el-empty v-else :image-size="56" description="尚未生成功能候选" />
        </template>
        <template v-else-if="activeKey === 'characteristic'">
          <FmeaAiCharacteristicTable v-if="characteristics.length" :rows="characteristics"
                                     :disabled="busyAll" />
          <el-empty v-else :image-size="56" description="尚未生成特性候选" />
        </template>
        <template v-else-if="isStructureKind(activeKey)">
          <FmeaAiStructureTable v-if="structureCandidates.length" :rows="structureCandidates"
                                :child-node-type="structureChildType" :disabled="busyAll" />
          <el-empty v-else :image-size="56" description="尚未生成结构候选" />
        </template>
        <template v-else-if="isNodeKind(activeKey)">
          <FmeaAiNodeTable v-if="nodeRows[activeKey].length" :rows="nodeRows[activeKey]"
                           :kind="activeKey" :disabled="busyAll" />
          <el-empty v-else :image-size="56" description="尚未生成候选" />
        </template>
      </template>
      <el-empty v-else :image-size="72" description="选择上面的 AI 识别方式，每轮生成 4 条候选" />
    </div>

    <template #footer>
      <el-button :disabled="busyAll" @click="close">关闭</el-button>
      <el-button type="primary" :loading="saving"
                 :disabled="!activeKey || !selectedCount || busyAll" @click="applySelection">
        采纳选中（{{ selectedCount }}）
      </el-button>
    </template>
  </el-drawer>
</template>

<style scoped lang="scss">
.drawer-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.action-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--space-2);
  margin-top: var(--space-2);
}

.action-item {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 8px 12px;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  color: var(--color-text-primary);
  font-family: inherit;
  text-align: left;
  cursor: pointer;
  transition: border-color var(--duration-fast) var(--ease-standard),
    background-color var(--duration-fast) var(--ease-standard);

  .action-label {
    font-size: var(--font-size-sm);
    font-weight: var(--font-weight-semibold);
  }

  small {
    color: var(--color-text-tertiary);
    font-size: var(--font-size-2xs);
  }

  &:not(.disabled):hover {
    border-color: var(--color-action-primary);
  }

  &.active {
    border-color: var(--color-action-primary);
    background: var(--color-action-primary-soft, var(--color-bg-subtle));
  }

  &.disabled {
    cursor: not-allowed;
    opacity: 0.55;
  }
}

.parent-bar {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.parent-label {
  flex: none;
  color: var(--color-text-secondary);
  font-size: var(--font-size-sm);
}

.parent-value {
  color: var(--color-text-primary);
  font-size: var(--font-size-sm);
}

.result-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.model-name {
  color: var(--color-text-tertiary);
  font-size: var(--font-size-xs);
}
</style>
