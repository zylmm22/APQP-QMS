<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  fmeaApi,
  type FmeaRelationLink,
  type FmeaRelationPayload,
  type FmeaRow,
  type FmeaStructure,
} from '@/api/quality'
import {
  connectionDots,
  failureModeLabel,
  findRelation,
  functionLabel,
  groupFailureModes,
  rowsByStructure as groupRowsByStructure,
  structureById,
  type FailureGroup,
} from '@/utils/fmeaRelations'

const props = defineProps<{
  structures: FmeaStructure[]
  rows: FmeaRow[]
  relations: FmeaRelationLink[]
  focusId: string | null
  readonly: boolean
  showFunctions: boolean
  showFailures: boolean
  expanded: boolean
  projectId: string
  fmeaType: 'DFMEA' | 'PFMEA'
}>()

const emit = defineEmits<{
  'select-structure': [id: string]
  'open-row': [row: FmeaRow, kind: 'failureMode' | 'failureEffect' | 'failureCause']
  'link-created': [link: FmeaRelationLink]
  'link-removed': [id: string]
  'toggle-expand': []
}>()

const index = computed(() => structureById(props.structures))
const rowsMap = computed(() => groupRowsByStructure(props.rows))
const focus = computed(() => (props.focusId ? index.value.get(props.focusId) ?? null : null))
const parent = computed(() => {
  const parentId = focus.value?.parentId
  return parentId ? index.value.get(parentId) ?? null : null
})
const children = computed(() => focus.value?.children ?? [])
const focusRows = computed(() => (focus.value ? rowsMap.value.get(focus.value.id) ?? [] : []))
const focusFailures = computed(() => groupFailureModes(focusRows.value))
const parentRows = computed(() => (parent.value ? rowsMap.value.get(parent.value.id) ?? [] : []))
const parentFailureEffects = computed(() => parentRows.value.filter((row) => row.feDesc?.trim()))
const childGroups = computed(() => children.value.map((structure) => {
  const rows = rowsMap.value.get(structure.id) ?? []
  return { structure, rows, failures: rows.filter((row) => row.fmDesc?.trim()) }
}))

const selected = ref<{ kind: 'FUNCTION' | 'FAILURE'; id: string } | null>(null)
const busyKey = ref<string | null>(null)

const activeKind = computed(() => selected.value?.kind ?? null)
const functionLinks = computed(() => props.relations.filter((link) => link.linkKind === 'FUNCTION'))
const failureLinks = computed(() => props.relations.filter((link) => link.linkKind === 'FAILURE'))
const functionDots = computed(() => (focus.value
  ? connectionDots(functionLinks.value, focus.value.id)
  : { left: false, right: false }))

function resetSelection() {
  if (!focus.value) {
    selected.value = null
    return
  }
  if (props.showFunctions && focus.value.functionDesc?.trim()) {
    selected.value = { kind: 'FUNCTION', id: focus.value.id }
    return
  }
  const first = focusFailures.value[0]
  selected.value = first ? { kind: 'FAILURE', id: first.anchor.id } : null
}

watch(() => props.focusId, resetSelection, { immediate: true })
watch(focusFailures, (groups) => {
  if (selected.value?.kind !== 'FAILURE') return
  if (!groups.some((group) => group.anchor.id === selected.value?.id)) resetSelection()
})
watch(() => props.showFunctions, (value) => {
  if (value && selected.value?.kind !== 'FUNCTION' && focus.value?.functionDesc?.trim()) {
    selected.value = { kind: 'FUNCTION', id: focus.value.id }
    return
  }
  if (!value && selected.value?.kind === 'FUNCTION') resetSelection()
})
watch(() => props.showFailures, (value) => {
  if (value || selected.value?.kind !== 'FAILURE') return
  if (props.showFunctions && focus.value?.functionDesc?.trim()) selectFunction()
  else selected.value = null
})

const selectedKey = computed<string>({
  get: () => {
    if (!selected.value) return ''
    return selected.value.kind === 'FUNCTION' ? 'function' : selected.value.id
  },
  set: (key) => {
    const value = String(key)
    if (value === 'function') {
      selectFunction()
      return
    }
    const group = focusFailures.value.find((item) => item.anchor.id === value)
    if (group) selectFailure(group)
  },
})

function selectFunction() {
  if (!focus.value?.functionDesc?.trim()) return
  selected.value = { kind: 'FUNCTION', id: focus.value.id }
}

function selectFailure(group: FailureGroup) {
  selected.value = { kind: 'FAILURE', id: group.anchor.id }
}

function isSelected(kind: 'FUNCTION' | 'FAILURE', id: string): boolean {
  return selected.value?.kind === kind && selected.value.id === id
}

