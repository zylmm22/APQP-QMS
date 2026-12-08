<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type {
  FmeaReferenceCandidate,
  FmeaStructure,
} from '@/api/quality'
import { fmeaApi } from '@/api/quality'
import { fmeaAiApi, type FmeaAiCauseCandidate } from '@/api/fmea'

const props = withDefaults(defineProps<{
  modelValue: boolean
  mode: 'CAUSE' | 'EFFECT'
  projectId: string
  type: 'PFMEA'
  source: { structureId: string; sourceRowId: string; label: string } | null
  structures: FmeaStructure[]
  initialTab?: 'same' | 'previous' | 'ai' | 'downstream' | 'external' | null
  readonly?: boolean
  aiAvailable?: boolean
}>(), {
  initialTab: null,
  readonly: false,
  aiAvailable: false,
})

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  saved: []
}>()

interface AiRow extends FmeaAiCauseCandidate {
  key: string
  targetChoice: string | null
}

const activeTab = ref(modeTab(props.mode))
const loading = ref(false)
const saving = ref(false)
const sameCandidates = ref<FmeaReferenceCandidate[]>([])
const previousCandidates = ref<FmeaReferenceCandidate[]>([])
const downstreamCandidates = ref<FmeaReferenceCandidate[]>([])
const externalCandidates = ref<FmeaReferenceCandidate[]>([])
const selectedSame = ref<FmeaReferenceCandidate[]>([])
const selectedPrevious = ref<FmeaReferenceCandidate[]>([])
const selectedDownstream = ref<FmeaReferenceCandidate[]>([])
const selectedExternal = ref<FmeaReferenceCandidate[]>([])
const manualExternal = ref<FmeaReferenceCandidate[]>([])
const externalForm = reactive({ feDesc: '', severity: 5 })
const aiRows = ref<AiRow[]>([])
const aiSelected = ref<AiRow[]>([])
const aiLoading = ref(false)

const workElements = computed(() => props.structures.filter((node) =>
  node.nodeType === '工作要素' && node.parentId === props.source?.structureId))

const elementOptions = computed(() => [
  ...workElements.value.map((node) => ({
    value: node.id,
    label: `${node.workElementCategory || '要素'}:${node.name}`,
  })),
  ...['人', '机', '料', '法', '环'].map((category) => ({
    value: `new:${category}`,
    label: `新建要素：${category}`,
  })),
])

const title = computed(() => props.mode === 'CAUSE' ? '添加失效原因' : '关联失效后果')

const selectedCount = computed(() => {
  if (props.mode === 'CAUSE') {
    return selectedSame.value.length + selectedPrevious.value.length
  }
  return selectedDownstream.value.length + selectedExternal.value.length + manualExternal.value.length
})

function modeTab(mode: 'CAUSE' | 'EFFECT') {
  return mode === 'CAUSE' ? 'same' : 'downstream'
}

watch(() => props.modelValue, (open) => {
  if (!open) return
  activeTab.value = props.initialTab ?? modeTab(props.mode)
  reset()
  void loadCandidates()
  if (activeTab.value === 'ai') void loadAiCandidates()
})

watch(() => props.mode, () => {
  activeTab.value = modeTab(props.mode)
  reset()
})

watch(activeTab, (tab) => {
  if (tab === 'ai') void loadAiCandidates()
})

function reset() {
  selectedSame.value = []
  selectedPrevious.value = []
  selectedDownstream.value = []
  selectedExternal.value = []
  manualExternal.value = []
  aiRows.value = []
  aiSelected.value = []
  externalForm.feDesc = ''
  externalForm.severity = 5
}

async function loadCandidates() {
  if (!props.source) return
  loading.value = true
  try {
    if (props.mode === 'CAUSE') {
      const [same, previous] = await Promise.all([
        fmeaApi.referenceCandidates(props.projectId, props.type, props.source.sourceRowId, 'SAME_STEP_ELEMENT'),
        fmeaApi.referenceCandidates(props.projectId, props.type, props.source.sourceRowId, 'PREVIOUS_STEP'),
      ])
      sameCandidates.value = same
      previousCandidates.value = previous
    } else {
      const [downstream, external] = await Promise.all([
        fmeaApi.referenceCandidates(props.projectId, props.type, props.source.sourceRowId, 'DOWNSTREAM_STEP'),
        fmeaApi.referenceCandidates(props.projectId, props.type, props.source.sourceRowId, 'EXTERNAL_FE'),
      ])
      downstreamCandidates.value = downstream
      externalCandidates.value = external
    }
  } catch {
    ElMessage.error('加载候选失败，请稍后重试')
  } finally {
    loading.value = false
  }
}

async function loadAiCandidates() {
  if (!props.source || !props.aiAvailable || aiLoading.value) return
  aiLoading.value = true
  try {
    const draft = await fmeaAiApi.inferCauseCandidates(props.projectId, props.type, {
      structureId: props.source.structureId,
      sourceRowId: props.source.sourceRowId,
    })
    aiRows.value = draft.candidates.map((candidate, index) => ({
      ...candidate,
      key: `${index}:${candidate.description}`,
      targetChoice: candidate.targetElementStructureId
        || workElements.value.find((node) => node.workElementCategory === candidate.causeCategory)?.id
        || (candidate.causeCategory ? `new:${candidate.causeCategory}` : null),
    }))
    if (draft.warnings.length) {
      ElMessage.warning(draft.warnings[0])
    }
  } catch {
    ElMessage.error('AI 推荐失败，请稍后重试')
  } finally {
    aiLoading.value = false
  }
}

function candidateKey(candidate: FmeaReferenceCandidate) {
  return `${candidate.targetKind}|${candidate.targetRowId ?? ''}|${candidate.failureDesc}`
}

function notLinked(row: FmeaReferenceCandidate) {
  return !row.alreadyLinked
}

function onSameSelection(rows: FmeaReferenceCandidate[]) {
  selectedSame.value = rows
}

function onPreviousSelection(rows: FmeaReferenceCandidate[]) {
  selectedPrevious.value = rows
}

function onDownstreamSelection(rows: FmeaReferenceCandidate[]) {
  selectedDownstream.value = rows
}

function onAiSelection(rows: AiRow[]) {
  aiSelected.value = rows
}

function removeSelected(item: FmeaReferenceCandidate) {
  const key = candidateKey(item)
  selectedSame.value = selectedSame.value.filter((row) => candidateKey(row) !== key)
  selectedPrevious.value = selectedPrevious.value.filter((row) => candidateKey(row) !== key)
  selectedDownstream.value = selectedDownstream.value.filter((row) => candidateKey(row) !== key)
  manualExternal.value = manualExternal.value.filter((row) => candidateKey(row) !== key)
}

function externalCandidate(candidate: FmeaReferenceCandidate): FmeaReferenceCandidate {
  return {
    ...candidate,
    scope: 'EXTERNAL_FE',
    targetKind: 'EXTERNAL_FE',
    targetRowId: null,
    targetStructureId: null,
    targetStructureName: null,
    targetStepName: null,
    targetCategory: null,
    failureDesc: candidate.failureDesc,
    feDesc: candidate.failureDesc,
  }
}

function addManualExternal() {
  const desc = externalForm.feDesc.trim()
  if (!desc) {
    ElMessage.warning('请填写失效后果')
    return
  }
  if (externalForm.severity == null || externalForm.severity < 1 || externalForm.severity > 10) {
    ElMessage.warning('严重度必须在 1-10')
    return
  }
  if (manualExternal.value.some((item) => item.failureDesc === desc)) return
  manualExternal.value.push(externalCandidate({
    scope: 'EXTERNAL_FE',
    targetKind: 'EXTERNAL_FE',
    failureDesc: desc,
    pcDescs: [],
    dcDescs: [],
    alreadyLinked: false,
    severity: externalForm.severity,
  }))
  externalForm.feDesc = ''
}

function removeManualExternal(index: number) {
  if (index >= 0) manualExternal.value.splice(index, 1)
}