function dotsFor(group: FailureGroup) {
  return connectionDots(failureLinks.value, group.anchor.id)
}

function focusItemId(kind: 'FUNCTION' | 'FAILURE'): string {
  if (kind === 'FUNCTION') return focus.value?.id ?? ''
  return selected.value?.kind === 'FAILURE' ? selected.value.id : ''
}

function isChecked(kind: 'FUNCTION' | 'FAILURE', candidateId: string): boolean {
  const source = focusItemId(kind)
  if (!source) return false
  return Boolean(findRelation(props.relations, kind, source, candidateId))
}

function checkboxDisabled(kind: 'FUNCTION' | 'FAILURE', hasText: boolean): boolean {
  return props.readonly || activeKind.value !== kind || !hasText
}

function errorText(error: unknown): string {
  const typed = error as { response?: { data?: { message?: string } }; message?: string }
  return typed?.response?.data?.message || typed?.message || '关联操作失败'
}

async function toggle(kind: 'FUNCTION' | 'FAILURE', candidateId: string, direction: 'UP' | 'DOWN') {
  if (props.readonly || activeKind.value !== kind) return
  const source = focusItemId(kind)
  if (!source) return
  const existing = findRelation(props.relations, kind, source, candidateId)
  busyKey.value = `${kind}:${candidateId}`
  try {
    if (existing) {
      await fmeaApi.deleteRelation(existing.id)
      emit('link-removed', existing.id)
      ElMessage.success('已解除关联')
    } else {
      const payload: FmeaRelationPayload = {
        linkKind: kind,
        direction,
        sourceId: source,
        targetId: candidateId,
      }
      const link = await fmeaApi.createRelation(props.projectId, props.fmeaType, payload)
      emit('link-created', link)
      ElMessage.success('已建立关联')
    }
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    busyKey.value = null
  }
}

function limit<T>(list: T[], count: number): T[] {
  return props.expanded ? list : list.slice(0, count)
}

function structureLabel(structure: FmeaStructure): string {
  return structure.workElementCategory
    ? `${structure.workElementCategory}:${structure.name}`
    : structure.name
}

function slot(kind: 'FUNCTION' | 'FAILURE', candidateId: string): string {
  return `${kind}:${candidateId}`
}
</script>

<template>
  <div v-if="focus" class="relation-grid">
    <section class="relation-column">
      <header>
        <div><small>上级</small><strong>聚焦对象的失效影响 FE</strong></div>
        <el-button link type="primary" @click="emit('toggle-expand')">
          {{ expanded ? '收起' : '展开' }}
        </el-button>
      </header>
      <div class="relation-scroll">
        <div v-if="parent" class="relation-group">
          <button type="button" class="relation-node" @click="emit('select-structure', parent.id)">
            <el-tag size="small" effect="plain">{{ parent.nodeType }}</el-tag>
            {{ parent.name }}
          </button>

          <div v-if="showFunctions" class="relation-row"
               :class="{ 'is-active': activeKind === 'FUNCTION' }">
            <el-checkbox class="relation-check"
                         :model-value="isChecked('FUNCTION', parent.id)"
                         :disabled="checkboxDisabled('FUNCTION', Boolean(parent.functionDesc?.trim()))"
                         :indeterminate="busyKey === slot('FUNCTION', parent.id)"
                         @click.stop
                         @change="toggle('FUNCTION', parent.id, 'UP')" />
            <span class="relation-function">{{ functionLabel(parent) }}</span>
          </div>

          <template v-if="showFailures">
            <div v-for="row in limit(parentFailureEffects, 4)" :key="row.id"
                 class="relation-row" :class="{ 'is-active': activeKind === 'FAILURE' }">
              <el-checkbox class="relation-check"
                           :model-value="isChecked('FAILURE', row.id)"
                           :disabled="checkboxDisabled('FAILURE', true)"
                           @click.stop
                           @change="toggle('FAILURE', row.id, 'UP')" />
              <span class="failure-dot fe" />
              <span class="relation-failure"
                    @click="emit('open-row', row, 'failureEffect')">{{ row.feDesc }}</span>
              <el-tag v-if="row.ap" :type="row.ap === 'H' ? 'danger' : row.ap === 'M' ? 'warning' : 'success'"
                      size="small" effect="plain">{{ row.ap }}</el-tag>
            </div>
            <div v-if="!parentFailureEffects.length" class="relation-empty">暂无失效影响</div>
          </template>
        </div>
        <el-empty v-else description="该层级没有上级对象" :image-size="54" />
      </div>
    </section>

    <section class="relation-column focus-column">
      <header>
        <div><small>聚焦层级</small><strong>{{ focus.name }}</strong></div>
        <el-tag size="small" effect="plain">{{ activeKind === 'FAILURE' ? '失效网' : '功能网' }}</el-tag>
      </header>
      <div class="relation-scroll">
        <div v-if="showFunctions"
             class="focus-card focus-function"
             :class="{ selected: isSelected('FUNCTION', focus.id),
                       'is-disabled': !focus.functionDesc?.trim() }"
             @click="selectFunction">
          <el-radio v-model="selectedKey" value="function" size="small" @click.stop />
          <span class="link-dot" :class="{ filled: functionDots.left }" title="上级已关联" />
          <div class="focus-function-text">
            <strong>{{ functionLabel(focus) }}</strong>
            <span v-if="focus.requirement">要求：{{ focus.requirement }}</span>
            <div v-if="focus.characteristics?.length" class="focus-characteristics">
              <span v-for="item in focus.characteristics" :key="item.id">
                {{ item.code ? `${item.code} ` : '' }}{{ item.description }}
              </span>
            </div>
            <div class="focus-hint">
              <span class="link-dot" :class="{ filled: functionDots.right }" /> 下级功能
            </div>
          </div>
        </div>

        <template v-if="showFailures">
          <div v-for="group in limit(focusFailures, 8)" :key="group.anchor.id"
               class="focus-failure"
               :class="{ selected: isSelected('FAILURE', group.anchor.id) }"
               @click="selectFailure(group)">
            <div class="focus-failure-head">
              <el-radio v-model="selectedKey" :value="group.anchor.id" size="small" @click.stop />
              <span class="link-dot" :class="{ filled: dotsFor(group).left }" title="上级 FE 已关联" />
              <strong>{{ failureModeLabel(group.anchor) }}</strong>
              <span class="link-dot" :class="{ filled: dotsFor(group).right }" title="下级 FC 已关联" />
              <el-tag v-if="group.anchor.ap" size="small" effect="plain"
                      :type="group.anchor.ap === 'H' ? 'danger' : group.anchor.ap === 'M' ? 'warning' : 'success'">
                AP {{ group.anchor.ap }}
              </el-tag>
            </div>
            <p>{{ group.anchor.feDesc || '失效影响未填写' }}</p>
          </div>
          <el-empty v-if="!focusFailures.length" description="当前节点还没有失效分析" :image-size="54" />
        </template>

        <p class="relation-legend">
          <span class="link-dot" /> 未关联
          <span class="link-dot filled" /> 已关联
        </p>
      </div>
    </section>

    <section class="relation-column">
      <header>
        <div><small>下级</small><strong>聚焦对象的失效原因 FC</strong></div>
        <el-button link type="primary" @click="emit('toggle-expand')">
          {{ expanded ? '收起' : '展开' }}
        </el-button>
      </header>
      <div class="relation-scroll">
        <div v-for="group in limit(childGroups, 5)" :key="group.structure.id" class="relation-group">
          <button type="button" class="relation-node"
                  @click="emit('select-structure', group.structure.id)">
            <el-tag size="small" effect="plain">{{ group.structure.nodeType }}</el-tag>
            {{ structureLabel(group.structure) }}
          </button>

          <div v-if="showFunctions" class="relation-row"
               :class="{ 'is-active': activeKind === 'FUNCTION' }">
            <el-checkbox class="relation-check"
                         :model-value="isChecked('FUNCTION', group.structure.id)"
                         :disabled="checkboxDisabled('FUNCTION', Boolean(group.structure.functionDesc?.trim()))"
                         @click.stop
                         @change="toggle('FUNCTION', group.structure.id, 'DOWN')" />
            <span class="relation-function">{{ functionLabel(group.structure) }}</span>
          </div>

          <template v-if="showFailures">
            <div v-for="row in limit(group.failures, 3)" :key="row.id"
                 class="relation-row" :class="{ 'is-active': activeKind === 'FAILURE' }">
              <el-checkbox class="relation-check"
                           :model-value="isChecked('FAILURE', row.id)"
                           :disabled="checkboxDisabled('FAILURE', true)"
                           @click.stop
                           @change="toggle('FAILURE', row.id, 'DOWN')" />
              <span class="failure-dot fc" />
              <span class="relation-failure"
                    @click="emit('open-row', row, 'failureMode')">{{ failureModeLabel(row) }}</span>
              <el-tag v-if="row.ap" :type="row.ap === 'H' ? 'danger' : row.ap === 'M' ? 'warning' : 'success'"
                      size="small" effect="plain">{{ row.ap }}</el-tag>
            </div>
            <div v-if="!group.failures.length" class="relation-empty">暂无失效原因</div>
          </template>
        </div>
        <el-empty v-if="!childGroups.length" description="当前对象没有下级节点" :image-size="54" />
      </div>
    </section>
  </div>
  <el-empty v-else description="请先从左侧结构树选择聚焦对象" :image-size="80" />