function buildManualItems() {
  const selected = props.mode === 'CAUSE'
    ? [...selectedSame.value, ...selectedPrevious.value]
    : [...selectedDownstream.value, ...selectedExternal.value, ...manualExternal.value]
  const seen = new Set<string>()
  return selected
    .filter((item) => !item.alreadyLinked)
    .filter((item) => {
      const key = candidateKey(item)
      if (seen.has(key)) return false
      seen.add(key)
      return true
    })
    .map((item) => ({
      targetKind: item.targetKind,
      targetRowId: item.targetRowId ?? null,
      targetStructureId: item.targetStructureId ?? null,
      targetDescription: item.targetKind === 'EXTERNAL_FE' ? item.failureDesc : null,
      targetSeverity: item.targetKind === 'EXTERNAL_FE' ? item.severity ?? null : null,
    }))
}

async function confirmManual() {
  if (!props.source || props.readonly) return
  const items = buildManualItems()
  if (!items.length) {
    ElMessage.warning('请先勾选要引用的失效')
    return
  }
  saving.value = true
  try {
    await fmeaApi.createReferences(props.projectId, props.type, {
      sourceRowId: props.source.sourceRowId,
      linkType: props.mode,
      items,
    })
    ElMessage.success(props.mode === 'CAUSE' ? '失效原因已添加' : '失效后果已关联')
    emit('saved')
    emit('update:modelValue', false)
  } catch {
    // 请求层已提示
  } finally {
    saving.value = false
  }
}

async function confirmAi() {
  if (!props.source || props.readonly) return
  const rows = aiSelected.value
  if (!rows.length) {
    ElMessage.warning('请先勾选 AI 推荐的原因')
    return
  }
  if (rows.some((row) => !row.targetChoice)) {
    ElMessage.warning('请为每条原因选择目标要素')
    return
  }
  saving.value = true
  try {
    await fmeaAiApi.applyCauseReferences(props.projectId, props.type, {
      sourceRowId: props.source.sourceRowId,
      items: rows.map((row) => {
        const creating = row.targetChoice?.startsWith('new:')
        const category = creating ? row.targetChoice!.slice(4) : null
        return {
          description: row.description,
          causeCategory: row.causeCategory,
          occurrence: row.occurrence,
          detection: row.detection,
          pcDesc: row.pcDesc,
          dcDesc: row.dcDesc,
          targetElementStructureId: creating ? null : row.targetChoice,
          createElementCategory: category,
          createElementName: category ? `${category}要素` : null,
        }
      }),
    })
    ElMessage.success('AI 原因已写入要素失效并建立引用')
    emit('saved')
    emit('update:modelValue', false)
  } catch {
    // 请求层已提示
  } finally {
    saving.value = false
  }
}

function close() {
  emit('update:modelValue', false)
}
</script>