</template>

<style scoped lang="scss">
.relation-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  height: calc(100vh - 220px);
  min-height: 540px;
}

.relation-column {
  display: flex;
  flex-direction: column;
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  background: #fff;

  > header {
    display: flex;
    flex: none;
    align-items: center;
    justify-content: space-between;
    min-height: 55px;
    padding: 8px 12px;
    border-bottom: 1px solid var(--apqp-border);
    background: linear-gradient(90deg, #f1f5f9, #fff);

    div {
      display: flex;
      flex-direction: column;
      gap: 2px;
    }

    small {
      color: var(--apqp-text-muted);
      font-size: 9px;
      letter-spacing: .06em;
    }

    strong {
      font-size: 12px;
    }
  }
}

.focus-column > header {
  background: linear-gradient(90deg, var(--apqp-primary-soft), #fff);
}

.relation-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 8px;
}

.relation-group {
  margin-bottom: 8px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--apqp-border);
}

.relation-node {
  display: flex;
  width: 100%;
  align-items: center;
  gap: 7px;
  padding: 7px;
  border: 0;
  border-radius: 5px;
  color: var(--apqp-text);
  background: var(--apqp-bg-subtle);
  font-weight: 600;
  text-align: left;
  cursor: pointer;
}

.relation-row {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 4px;
  padding: 5px 4px;
  border-radius: 5px;
  transition: background-color .15s;

  &.is-active {
    background: #f8fbff;
  }
}

.relation-check {
  flex: none;
  height: 18px;
  margin-top: 1px;
}

.relation-function {
  color: #15803d;
  font-size: 12px;
  line-height: 1.5;
}

.relation-failure {
  flex: 1;
  min-width: 0;
  color: #dc2626;
  font-size: 11px;
  line-height: 1.5;
  cursor: pointer;
}

.relation-empty {
  padding: 6px 4px;
  color: var(--apqp-text-muted);
  font-size: 11px;
}

.failure-dot {
  flex: none;
  width: 6px;
  height: 6px;
  margin-top: 5px;
  border: 1.5px solid #dc2626;
  border-radius: 50%;
  background: #fff;

  &.fc {
    border-color: #d97706;
  }
}

.focus-card {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  margin-bottom: 9px;
  padding: 9px;
  border: 1px solid #bbf7d0;
  border-radius: 6px;
  background: #f0fdf4;
  cursor: pointer;

  &.selected {
    border-color: #93c5fd;
    box-shadow: 0 0 0 2px rgb(37 99 235 / 12%);
  }

  &.is-disabled {
    cursor: default;
    opacity: .72;
  }
}

.focus-function-text {
  flex: 1;
  min-width: 0;

  strong {
    display: block;
    color: #15803d;
    font-size: 13px;
    line-height: 1.5;
  }

  > span {
    display: block;
    margin-top: 2px;
    color: var(--apqp-text-muted);
    font-size: 10px;
  }
}

.focus-characteristics {
  margin-top: 4px;
  padding-left: 8px;
  border-left: 2px solid #bfdbfe;

  span {
    display: block;
    color: #2563eb;
    font-size: 11px;
    line-height: 1.5;
  }
}

.focus-hint {
  display: flex;
  align-items: center;
  gap: 5px;
  margin-top: 6px;
  color: var(--apqp-text-muted);
  font-size: 10px;
}

.focus-failure {
  margin-bottom: 7px;
  padding: 8px 9px;
  border: 1px solid #fee2e2;
  border-radius: 6px;
  background: #fffafa;
  cursor: pointer;

  &.selected {
    border-color: #93c5fd;
    box-shadow: 0 0 0 2px rgb(37 99 235 / 12%);
  }

  p {
    margin: 4px 0 0 24px;
    color: var(--apqp-text-secondary);
    font-size: 11px;
    line-height: 1.5;
  }
}

.focus-failure-head {
  display: flex;
  align-items: center;
  gap: 6px;

  strong {
    flex: 1;
    min-width: 0;
    color: #dc2626;
    font-size: 12px;
  }
}

.link-dot {
  display: inline-block;
  flex: none;
  width: 9px;
  height: 9px;
  border: 1.5px solid #94a3b8;
  border-radius: 50%;
  background: #fff;

  &.filled {
    border-color: #2563eb;
    background: #2563eb;
  }
}

.relation-legend {
  display: flex;
  align-items: center;
  gap: 5px;
  margin: 10px 0 0;
  color: var(--apqp-text-muted);
  font-size: 10px;
}
</style>