<template>
  <el-dialog :model-value="modelValue" :title="title" width="1020px" top="6vh"
             :close-on-click-modal="false" @update:model-value="emit('update:modelValue', $event)">
    <div v-if="!source" class="empty-hint">请先在分析树中选择一个失效模式。</div>
    <template v-else>
      <div class="ref-source">
        <el-tag type="danger" effect="plain">FM</el-tag>
        <strong>{{ source.label }}</strong>
        <span class="muted">从本工序 4M 要素失效或紧邻上工序的失效模式中勾选原因</span>
      </div>

      <el-tabs v-model="activeTab" class="ref-tabs">
        <el-tab-pane v-if="mode === 'CAUSE'" label="本工序要素原因" name="same">
          <el-table v-loading="loading" :data="sameCandidates" size="small" max-height="360"
                    @selection-change="onSameSelection">
            <el-table-column type="selection" width="42" :selectable="notLinked" />
            <el-table-column prop="targetCategory" label="4M" width="60" align="center" />
            <el-table-column prop="targetStructureName" label="要素" width="140" show-overflow-tooltip />
            <el-table-column prop="failureDesc" label="要素失效" min-width="220" show-overflow-tooltip />
            <el-table-column prop="occurrence" label="O" width="52" align="center" />
            <el-table-column prop="detection" label="D" width="52" align="center" />
            <el-table-column label="PC / DC" min-width="220">
              <template #default="{ row }">
                <span class="muted">{{ [...row.pcDescs, ...row.dcDescs].join('；') || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="82" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.alreadyLinked" size="small" type="info">已引用</el-tag>
                <span v-else class="muted">可选</span>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty :image-size="72" description="当前工序还没有 4M 要素失效，请先在右侧要素下维护失效" />
            </template>
          </el-table>
        </el-tab-pane>

        <el-tab-pane v-if="mode === 'CAUSE'" label="上工序原因" name="previous">
          <el-table v-loading="loading" :data="previousCandidates" size="small" max-height="360"
                    @selection-change="onPreviousSelection">
            <el-table-column type="selection" width="42" :selectable="notLinked" />
            <el-table-column prop="targetStepName" label="上游工序" width="150" show-overflow-tooltip />
            <el-table-column prop="failureDesc" label="失效模式 FM" min-width="240" show-overflow-tooltip />
            <el-table-column prop="feDesc" label="失效后果 FE" min-width="180" show-overflow-tooltip />
            <el-table-column prop="severity" label="S" width="52" align="center" />
            <el-table-column prop="occurrence" label="O" width="52" align="center" />
            <el-table-column prop="detection" label="D" width="52" align="center" />
            <el-table-column label="状态" width="82" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.alreadyLinked" size="small" type="info">已引用</el-tag>
                <span v-else class="muted">可选</span>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty :image-size="72" description="当前已是第一步，或上一步还没有失效模式" />
            </template>
          </el-table>
        </el-tab-pane>

        <el-tab-pane v-if="mode === 'CAUSE'" label="AI 推荐原因" name="ai">
          <div v-if="!aiAvailable" class="empty-hint">AI 未配置，请联系管理员。</div>
          <template v-else>
            <div class="ai-actions">
              <el-button size="small" :loading="aiLoading" @click="loadAiCandidates">重新推荐</el-button>
              <span class="muted">AI 结果需选择目标 4M 要素；确认后会先写入要素失效再建立引用。</span>
            </div>
            <el-table v-loading="aiLoading" :data="aiRows" size="small" max-height="340"
                      row-key="key" @selection-change="onAiSelection">
              <el-table-column type="selection" width="42" />
              <el-table-column prop="description" label="推荐原因" min-width="240" show-overflow-tooltip />
              <el-table-column prop="causeCategory" label="4M" width="60" align="center" />
              <el-table-column prop="occurrence" label="O" width="52" align="center" />
              <el-table-column prop="detection" label="D" width="52" align="center" />
              <el-table-column label="目标要素" width="200">
                <template #default="{ row }">
                  <el-select v-model="row.targetChoice" size="small" placeholder="选择要素" style="width: 100%">
                    <el-option v-for="option in elementOptions" :key="option.value"
                               :label="option.label" :value="option.value" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="PC / DC" min-width="200">
                <template #default="{ row }">
                  <span class="muted">{{ [row.pcDesc, row.dcDesc].filter(Boolean).join('；') || '—' }}</span>
                </template>
              </el-table-column>
              <template #empty>
                <el-empty :image-size="64" description="点击「重新推荐」获取 AI 候选" />
              </template>
            </el-table>
          </template>
        </el-tab-pane>

        <el-tab-pane v-if="mode === 'EFFECT'" label="后续工序失效" name="downstream">
          <el-table v-loading="loading" :data="downstreamCandidates" size="small" max-height="360"
                    @selection-change="onDownstreamSelection">
            <el-table-column type="selection" width="42" :selectable="notLinked" />
            <el-table-column prop="targetStepName" label="后续工序" width="150" show-overflow-tooltip />
            <el-table-column prop="failureDesc" label="失效模式 FM" min-width="240" show-overflow-tooltip />
            <el-table-column prop="feDesc" label="失效后果 FE" min-width="200" show-overflow-tooltip />
            <el-table-column prop="severity" label="S" width="52" align="center" />
            <el-table-column label="状态" width="82" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.alreadyLinked" size="small" type="info">已引用</el-tag>
                <span v-else class="muted">可选</span>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty :image-size="72" description="当前已是最后一步，或后续工序还没有失效模式" />
            </template>
          </el-table>
        </el-tab-pane>

        <el-tab-pane v-if="mode === 'EFFECT'" label="项目 / 客户级 FE" name="external">
          <div class="external-form">
            <el-input v-model="externalForm.feDesc" placeholder="输入项目 / 客户级失效后果" clearable />
            <el-input-number v-model="externalForm.severity" :min="1" :max="10" controls-position="right" />
            <el-button @click="addManualExternal">加入已选</el-button>
          </div>
          <el-table :data="[...externalCandidates, ...manualExternal]" size="small" max-height="260">
            <el-table-column prop="failureDesc" label="失效后果 FE" min-width="320" show-overflow-tooltip />
            <el-table-column prop="severity" label="S" width="60" align="center" />
            <el-table-column label="来源" width="110">
              <template #default="{ row }">
                <el-tag v-if="manualExternal.some((item) => item.failureDesc === row.failureDesc)"
                        size="small" type="warning">手工</el-tag>
                <span v-else class="muted">项目内已有</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="90" align="center">
              <template #default="{ row }">
                <el-button v-if="manualExternal.some((item) => item.failureDesc === row.failureDesc)"
                           link type="danger" size="small"
                           @click="removeManualExternal(manualExternal.findIndex((item) => item.failureDesc === row.failureDesc))">
                  移除
                </el-button>

                <el-button v-else link type="primary" size="small"
                           :disabled="row.alreadyLinked || manualExternal.some((item) => item.failureDesc === row.failureDesc)"
                           @click="manualExternal.push(externalCandidate(row))">
                  选择
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>

      <div class="selected-pane">
        <div class="selected-title">
          已选 {{ selectedCount }} 条
          <span v-if="activeTab === 'ai'" class="muted">（AI 结果以勾选表格为准）</span>
        </div>
        <div v-if="mode === 'CAUSE'" class="selected-tags">
          <el-tag v-for="item in [...selectedSame, ...selectedPrevious]" :key="candidateKey(item)"
                  closable type="danger" effect="plain" @close="removeSelected(item)">
            {{ item.failureDesc }}
          </el-tag>
          <span v-if="!selectedSame.length && !selectedPrevious.length" class="muted">尚未勾选原因</span>
        </div>
        <div v-else class="selected-tags">
          <el-tag v-for="item in [...selectedDownstream, ...manualExternal]" :key="candidateKey(item)"
                  closable type="info" effect="plain" @close="removeSelected(item)">
            {{ item.failureDesc }}
          </el-tag>
          <span v-if="!selectedDownstream.length && !manualExternal.length" class="muted">尚未关联后果</span>
        </div>
      </div>
    </template>

    <template #footer>
      <el-button @click="close">取消</el-button>
      <el-button v-if="activeTab === 'ai'" type="primary" :loading="saving"
                 :disabled="readonly || !aiSelected.length" @click="confirmAi">
        确认写入并引用
      </el-button>
      <el-button v-else type="primary" :loading="saving"
                 :disabled="readonly || !selectedCount" @click="confirmManual">
        确认添加 {{ selectedCount }} 条
      </el-button>
    </template>
  </el-dialog>
</template>

<script lang="ts">
export default { name: 'FmeaReferenceDialog' }
</script>

<style scoped lang="scss">
.ref-source {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;

  .muted {
    font-size: var(--font-size-xs);
  }
}

.empty-hint {
  padding: 32px 0;
  text-align: center;
  color: var(--color-text-tertiary);
}

.ai-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}

.external-form {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;

  .el-input {
    flex: 1;
  }

  :deep(.el-input-number) {
    width: 110px;
  }
}

.selected-pane {
  margin-top: 10px;
  padding: 8px 10px;
  border: 1px dashed var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.selected-title {
  margin-bottom: 6px;
  font-size: var(--font-size-xs);
  color: var(--color-text-secondary);
}

.selected-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  min-height: 24px;
}
</style>
