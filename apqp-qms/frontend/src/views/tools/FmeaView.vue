<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  aiApi,
  fmeaApi,
  type AiFailureCandidate,
  type AiFunctionCandidate,
  type FmeaCanvas,
  type FmeaAnalysisNodePayload,
  type FmeaCharacteristic,
  type FmeaCharacteristicPayload,
  type FmeaCharacteristicLibraryItem,
  type FmeaCompletenessStep,
  type FmeaHeader,
  type FmeaRow,
  type FmeaRowPayload,
  type FmeaStructure,
} from '@/api/quality'
import { baseDataApi } from '@/api/baseData'
import { pfdApi, type PfdFlow } from '@/api/pfd'
import { productApi } from '@/api/product'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import { useRouter } from 'vue-router'
import FmeaAnalysisCanvas from '@/components/FmeaAnalysisCanvas.vue'
import ApBadge from '@/components/ApBadge.vue'
import { choosePfdSyncMode } from '@/utils/pfdMapping'
import type { UiTagType } from '@/types/ui'

/**
 * AIAG-VDA FMEA 七步法。
 *
 * 数据仍按七步法维护，页面改为分析视角工作台：
 *   1 规划和准备 → fmea_header 的 plan_* 字段
 *   2 结构分析   → fmea_structure 树（PFMEA 引用 PFD，DFMEA 引用产品结构树）
 *   3 功能分析   → fmea_structure.function_desc / requirement
 *   4 失效分析   → fmea_row 的 FE / FM / FC
 *   5 风险分析   → fmea_row 的 PC / DC / S / O / D / AP
 *   6 优化       → fmea_row 的 action_* 与措施后 S/O/D
 *   7 结果文件   → summary + 导出 + 发布
 *
 * 分析树 / 关系树 / 风险 / 优化 / 报告 / 特性 / DVP 共享同一份结构、分析行和发布状态。
 */
const projectStore = useProjectStore()
const router = useRouter()

type WorkspaceMode = 'analysis' | 'relation' | 'risk' | 'optimize' | 'report' | 'characteristics' | 'dvp'

const type = ref<'DFMEA' | 'PFMEA'>('PFMEA')
const step = ref('1')
const mode = ref<WorkspaceMode>('analysis')
const loading = ref(false)
const canvas = ref<FmeaCanvas | null>(null)
const completeness = ref<import('@/api/quality').FmeaCompleteness | null>(null)
const completenessLoading = ref(false)
const publishCheckVisible = ref(false)
/** 首次加载完成后才响应顶栏项目切换 */
const ready = ref(false)

const AP_TYPE: Record<string, UiTagType> = { H: 'danger', M: 'warning', L: 'success' }
const NODE_TYPES: Record<string, string[]> = {
  PFMEA: ['过程项', '过程步骤', '工作要素'],
  DFMEA: ['系统', '子系统', '零件', '特性'],
}
const ACTION_STATUS = ['未开始', '进行中', '已完成', '已取消']
const LONG_TEXT_AUTOSIZE = { minRows: 2, maxRows: 4 }
const REQUIREMENT_AUTOSIZE = { minRows: 3, maxRows: 6 }


const header = computed<FmeaHeader | null>(() => canvas.value?.header ?? null)
const userStore = useUserStore()
const canEdit = computed(() => userStore.hasPermission('fmea.edit'))
const canApprove = computed(() => userStore.hasPermission('fmea.approve'))
const published = computed(() => header.value?.status === '已发布')
/** 已发布锁定，或当前账号没有编辑权限，都按只读渲染 */
const readonly = computed(() => published.value || !canEdit.value)
const isolatePfdView = ref(true)
const selectedFlowId = ref<string | null>(null)
const activePfdId = computed(() =>
  type.value === 'PFMEA' && isolatePfdView.value ? selectedFlowId.value : null)
const rawStructures = computed(() => canvas.value?.structures ?? [])
const pfdScopedStructureIds = computed<Set<string> | null>(() => {
  if (!activePfdId.value) return null
  const ids = new Set<string>()
  const walk = (nodes: FmeaStructure[], included = false) => {
    nodes.forEach((node) => {
      const inScope = included || node.sourcePfdId === activePfdId.value
      if (inScope) ids.add(node.id)
      walk(node.children, inScope)
    })
  }
  walk(rawStructures.value)
  if (ids.size === 0) {
    rawStructures.value.filter((node) => node.parentId == null).forEach((node) => ids.add(node.id))
  }
  const byId = new Map<string, FmeaStructure>()
  const index = (nodes: FmeaStructure[]) => nodes.forEach((node) => {
    byId.set(node.id, node)
    index(node.children)
  })
  index(rawStructures.value)
  for (const id of [...ids]) {
    let parentId = byId.get(id)?.parentId
    while (parentId && ids.add(parentId)) parentId = byId.get(parentId)?.parentId
  }
  return ids
})
const structures = computed(() => {
  const ids = pfdScopedStructureIds.value
  if (!ids) return rawStructures.value
  const filter = (nodes: FmeaStructure[]): FmeaStructure[] =>
    nodes.flatMap((node) => {
      const children = filter(node.children)
      if (!ids.has(node.id) && children.length === 0) return []
      return [children.length === node.children.length ? node : { ...node, children }]
    })
  return filter(rawStructures.value)
})
const selectedStructureId = ref<string | null>(null)
const sideTreeRef = ref()
const analysisCanvasRef = ref<{
  focusStructure: (structureId: string) => Promise<void>
  focusCanvasNode: (nodeId: string) => Promise<void>
  exitFocus: () => void
} | null>(null)
const keyword = ref('')
const planDialog = ref(false)
const structureDrawerVisible = ref(false)
const inspectorDrawerVisible = ref(false)
const stepDrawerVisible = ref(false)
const relationShowFunctions = ref(true)
const relationShowFailures = ref(true)
const relationExpanded = ref(false)
const showNodeFailures = ref(true)

const WORKSPACE_MODES: { key: WorkspaceMode; label: string }[] = [
  { key: 'analysis', label: '分析树' },
  { key: 'relation', label: '关系树' },
  { key: 'risk', label: '风险分析' },
  { key: 'optimize', label: '优化措施' },
  { key: 'report', label: 'FMEA 报告' },
  { key: 'characteristics', label: '特性清单' },
  { key: 'dvp', label: 'DVP' },
]

const flattened = computed(() => {
  const result: { node: FmeaStructure; depth: number }[] = []
  const walk = (nodes: FmeaStructure[], depth: number) => {
    nodes.forEach((node) => {
      result.push({ node, depth })
      walk(node.children, depth + 1)
    })
  }
  walk(structures.value, 0)
  return result
})

const analysisObjectName = computed(() => {
  const project = projectStore.current
  const candidates = [
    project?.productName,
    project?.name,
    header.value?.title,
    flattened.value[0]?.node.name,
  ]
  return candidates
    .map((value) => value?.trim())
    .find((value) => value && value !== '过程流程图')
    || (type.value === 'PFMEA' ? '过程 FMEA 分析对象' : '产品 FMEA 分析对象')
})

const rows = computed(() => {
  const source = canvas.value?.rows ?? []
  const ids = pfdScopedStructureIds.value
  return ids ? source.filter((row) => Boolean(row.structureId && ids.has(row.structureId))) : source
})
const nodeById = computed(() => new Map(flattened.value.map((item) => [item.node.id, item.node])))
const selectedStructure = computed(() =>
  selectedStructureId.value ? nodeById.value.get(selectedStructureId.value) ?? null : null)
const selectedStructureRows = computed(() =>
  selectedStructureId.value ? rows.value.filter((row) => row.structureId === selectedStructureId.value) : [])
const rowsByStructure = computed(() => {
  const map = new Map<string, FmeaRow[]>()
  rows.value.forEach((row) => {
    if (!row.structureId) return
    const list = map.get(row.structureId) ?? []
    list.push(row)
    map.set(row.structureId, list)
  })
  return map
})

function nodeRows(id: string): FmeaRow[] {
  return rowsByStructure.value.get(id) ?? []
}

function highestAp(id: string): string {
  const list = nodeRows(id)
  if (list.some((row) => row.ap === 'H')) return 'H'
  if (list.some((row) => row.ap === 'M')) return 'M'
  return list.length ? 'L' : ''
}

function childFunctionSummary(node: FmeaStructure): string {
  return node.children
    .map((child) => child.functionDesc || child.name)
    .filter(Boolean)
    .join(' / ')
}

const selectedParent = computed(() =>
  selectedStructure.value?.parentId ? nodeById.value.get(selectedStructure.value.parentId) ?? null : null)
const parentRows = computed(() =>
  selectedParent.value ? rows.value.filter((row) => row.structureId === selectedParent.value!.id) : [])
const childGroups = computed(() => {
  const node = selectedStructure.value
  if (!node) return []
  return node.children.map((child) => ({
    node: child,
    rows: rows.value.filter((row) => row.structureId === child.id),
  }))
})

function filterStructureTree(value: string, data: FmeaStructure): boolean {
  if (!value.trim()) return true
  const needle = value.trim().toLowerCase()
  return [data.name, data.nodeType, data.functionDesc, data.requirement]
    .some((field) => String(field ?? '').toLowerCase().includes(needle))
}

function selectStructure(id: string | null) {
  selectedStructureId.value = id
}

function chooseStructure(node: FmeaStructure) {
  selectStructure(node.id)
  structureDrawerVisible.value = false
}

function openInspector() {
  if (selectedStructureId.value) inspectorDrawerVisible.value = true
  else structureDrawerVisible.value = true
}

/** 行所属结构的「结构 1/2/3」与「功能 1/2/3」：沿父链回推 */
function chainOf(structureId: string | null): FmeaStructure[] {
  const chain: FmeaStructure[] = []
  let node = structureId ? nodeById.value.get(structureId) : undefined
  let guard = 0
  while (node && guard++ < 20) {
    chain.unshift(node)
    node = node.parentId ? nodeById.value.get(node.parentId) : undefined
  }
  return chain
}

function structurePath(structureId: string | null): string {
  const chain = chainOf(structureId)
  return chain.map((node) => node.name).join(' → ')
}

function structureName(structureId: string | null): string {
  return (structureId ? nodeById.value.get(structureId)?.name : '') || '—'
}

function parentStructurePath(structureId: string | null): string {
  const chain = chainOf(structureId)
  return chain.slice(0, -1).map((node) => node.name).join(' → ')
}

function structureSubtitle(structureId: string | null): string {
  const node = structureId ? nodeById.value.get(structureId) : null
  return node?.functionDesc || node?.requirement || parentStructurePath(structureId)
    || node?.nodeType || '—'
}

const stats = computed(() => ({
  total: rows.value.length,
  high: rows.value.filter((row) => row.ap === 'H').length,
  medium: rows.value.filter((row) => row.ap === 'M').length,
  low: rows.value.filter((row) => row.ap === 'L').length,
  pending: rows.value.filter((row) => row.decisionRequired).length,
  // 只统计「写了措施但还没关」的行：空措施默认也是「未开始」，全算进来会虚高
  openActions: rows.value.filter((row) => row.actionDesc
    && row.actionStatus !== '已完成' && row.actionStatus !== '已取消').length,
}))

const riskKeyword = ref('')
const riskAp = ref('')
const riskStructureId = ref('')
const riskPage = ref(1)
const riskPageSize = ref(20)
const riskSelected = ref<string[]>([])
const riskStructureOptions = computed(() =>
  flattened.value.map((item) => ({ label: item.node.name, value: item.node.id })))

function structureAndDescendantIds(id: string): Set<string> {
  const result = new Set<string>()
  const walk = (node: FmeaStructure) => {
    result.add(node.id)
    node.children.forEach(walk)
  }
  const root = nodeById.value.get(id)
  if (root) walk(root)
  return result
}

const riskFilteredRows = computed(() => {
  const scope = riskStructureId.value ? structureAndDescendantIds(riskStructureId.value) : null
  const needle = riskKeyword.value.trim().toLowerCase()
  return rows.value.filter((row) => {
    if (riskAp.value && row.ap !== riskAp.value) return false
    if (scope && (!row.structureId || !scope.has(row.structureId))) return false
    if (!needle) return true
    const node = row.structureId ? nodeById.value.get(row.structureId) : null
    return [
      structurePath(row.structureId),
      node?.functionDesc,
      node?.requirement,
      row.feDesc,
      row.fmDesc,
      row.fcDesc,
    ].some((value) => String(value ?? '').toLowerCase().includes(needle))
  })
})

const riskPageRows = computed(() => {
  const start = (riskPage.value - 1) * riskPageSize.value
  return riskFilteredRows.value.slice(start, start + riskPageSize.value)
})

const selectedRiskRows = computed(() =>
  riskFilteredRows.value.filter((row) => riskSelected.value.includes(row.id)))

function rpn(row: FmeaRow): number {
  return row.severity * row.occurrence * row.detection
}

function sodText(severity?: number | null, occurrence?: number | null, detection?: number | null): string {
  if (severity == null || occurrence == null || detection == null) return ''
  return `S:${severity} O:${occurrence} D:${detection}`
}

function actionStatusClass(status?: string | null): string {
  if (status === '已完成') return 'status-pill--success'
  if (status === '进行中') return 'status-pill--warning'
  return 'status-pill--neutral'
}

function hasOptimization(row: FmeaRow): boolean {
  return row.decision === '降低' || Boolean(row.actionDesc) || row.actionStatus === '进行中'
}

const optimizationStatus = ref('')
const optimizationKeyword = ref('')
const optimizationPage = ref(1)
const optimizationPageSize = ref(20)
const optimizationRows = computed(() => {
  const needle = optimizationKeyword.value.trim().toLowerCase()
  return rows.value.filter((row) => {
    if (optimizationStatus.value && (row.actionStatus ?? '未开始') !== optimizationStatus.value) return false
    if (!needle) return true
    return [structurePath(row.structureId), row.fmDesc, row.actionDesc, row.actionOwner]
      .some((value) => String(value ?? '').toLowerCase().includes(needle))
  })
})
const optimizationPageRows = computed(() => {
  const start = (optimizationPage.value - 1) * optimizationPageSize.value
  return optimizationRows.value.slice(start, start + optimizationPageSize.value)
})

const CHARACTER_CATEGORIES = ['特殊特性', '关键特性', '一般特性']
const elementCategoryOptions = ref(['人', '机', '料', '法', '环'])
const functionCategoryOptions = ref(['主要功能', '辅助功能', '安全功能', '产品功能', '界面功能', '过程功能'])
const characteristicCategoryOptions = ref(['产品特性', '过程特性', '特殊特性', 'KPC', 'KCC'])
const impactScopeOptions = ref(['本厂', '下工序', '最终用户'])
const knowledgeFailureOptions = ref<string[]>([])
const characteristicListKeyword = ref('')
const characteristicCategory = ref('')

interface CharacteristicEntry {
  id: string
  charNo: string
  productName: string
  specialSymbol: string
  functionDesc: string
  characteristic: string
  requirement: string
  category: string
  ap: string
  path: string
}

const characteristicRows = computed<CharacteristicEntry[]>(() => {
  return flattened.value.flatMap(({ node }, index) => {
    const related = rows.value.filter((row) => row.structureId === node.id)
    const rowSymbols = [...new Set(related.map((row) => row.specialSymbol).filter(Boolean))].join(' / ')
    const charNos = [...new Set(related.map((row) => row.charNo).filter(Boolean))].join(' / ')
    const highest = related.some((row) => row.ap === 'H')
      ? 'H'
      : related.some((row) => row.ap === 'M') ? 'M' : related.length ? 'L' : ''
    const characteristics = node.characteristics?.length
      ? node.characteristics
      : node.requirement
        ? [{
          id: `${node.id}-legacy`,
          code: charNos || String(index + 1),
          description: '—',
          category: rowSymbols ? '特殊特性' : '一般特性',
          technicalRequirement: node.requirement,
          specialSymbol: rowSymbols,
        }]
        : []
    return characteristics.map((item) => ({
      id: item.id,
      charNo: item.code || String(index + 1),
      productName: node.name,
      specialSymbol: item.specialSymbol || rowSymbols || '—',
      functionDesc: node.functionDesc || '—',
      characteristic: item.description || '—',
      requirement: item.technicalRequirement || '—',
      category: item.category || (highest === 'H' ? '关键特性' : '一般特性'),
      ap: highest || '—',
      path: structurePath(node.id),
    }))
  }).filter((item) =>
    item.functionDesc !== '—' || item.characteristic !== '—'
      || item.requirement !== '—' || item.specialSymbol !== '—')
})

const filteredCharacteristics = computed(() => {
  const needle = characteristicListKeyword.value.trim().toLowerCase()
  return characteristicRows.value.filter((item) => {
    if (characteristicCategory.value && item.category !== characteristicCategory.value) return false
    if (!needle) return true
    return [item.charNo, item.productName, item.specialSymbol, item.functionDesc,
      item.characteristic, item.requirement, item.path]
      .some((value) => value.toLowerCase().includes(needle))
  })
})

const characteristicIdentityLabel = computed(() =>
  type.value === 'PFMEA' ? '过程步骤/工序' : '产品/部件名称')
const characteristicListPage = ref(1)
const characteristicListPageSize = ref(20)
const characteristicListPageRows = computed(() => {
  const start = (characteristicListPage.value - 1) * characteristicListPageSize.value
  return filteredCharacteristics.value.slice(start, start + characteristicListPageSize.value)
})

const dvpKeyword = ref('')
const dvpAp = ref('')
const dvpPage = ref(1)
const dvpPageSize = ref(20)
const dvpRows = computed(() => {
  const needle = dvpKeyword.value.trim().toLowerCase()
  return characteristicRows.value.filter((item) => {
    if (dvpAp.value && item.ap !== dvpAp.value) return false
    if (!needle) return true
    return [item.charNo, item.productName, item.functionDesc, item.characteristic,
      item.requirement, item.path].some((value) => value.toLowerCase().includes(needle))
  })
})
const dvpPageRows = computed(() => {
  const start = (dvpPage.value - 1) * dvpPageSize.value
  return dvpRows.value.slice(start, start + dvpPageSize.value)
})

interface ReportEntry {
  key: string
  node: FmeaStructure
  parent: FmeaStructure | null
  lowerNames: string
  row: FmeaRow | null
}

const reportHideEmpty = ref(true)
const reportIdentityLabel = computed(() =>
  type.value === 'PFMEA' ? '序号 / 过程步骤' : '序号 / 产品部件')
const reportRows = computed<ReportEntry[]>(() => {
  const result: ReportEntry[] = []
  flattened.value.forEach(({ node }) => {
    const related = rows.value.filter((row) => row.structureId === node.id)
    if (!related.length && reportHideEmpty.value) return
    const parent = node.parentId ? nodeById.value.get(node.parentId) ?? null : null
    const lowerNames = node.children.map((child) => child.name).join(' / ')
    if (!related.length) {
      result.push({ key: `node-${node.id}`, node, parent, lowerNames, row: null })
      return
    }
    related.forEach((row) => {
      result.push({ key: row.id, node, parent, lowerNames, row })
    })
  })
  return result
})

function openStep(number: number) {
  step.value = String(number)
  stepDrawerVisible.value = false
  if (number === 1) {
    planDialog.value = true
  } else if ([2, 3, 4].includes(number)) {
    mode.value = number === 4 ? 'relation' : 'analysis'
  } else if (number === 5) {
    mode.value = 'risk'
  } else if (number === 6) {
    mode.value = 'optimize'
  } else {
    mode.value = 'report'
  }
}

async function refreshCompleteness() {
  if (!projectStore.currentId) return
  completenessLoading.value = true
  try {
    completeness.value = await fmeaApi.completeness(
      projectStore.currentId, type.value, activePfdId.value,
    )
  } finally {
    completenessLoading.value = false
  }
}

async function load() {
  if (!projectStore.currentId) {
    return
  }
  loading.value = true
  try {
    canvas.value = await fmeaApi.canvas(projectStore.currentId, type.value)
    await loadPfdFlows()
    await Promise.all([refreshCompleteness(), loadProductTreeSummary()])
    if (!selectedStructureId.value || !nodeById.value.has(selectedStructureId.value)) {
      selectedStructureId.value = flattened.value[0]?.node.id ?? null
    }
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  if (!projectStore.projects.length) {
    await projectStore.load()
  }
  await load()
  await loadAiStatus()
  void loadBaseDataOptions()
  ready.value = true
})

async function loadBaseDataOptions() {
  const load = async (category: string, fallback: string[]) => {
    try {
      const items = await baseDataApi.options(category)
      return items.length ? items.map((item) => item.name) : fallback
    } catch {
      return fallback
    }
  }
  const [elements, functions, characteristics, impacts, failures] = await Promise.all([
    load('要素分类', elementCategoryOptions.value),
    load('功能类别', functionCategoryOptions.value),
    load('特性类别', characteristicCategoryOptions.value),
    load('后果分类(PFMEA)', impactScopeOptions.value),
    baseDataApi.list({ dataType: 'FAILURE', page: 1, size: 100 })
      .then((result) => result.records
        .filter((item) => !item.subCategory || item.subCategory === 'FM')
        .map((item) => item.name))
      .catch(() => []),
  ])
  elementCategoryOptions.value = elements
  functionCategoryOptions.value = functions
  characteristicCategoryOptions.value = characteristics
  impactScopeOptions.value = impacts
  knowledgeFailureOptions.value = failures
}

watch(() => projectStore.currentId, (id) => {
  if (ready.value && id) {
    resetAiFunctionDraft()
    selectedStructureId.value = null
    riskStructureId.value = ''
    load()
  }
})

watch(keyword, (value) => {
  sideTreeRef.value?.filter(value)
})

watch([riskKeyword, riskAp, riskStructureId], () => {
  riskPage.value = 1
  riskSelected.value = []
})

watch([optimizationKeyword, optimizationStatus], () => {
  optimizationPage.value = 1
})

watch([characteristicListKeyword, characteristicCategory], () => {
  characteristicListPage.value = 1
})

watch([dvpKeyword, dvpAp], () => {
  dvpPage.value = 1
})

/* ============================================================ 第 1 步 */

const planForm = reactive({
  title: '',
  planTeam: '',
  planScope: '',
  planSchedule: '',
  planTools: '',
  planTask: '',
  summary: '',
})

function syncPlanForm() {
  const target = canvas.value?.header
  Object.assign(planForm, {
    title: target?.title ?? '',
    planTeam: target?.planTeam ?? '',
    planScope: target?.planScope ?? '',
    planSchedule: target?.planSchedule ?? '',
    planTools: target?.planTools ?? '',
    planTask: target?.planTask ?? '',
    summary: target?.summary ?? '',
  })
}

watch(() => canvas.value?.header, syncPlanForm, { immediate: true, deep: true })

const savingPlan = ref(false)

async function savePlan() {
  if (!canEdit.value) return
  if (!projectStore.currentId) {
    return
  }
  savingPlan.value = true
  try {
    await fmeaApi.savePlan(projectStore.currentId, type.value, { ...planForm })
    ElMessage.success('已保存')
    await load()
    planDialog.value = false
  } finally {
    savingPlan.value = false
  }
}

/* ================================================ 第 2 步：结构分析 */

const structureDialog = ref(false)
const structureForm = reactive({
  id: null as string | null,
  parentId: null as string | null,
  productNodeId: null as string | null,
  nodeType: '过程步骤',
  name: '',
  workElementCategory: '',
  posX: null as number | null,
  posY: null as number | null,
})

function openStructure(node?: FmeaStructure, parentId?: string | null, position?: { x: number; y: number }) {
  structureForm.id = node?.id ?? null
  structureForm.parentId = node?.parentId ?? parentId ?? null
  structureForm.productNodeId = node?.productNodeId ?? null
  structureForm.nodeType = node?.nodeType ?? (structureForm.parentId
    ? NODE_TYPES[type.value][NODE_TYPES[type.value].length - 1]
    : NODE_TYPES[type.value][0])
  structureForm.name = node?.name ?? ''
  structureForm.workElementCategory = node?.workElementCategory ?? ''
  structureForm.posX = node?.posX ?? position?.x ?? null
  structureForm.posY = node?.posY ?? position?.y ?? null
  structureDialog.value = true
}

async function saveStructure() {
  if (!canEdit.value) return
  if (!structureForm.name.trim()) {
    ElMessage.warning('名称不能为空')
    return
  }
  const existing = structureForm.id ? nodeById.value.get(structureForm.id) : null
  const payload = {
    parentId: structureForm.parentId,
    nodeType: structureForm.nodeType,
    name: structureForm.name.trim(),
    // 结构弹窗不维护功能/要求；更新时原样保留，避免覆盖独立节点数据。
    functionDesc: existing?.functionDesc ?? null,
    functionCategory: existing?.functionCategory ?? null,
    requirement: existing?.requirement ?? null,
    workElementCategory: structureForm.workElementCategory,
    posX: structureForm.posX,
    posY: structureForm.posY,
  }
  if (structureForm.id) {
    await fmeaApi.updateStructure(structureForm.id, payload)
    selectedStructureId.value = structureForm.id
  } else {
    selectedStructureId.value = await fmeaApi.createStructure(projectStore.currentId!, type.value, payload)
  }
  structureDialog.value = false
  ElMessage.success('已保存')
  await load()
}

async function removeStructure(node: FmeaStructure) {
  if (!canEdit.value) return
  await ElMessageBox.confirm(`删除节点「${node.name}」？`, '提示', { type: 'warning' })
  await fmeaApi.deleteStructure(node.id)
  if (selectedStructureId.value === node.id) selectedStructureId.value = node.parentId
  ElMessage.success('已删除')
  await load()
}

/* ---------------- 独立功能 / 特性 / 分析节点弹窗 ---------------- */

type AnalysisKind = 'failureMode' | 'failureEffect' | 'failureCause' | 'preventionControl' | 'detectionControl'

interface CanvasNodeEvent {
  id: string
  kind: string
  structureId: string
  rowId?: string
  label: string
}

interface CanvasAddEvent {
  kind: 'function' | 'characteristic' | AnalysisKind
  structureId: string
  sourceRowId?: string
  label?: string
}

const functionDialog = ref(false)
const functionForm = reactive({
  structureId: '',
  description: '',
  category: '',
})

function openFunction(structureId: string) {
  const node = nodeById.value.get(structureId)
  if (!node) return
  functionForm.structureId = structureId
  functionForm.description = node.functionDesc ?? ''
  functionForm.category = node.functionCategory ?? ''
  functionDialog.value = true
}

async function saveFunction() {
  const node = nodeById.value.get(functionForm.structureId)
  if (!node) return
  if (!functionForm.description.trim()) {
    ElMessage.warning('功能描述不能为空')
    return
  }
  await fmeaApi.updateStructure(node.id, {
    parentId: node.parentId,
    nodeType: node.nodeType,
    name: node.name,
    functionDesc: functionForm.description.trim(),
    functionCategory: functionForm.category || null,
    requirement: node.requirement,
    workElementCategory: node.workElementCategory,
    posX: node.posX,
    posY: node.posY,
  })
  functionDialog.value = false
  ElMessage.success('功能已保存')
  await load()
}

function openAddCharacteristic(structureId: string, legacyDescription = '') {
  if (!nodeById.value.get(structureId)) return
  characteristicLibraryScope.value = type.value === 'PFMEA' ? 'PROCESS' : 'PRODUCT'
  characteristicOwnerId.value = structureId
  characteristicTab.value = legacyDescription ? 'new' : 'library'
  characteristicKeyword.value = ''
  characteristicPage.value = 1
  characteristicLibrary.value = []
  characteristicSelected.value = []
  Object.assign(characteristicNew, {
    description: legacyDescription,
    category: '',
    technicalRequirement: '',
    specialSymbol: '',
    saveToLibrary: false,
  })
  characteristicDialog.value = true
  void loadCharacteristicLibrary()
}

interface SelectedCharacteristic extends FmeaCharacteristicPayload {
  key: string
  saveToLibrary?: boolean
  scopeType?: 'PRODUCT' | 'PROCESS'
}

const characteristicDialog = ref(false)
const characteristicOwnerId = ref('')
const characteristicOwner = computed(() =>
  characteristicOwnerId.value ? nodeById.value.get(characteristicOwnerId.value) ?? null : null)
const characteristicTab = ref<'library' | 'new'>('library')
const characteristicKeyword = ref('')
const characteristicPage = ref(1)
const characteristicPageSize = ref(10)
const characteristicLibraryLoading = ref(false)
const characteristicLibraryTotal = ref(0)
const characteristicLibrary = ref<FmeaCharacteristicLibraryItem[]>([])
const characteristicLibrarySelection = ref<FmeaCharacteristicLibraryItem[]>([])
const characteristicSelected = ref<SelectedCharacteristic[]>([])
const characteristicLibraryScope = ref<'PRODUCT' | 'PROCESS'>(
  type.value === 'PFMEA' ? 'PROCESS' : 'PRODUCT',
)
const characteristicNew = reactive({
  description: '',
  category: '',
  technicalRequirement: '',
  specialSymbol: '',
  saveToLibrary: false,
})

async function loadCharacteristicLibrary() {
  characteristicLibraryLoading.value = true
  try {
    const result = await fmeaApi.characteristicLibrary({
      projectId: projectStore.currentId ?? undefined,
      scopeType: characteristicLibraryScope.value,
      keyword: characteristicKeyword.value.trim() || undefined,
      page: characteristicPage.value,
      size: characteristicPageSize.value,
    })
    characteristicLibrary.value = result.records
    characteristicLibraryTotal.value = result.total
    characteristicLibrarySelection.value = []
  } finally {
    characteristicLibraryLoading.value = false
  }
}

function changeCharacteristicLibraryScope() {
  characteristicPage.value = 1
  void loadCharacteristicLibrary()
}

function addLibraryCharacteristic(item: FmeaCharacteristicLibraryItem) {
  if (characteristicSelected.value.some((entry) => entry.libraryId === item.id)) return
  characteristicSelected.value.push({
    key: `library-${item.id}-${Date.now()}`,
    libraryId: item.id,
    code: item.code ?? '',
    description: item.description,
    category: item.category ?? '',
    technicalRequirement: item.technicalRequirement ?? '',
    specialSymbol: item.specialSymbol ?? '',
  })
}

function addSelectedLibraryCharacteristics() {
  characteristicLibrarySelection.value.forEach(addLibraryCharacteristic)
}

function onCharacteristicSelectionChange(rows: FmeaCharacteristicLibraryItem[]) {
  characteristicLibrarySelection.value = rows
}

function stageNewCharacteristic() {
  if (!characteristicNew.description.trim()) {
    ElMessage.warning('请填写特性描述')
    return
  }
  characteristicSelected.value.push({
    key: `new-${Date.now()}-${characteristicSelected.value.length}`,
    description: characteristicNew.description.trim(),
    category: characteristicNew.category,
    technicalRequirement: characteristicNew.technicalRequirement,
    specialSymbol: characteristicNew.specialSymbol,
    saveToLibrary: characteristicNew.saveToLibrary,
    scopeType: characteristicLibraryScope.value,
  })
  Object.assign(characteristicNew, {
    description: '',
    category: '',
    technicalRequirement: '',
    specialSymbol: '',
    saveToLibrary: false,
  })
}

function removeSelectedCharacteristic(index: number) {
  characteristicSelected.value.splice(index, 1)
}

async function saveCharacteristicBatch() {
  if (!characteristicOwnerId.value || !characteristicSelected.value.length) {
    ElMessage.warning('请先选择或新建至少一条特性')
    return
  }
  const payload: FmeaCharacteristicPayload[] = []
  for (const item of characteristicSelected.value) {
    let libraryId = item.libraryId
    if (item.saveToLibrary && !libraryId) {
      libraryId = await fmeaApi.createCharacteristicLibrary(projectStore.currentId, {
        scopeType: item.scopeType ?? characteristicLibraryScope.value,
        code: item.code,
        description: item.description,
        category: item.category,
        technicalRequirement: item.technicalRequirement,
        specialSymbol: item.specialSymbol,
      })
    }
    payload.push({ ...item, libraryId })
  }
  await fmeaApi.addCharacteristics(characteristicOwnerId.value, payload)
  characteristicDialog.value = false
  ElMessage.success(`已添加 ${payload.length} 条特性`)
  await load()
}

const characteristicEditDialog = ref(false)
const editingCharacteristic = ref<FmeaCharacteristic | null>(null)
const characteristicEditForm = reactive({
  description: '',
  category: '',
  technicalRequirement: '',
  specialSymbol: '',
})
const characteristicPickerVisible = ref(false)
const characteristicPickerLoading = ref(false)
const characteristicPickerKeyword = ref('')
const characteristicPickerRows = ref<FmeaCharacteristicLibraryItem[]>([])

function openCharacteristicEdit(structureId: string, characteristicId: string) {
  const node = nodeById.value.get(structureId)
  const item = node?.characteristics?.find((entry) => entry.id === characteristicId)
  if (!item) return
  editingCharacteristic.value = item
  Object.assign(characteristicEditForm, {
    description: item.description,
    category: item.category ?? '',
    technicalRequirement: item.technicalRequirement ?? '',
    specialSymbol: item.specialSymbol ?? '',
  })
  characteristicEditDialog.value = true
}

async function saveCharacteristicEdit() {
  if (!editingCharacteristic.value) return
  if (!characteristicEditForm.description.trim()) {
    ElMessage.warning('特性描述不能为空')
    return
  }
  await fmeaApi.updateCharacteristic(editingCharacteristic.value.id, {
    libraryId: editingCharacteristic.value.libraryId,
    code: editingCharacteristic.value.code ?? undefined,
    description: characteristicEditForm.description.trim(),
    category: characteristicEditForm.category,
    technicalRequirement: characteristicEditForm.technicalRequirement,
    specialSymbol: characteristicEditForm.specialSymbol,
  })
  characteristicEditDialog.value = false
  ElMessage.success('特性已保存')
  await load()
}

async function openCharacteristicReplacement() {
  characteristicPickerVisible.value = true
  characteristicPickerKeyword.value = ''
  await loadCharacteristicReplacement()
}

async function loadCharacteristicReplacement() {
  characteristicPickerLoading.value = true
  try {
    const result = await fmeaApi.characteristicLibrary({
      projectId: projectStore.currentId ?? undefined,
      scopeType: characteristicLibraryScope.value,
      keyword: characteristicPickerKeyword.value.trim() || undefined,
      page: 1,
      size: 50,
    })
    characteristicPickerRows.value = result.records
  } finally {
    characteristicPickerLoading.value = false
  }
}

function selectCharacteristicReplacement(item: FmeaCharacteristicLibraryItem) {
  editingCharacteristic.value = {
    ...(editingCharacteristic.value as FmeaCharacteristic),
    libraryId: item.id,
    code: item.code ?? null,
    description: item.description,
    category: item.category ?? null,
    technicalRequirement: item.technicalRequirement ?? null,
    specialSymbol: item.specialSymbol ?? null,
  }
  Object.assign(characteristicEditForm, {
    description: item.description,
    category: item.category ?? '',
    technicalRequirement: item.technicalRequirement ?? '',
    specialSymbol: item.specialSymbol ?? '',
  })
  characteristicPickerVisible.value = false
}

async function removeCharacteristic(item: FmeaCharacteristic) {
  if (!item.id) return
  await ElMessageBox.confirm('删除该特性？', '提示', { type: 'warning' })
  await fmeaApi.deleteCharacteristic(item.id)
  ElMessage.success('特性已删除')
  await load()
}

const analysisDialog = ref(false)
const analysisKind = ref<AnalysisKind>('failureMode')
const analysisEditingId = ref<string | null>(null)
const analysisSourceRowId = ref<string | undefined>()
const analysisQuickPick = ref('')
const analysisForm = reactive({
  structureId: '',
  description: '',
  severity: 5 as number | null,
  occurrence: 5 as number | null,
  detection: 5 as number | null,
  impactScope: '',
  causeCategory: '',
})

const ANALYSIS_TITLES: Record<AnalysisKind, string> = {
  failureMode: '失效模式 FM',
  failureEffect: '失效后果 FE',
  failureCause: '失效原因 FC',
  preventionControl: '预防措施 PC',
  detectionControl: '探测措施 DC',
}

const analysisTitle = computed(() => ANALYSIS_TITLES[analysisKind.value])
const failureModeOptions = computed(() => [...new Set(
  [
    ...rows.value
      .map((row) => row.fmDesc)
      .filter((value): value is string => Boolean(value?.trim())),
    ...knowledgeFailureOptions.value,
  ],
)])

function pickFailureMode(value: string) {
  analysisQuickPick.value = value
  analysisForm.description = value
}

function openAnalysisNode(kind: AnalysisKind, structureId: string, rowId?: string, sourceRowId?: string) {
  const source = sourceRowId ? rows.value.find((row) => row.id === sourceRowId) : undefined
  const row = rowId ? rows.value.find((item) => item.id === rowId) : source
  analysisKind.value = kind
  analysisEditingId.value = rowId ?? null
  analysisSourceRowId.value = sourceRowId
  analysisForm.structureId = structureId
  analysisForm.description = row
    ? String(kind === 'failureMode' ? row.fmDesc ?? ''
      : kind === 'failureEffect' ? row.feDesc ?? ''
        : kind === 'failureCause' ? row.fcDesc ?? ''
          : kind === 'preventionControl' ? row.pcDesc ?? '' : row.dcDesc ?? '')
    : ''
  analysisForm.severity = row?.severity ?? (kind === 'failureEffect' ? 5 : null)
  analysisForm.occurrence = row?.occurrence ?? (kind === 'preventionControl' ? 5 : null)
  analysisForm.detection = row?.detection ?? (kind === 'detectionControl' ? 5 : null)
  analysisForm.impactScope = row?.impactScope ?? ''
  analysisForm.causeCategory = row?.causeCategory ?? ''
  analysisQuickPick.value = kind === 'failureMode' ? analysisForm.description : ''
  analysisDialog.value = true
}

async function saveAnalysisNode() {
  if (!analysisForm.structureId || !analysisForm.description.trim()) {
    ElMessage.warning('描述不能为空')
    return
  }
  const payload: FmeaAnalysisNodePayload = {
    structureId: analysisForm.structureId,
    sourceRowId: analysisSourceRowId.value,
    kind: analysisKind.value,
    description: analysisForm.description.trim(),
    severity: analysisForm.severity,
    occurrence: analysisForm.occurrence,
    detection: analysisForm.detection,
    impactScope: analysisForm.impactScope || undefined,
    causeCategory: analysisForm.causeCategory || undefined,
  }
  if (analysisEditingId.value) {
    await fmeaApi.updateAnalysisNode(analysisEditingId.value, payload)
  } else {
    await fmeaApi.createAnalysisNode(payload)
  }
  analysisDialog.value = false
  ElMessage.success(`${analysisTitle.value}已保存`)
  await load()
}

function editCanvasNode(node: CanvasNodeEvent) {
  if (node.kind === 'structure') {
    const structure = nodeById.value.get(node.structureId)
    if (structure) openStructure(structure)
    return
  }
  if (node.kind === 'function') {
    openFunction(node.structureId)
    return
  }
  if (node.kind === 'characteristic') {
    const id = node.id.replace(/^characteristic:/, '')
    if (id.includes(':')) {
      openAddCharacteristic(node.structureId, node.label === '特性 / 要求未填写' ? '' : node.label)
      return
    }
    openCharacteristicEdit(node.structureId, id)
    return
  }
  if (node.rowId) {
    openAnalysisNode(node.kind as AnalysisKind, node.structureId, node.rowId)
  }
}

function addCanvasNode(node: CanvasAddEvent) {
  if (node.kind === 'function') openFunction(node.structureId)
  else if (node.kind === 'characteristic') openAddCharacteristic(node.structureId)
  else openAnalysisNode(node.kind, node.structureId, undefined, node.sourceRowId)
}

async function deleteCanvasNode(node: CanvasNodeEvent) {
  if (node.kind === 'function') {
    const structure = nodeById.value.get(node.structureId)
    if (!structure) return
    await ElMessageBox.confirm('清空当前结构节点的功能？', '提示', { type: 'warning' })
    await fmeaApi.updateStructure(structure.id, {
      parentId: structure.parentId,
      nodeType: structure.nodeType,
      name: structure.name,
      functionDesc: null,
      functionCategory: null,
      requirement: structure.requirement,
      workElementCategory: structure.workElementCategory,
      posX: structure.posX,
      posY: structure.posY,
    })
    ElMessage.success('功能已清空')
    await load()
  } else if (node.kind === 'characteristic') {
    const structure = nodeById.value.get(node.structureId)
    const item = structure?.characteristics?.find(
      (entry) => `characteristic:${entry.id}` === node.id)
    if (item) await removeCharacteristic(item)
  }
}

/* --------------------------- PFMEA：从 PFD 映射 --------------------------- */

/* --------------------------- PFMEA：从 PFD 映射 --------------------------- */

const pfdFlows = ref<PfdFlow[]>([])
const currentPfdName = computed(() =>
  pfdFlows.value.find((flow) => flow.id === activePfdId.value)?.name ?? '')

async function loadPfdFlows() {
  if (!projectStore.currentId || type.value !== 'PFMEA') {
    pfdFlows.value = []
    selectedFlowId.value = null
    return
  }
  const flows = await pfdApi.flows(projectStore.currentId, 'PROCESS')
  pfdFlows.value = flows
  if (!selectedFlowId.value || !flows.some((flow) => flow.id === selectedFlowId.value)) {
    selectedFlowId.value = flows[0]?.id ?? null
  }
}

const mapping = ref(false)

async function mapFromPfd() {
  if (!canEdit.value) return
  if (!projectStore.currentId || !selectedFlowId.value) {
    ElMessage.warning('请先选择一张过程流程图')
    return
  }
  const preview = await fmeaApi.previewStructureFromPfd(projectStore.currentId, selectedFlowId.value)
  const syncMode = await choosePfdSyncMode(preview)
  if (!syncMode) return
  mapping.value = true
  try {
    const result = await fmeaApi.structureFromPfd(projectStore.currentId, selectedFlowId.value, syncMode)
    ElMessage.success(
      `映射完成：同步 ${result.updated} 道、新增 ${result.inserted} 道、移除旧工序 ${result.removed} 道`
        + (result.keptObsolete ? `，保留含分析的旧工序 ${result.keptObsolete} 道` : ''),
    )
    await load()
  } finally {
    mapping.value = false
  }
}

function onTypeChange(value: string | number | boolean | undefined) {
  if (value !== 'DFMEA' && value !== 'PFMEA') return
  type.value = value
  resetAiFunctionDraft()
  step.value = '1'
  mode.value = 'analysis'
  selectedStructureId.value = null
  riskStructureId.value = ''
  load()
}

watch([selectedFlowId, isolatePfdView, type], () => {
  if (!selectedStructureId.value || !nodeById.value.has(selectedStructureId.value)) {
    selectedStructureId.value = flattened.value[0]?.node.id ?? null
  }
  if (riskStructureId.value && !nodeById.value.has(riskStructureId.value)) {
    riskStructureId.value = ''
  }
  if (ready.value && !loading.value) void refreshCompleteness()
})

/* --------------------------- DFMEA：引用产品结构树 --------------------------- */

const productTreeCount = ref(0)
const productTreeLoading = ref(false)
const productTreeMapping = ref(false)

function countTree(nodes: import('@/api/product').ProductNode[]): number {
  return nodes.reduce((sum, node) => sum + 1 + countTree(node.children ?? []), 0)
}

async function loadProductTreeSummary() {
  if (!projectStore.currentId || type.value !== 'DFMEA') {
    productTreeCount.value = 0
    return
  }
  productTreeLoading.value = true
  try {
    productTreeCount.value = countTree(await productApi.tree(projectStore.currentId))
  } finally {
    productTreeLoading.value = false
  }
}

async function mapFromProductTree() {
  if (!canEdit.value || !projectStore.currentId) return
  if (!productTreeCount.value) {
    ElMessage.warning('产品结构树为空，请先到产品结构树页面识别或维护')
    return
  }
  await ElMessageBox.confirm(
    '把产品结构树的完整层级引用到 DFMEA；已有来源产品节点的结构会跳过，重复点击不会复制。继续？',
    '引用产品结构树', { type: 'warning' },
  )
  productTreeMapping.value = true
  try {
    const result = await fmeaApi.structureFromProductTree(projectStore.currentId)
    ElMessage.success(
      `引用完成：新增 ${result.inserted} 个节点，跳过 ${result.skipped}（产品树共 ${result.nodes} 个）`,
    )
    await load()
  } finally {
    productTreeMapping.value = false
  }
}

/* --------------------------- AI 配置状态 --------------------------- */

const aiConfigured = ref(false)
const aiProvider = ref<'OPENAI_COMPATIBLE' | 'OLLAMA'>('OPENAI_COMPATIBLE')

async function loadAiStatus() {
  try {
    const status = await aiApi.status()
    aiConfigured.value = status.configured
    aiProvider.value = status.provider
  } catch {
    aiConfigured.value = false
  }
}

/* ================================================ 第 3 步：功能分析 */

/**
 * 功能分析不单独行内编辑：与结构分析共用同一个节点编辑弹窗，
 * 点「编辑」直接打开结构节点弹窗（类型 / 名称 / 功能 / 要求）。
 *
 * 「AI 推荐功能」按 AIAG-VDA 2.3 生成草稿：功能 = 动词 + 名词，
 * 要求 = 可测量指标。草稿逐条人工确认并点「应用」后才写回节点。
 */
const aiFunctionDialog = ref(false)
const aiFunctionBusy = ref(false)
const aiFunctionNodeId = ref('')
const aiFunctionRequest = ref(0)
const aiFunctionCandidates = ref<AiFunctionCandidate[]>([])
const aiFunctionModel = ref('')
const aiFunctionWarnings = ref<string[]>([])

const aiFunctionNode = computed(() =>
  aiFunctionNodeId.value ? nodeById.value.get(aiFunctionNodeId.value) ?? null : null)

/** 切换项目/类型时丢弃未应用的草稿，避免把旧节点的候选写到新节点 */
function resetAiFunctionDraft() {
  aiFunctionRequest.value += 1
  aiFunctionDialog.value = false
  aiFunctionCandidates.value = []
  aiFunctionModel.value = ''
  aiFunctionWarnings.value = []
}

/** 与本行节点一一对应：不再弹节点下拉，避免选错元素 */
function openAiFunctions(node: FmeaStructure) {
  if (!canEdit.value || !projectStore.currentId) return
  if (!aiConfigured.value) {
    ElMessage.warning('AI 未配置，请管理员到「系统管理 → AI 配置」启用并填写模型')
    return
  }
  aiFunctionRequest.value += 1
  aiFunctionNodeId.value = node.id
  aiFunctionCandidates.value = []
  aiFunctionModel.value = ''
  aiFunctionWarnings.value = []
  aiFunctionDialog.value = true
}

async function generateAiFunctions() {
  if (!projectStore.currentId || !aiFunctionNodeId.value) return
  const requestId = ++aiFunctionRequest.value
  const key = `${projectStore.currentId}|${type.value}|${aiFunctionNodeId.value}`
  aiFunctionBusy.value = true
  try {
    const result = await aiApi.suggestFunctions(
      projectStore.currentId, type.value, aiFunctionNodeId.value,
    )
    // 切换项目/类型/节点或关闭弹窗后，丢弃迟到的旧响应
    if (requestId !== aiFunctionRequest.value || !aiFunctionDialog.value) return
    if (`${result.projectId}|${result.type}|${result.structureId}` !== key) return
    aiFunctionCandidates.value = result.candidates.map((candidate) => ({ ...candidate }))
    aiFunctionModel.value = result.model
    aiFunctionWarnings.value = result.warnings ?? []
  } catch {
    // 请求工具已显示失败原因；保留弹窗与已生成候选
  } finally {
    if (requestId === aiFunctionRequest.value) aiFunctionBusy.value = false
  }
}

/** 应用单条候选：只写功能描述，要求/特性由独立节点维护。 */
async function applyAiFunction(candidate: AiFunctionCandidate) {
  const node = aiFunctionNode.value
  if (!node || aiFunctionBusy.value) return
  const functionDesc = candidate.functionDesc.trim()
  if (!functionDesc) {
    ElMessage.warning('功能不能为空：请写成“动词 + 名词”')
    return
  }
  if (node.functionDesc) {
    try {
      await ElMessageBox.confirm(
        `将覆盖「${node.name}」现有的功能描述。已有特性/要求不会被改动，是否继续？`,
        '应用 AI 功能',
        { type: 'warning' },
      )
    } catch {
      return
    }
  }
  aiFunctionBusy.value = true
  try {
    await fmeaApi.updateStructure(node.id, {
      parentId: node.parentId ?? null,
      nodeType: node.nodeType,
      name: node.name,
      functionDesc,
      functionCategory: node.functionCategory,
      requirement: node.requirement,
      workElementCategory: node.workElementCategory,
      posX: node.posX ?? null,
      posY: node.posY ?? null,
    })
    aiFunctionDialog.value = false
    ElMessage.success(`已写回「${node.name}」的功能描述，请人工复核`)
    await load()
  } catch {
    // 请求工具已显示失败原因；失败时不关闭弹窗，保留用户编辑内容
  } finally {
    aiFunctionBusy.value = false
  }
}

/* ============================================ 第 4–6 步：分析行 */

/* AI 候选失效：只生成草稿，用户勾选、编辑并填写 S/O/D 后才批量保存 */
type AiCandidateDraft = AiFailureCandidate & {
  selected: boolean
  severity: number | null
  occurrence: number | null
  detection: number | null
}

const aiCandidateDialog = ref(false)
const aiCandidateBusy = ref(false)
const aiCandidateStructureId = ref('')
const aiCandidateRequest = ref(0)
const aiCandidates = ref<AiCandidateDraft[]>([])
const aiCandidateModel = ref('')
const aiCandidateWarnings = ref<string[]>([])

function openAiCandidates() {
  if (!canEdit.value || !projectStore.currentId) return
  if (!flattened.value.length) {
    ElMessage.warning('请先在「结构分析」建立 FMEA 结构节点')
    return
  }
  aiCandidateStructureId.value = selectedStructureId.value ?? flattened.value[0]?.node.id ?? ''
  aiCandidates.value = []
  aiCandidateWarnings.value = []
  aiCandidateModel.value = ''
  aiCandidateDialog.value = true
}

async function generateAiCandidates() {
  if (!projectStore.currentId || !aiCandidateStructureId.value) {
    ElMessage.warning('请先选择一个结构节点')
    return
  }
  const requestId = ++aiCandidateRequest.value
  const key = `${projectStore.currentId}|${type.value}|${aiCandidateStructureId.value}`
  aiCandidateBusy.value = true
  try {
    const result = await aiApi.suggestFailureCandidates(
      projectStore.currentId, type.value, aiCandidateStructureId.value,
    )
    // 切换项目/类型/节点或关闭弹窗后，丢弃迟到的旧响应
    if (requestId !== aiCandidateRequest.value || !aiCandidateDialog.value) return
    if (`${result.projectId}|${result.type}|${result.structureId}` !== key) return
    aiCandidates.value = result.candidates.map((candidate) => ({
      ...candidate,
      selected: true,
      severity: null,
      occurrence: null,
      detection: null,
    }))
    aiCandidateModel.value = result.model
    aiCandidateWarnings.value = result.warnings ?? []
  } catch {
    // 请求工具已显示失败原因；保留当前弹窗和已生成内容
  } finally {
    if (requestId === aiCandidateRequest.value) aiCandidateBusy.value = false
  }
}

async function saveAiCandidates() {
  if (!projectStore.currentId || aiCandidateBusy.value) return
  const selected = aiCandidates.value.filter((candidate) => candidate.selected)
  if (!selected.length) {
    ElMessage.warning('请至少勾选一条候选')
    return
  }
  for (const candidate of selected) {
    if (!candidate.fcDesc.trim()) {
      ElMessage.warning('每条选中的候选都必须填写失效原因 FC')
      return
    }
    if (!candidate.severity || !candidate.occurrence || !candidate.detection) {
      ElMessage.warning('请为每条选中的候选填写 S/O/D')
      return
    }
  }
  const rows: FmeaRowPayload[] = selected.map((candidate) => ({
    structureId: aiCandidateStructureId.value,
    feDesc: candidate.feDesc.trim(),
    fmDesc: candidate.fmDesc.trim(),
    fcDesc: candidate.fcDesc.trim(),
    pcDesc: candidate.pcDesc.trim(),
    dcDesc: candidate.dcDesc.trim(),
    severity: candidate.severity as number,
    occurrence: candidate.occurrence as number,
    detection: candidate.detection as number,
    remark: candidate.rationale.trim() ? `AI 推荐理由：${candidate.rationale.trim()}` : undefined,
  }))
  aiCandidateBusy.value = true
  try {
    const result = await fmeaApi.createRowsBulk(projectStore.currentId, type.value, rows)
    aiCandidateDialog.value = false
    ElMessage.success(`已保存 ${result.created} 条 AI 候选，需人工复核后发布`)
    await load()
  } catch {
    // 请求工具已显示失败原因；失败时不关闭弹窗，保留用户编辑内容
  } finally {
    aiCandidateBusy.value = false
  }
}

const optimizationDialog = ref(false)
const optimizationTarget = ref<FmeaRow | null>(null)
const optimizationForm = reactive({
  actionDesc: '',
  actionOwner: '',
  actionDue: null as string | null,
  actionStatus: '未开始',
  actionTaken: '',
  actionDoneAt: null as string | null,
  postSeverity: null as number | null,
  postOccurrence: null as number | null,
  postDetection: null as number | null,
  decision: '',
  decisionNote: '',
  remark: '',
})

function openOptimization(row: FmeaRow) {
  optimizationTarget.value = row
  Object.assign(optimizationForm, {
    decision: row?.decision ?? '',
    decisionNote: row?.decisionNote ?? '',
    actionDesc: row?.actionDesc ?? '',
    actionOwner: row?.actionOwner ?? '',
    actionDue: row?.actionDue ?? null,
    actionStatus: row?.actionStatus ?? '未开始',
    actionTaken: row?.actionTaken ?? '',
    actionDoneAt: row?.actionDoneAt ?? null,
    postSeverity: row?.postSeverity ?? null,
    postOccurrence: row?.postOccurrence ?? null,
    postDetection: row?.postDetection ?? null,
    remark: row?.remark ?? '',
  })
  optimizationDialog.value = true
}

function openAnalysisRowNode(row: FmeaRow, kind: AnalysisKind) {
  if (!row.structureId) {
    ElMessage.warning('该分析行未绑定结构节点')
    return
  }
  openAnalysisNode(kind, row.structureId, row.id)
}

function selectOptimizationRow() {
  mode.value = 'risk'
  ElMessage.info('请选择一条风险分析行，再点击“编辑优化措施”')
}

function deleteStructureById(id: string) {
  const node = nodeById.value.get(id)
  if (node) void removeStructure(node)
}

function deleteRowById(id: string) {
  const row = rows.value.find((item) => item.id === id)
  if (row) void removeRow(row)
}

function showNetwork(kind: 'function' | 'failure') {
  mode.value = 'relation'
  relationShowFunctions.value = kind === 'function'
  relationShowFailures.value = kind === 'failure'
}

async function saveOptimization() {
  const row = optimizationTarget.value
  if (!canEdit.value || !row) return
  if (!optimizationForm.actionDesc.trim()) {
    ElMessage.warning('优化措施不能为空')
    return
  }
  const postScores = [
    optimizationForm.postSeverity,
    optimizationForm.postOccurrence,
    optimizationForm.postDetection,
  ]
  if (postScores.some(Boolean) && postScores.some((value) => !value)) {
    ElMessage.warning('措施后 S/O/D 必须三项同时填写')
    return
  }
  if (row.ap === 'H' && !optimizationForm.decision) {
    ElMessage.warning('AP=高 时必须给出处置决定（降低 / 接受 / 转移）')
    return
  }
  await fmeaApi.updateRow(row.id, rowPayload(row, {
    actionDesc: optimizationForm.actionDesc.trim(),
    actionOwner: optimizationForm.actionOwner.trim(),
    actionDue: optimizationForm.actionDue,
    actionStatus: optimizationForm.actionStatus,
    actionTaken: optimizationForm.actionTaken.trim(),
    actionDoneAt: optimizationForm.actionDoneAt,
    postSeverity: optimizationForm.postSeverity,
    postOccurrence: optimizationForm.postOccurrence,
    postDetection: optimizationForm.postDetection,
    decision: optimizationForm.decision,
    decisionNote: optimizationForm.decisionNote,
    remark: optimizationForm.remark,
  }))
  optimizationDialog.value = false
  ElMessage.success('优化措施已保存，风险分析 AP 已刷新')
  await load()
}

async function removeRow(row: FmeaRow) {
  if (!canEdit.value) return
  await ElMessageBox.confirm('确定删除该分析行？', '提示', { type: 'warning' })
  await fmeaApi.deleteRow(row.id)
  ElMessage.success('已删除')
  await load()
}

/** 行内快速调整措施状态：优化页签最常用 */
function rowPayload(row: FmeaRow, overrides: Partial<FmeaRowPayload> = {}): FmeaRowPayload {
  return {
    structureId: row.structureId ?? '',
    feDesc: row.feDesc ?? undefined,
    impactScope: row.impactScope ?? undefined,
    fmDesc: row.fmDesc ?? undefined,
    fcDesc: row.fcDesc ?? '',
    causeCategory: row.causeCategory ?? undefined,
    pcDesc: row.pcDesc ?? undefined,
    dcDesc: row.dcDesc ?? undefined,
    severity: row.severity,
    occurrence: row.occurrence,
    detection: row.detection,
    decision: row.decision ?? undefined,
    decisionNote: row.decisionNote ?? undefined,
    charNo: row.charNo ?? undefined,
    specialSymbol: row.specialSymbol ?? undefined,
    actionDesc: row.actionDesc ?? undefined,
    actionOwner: row.actionOwner ?? undefined,
    actionDue: row.actionDue,
    actionStatus: row.actionStatus ?? undefined,
    actionTaken: row.actionTaken ?? undefined,
    actionDoneAt: row.actionDoneAt,
    postSeverity: row.postSeverity,
    postOccurrence: row.postOccurrence,
    postDetection: row.postDetection,
    remark: row.remark ?? undefined,
    ...overrides,
  }
}

async function setActionStatus(row: FmeaRow, status: string) {
  if (!canEdit.value) return
  await fmeaApi.updateRow(row.id, rowPayload(row, { actionStatus: status }))
  ElMessage.success(`措施状态已改为「${status}」`)
  await load()
}

async function markForOptimization(row: FmeaRow) {
  if (readonly.value) return
  await fmeaApi.updateRow(row.id, rowPayload(row, {
    decision: '降低',
    actionStatus: row.actionStatus ?? '未开始',
  }))
  ElMessage.success('已标记为降低风险，可在「优化措施」中安排责任人')
  await load()
}

async function markSelectedForOptimization() {
  if (readonly.value || !selectedRiskRows.value.length) return
  await ElMessageBox.confirm(
    `将 ${selectedRiskRows.value.length} 条分析行标记为“降低风险”？`,
    '标记优化',
    { type: 'warning' },
  )
  for (const row of selectedRiskRows.value) {
    await fmeaApi.updateRow(row.id, rowPayload(row, {
      decision: '降低',
      actionStatus: row.actionStatus ?? '未开始',
    }))
  }
  ElMessage.success(`已标记 ${selectedRiskRows.value.length} 条，可在「优化措施」中继续维护`)
  riskSelected.value = []
  await load()
}

function onRiskSelectionChange(selection: FmeaRow[]) {
  riskSelected.value = selection.map((row) => row.id)
}

/* ================================================ 第 7 步：结果 */

async function publish() {
  if (!canApprove.value || !projectStore.currentId) return
  await refreshCompleteness()
  publishCheckVisible.value = true
}

async function confirmPublish() {
  if (!canApprove.value || !completeness.value?.publishable) return
  await fmeaApi.publish(projectStore.currentId!, type.value, activePfdId.value)
  publishCheckVisible.value = false
  ElMessage.success('已发布')
  await load()
}

async function withdraw() {
  if (!canApprove.value) return
  await fmeaApi.withdraw(projectStore.currentId!, type.value)
  ElMessage.success('已撤回为草稿')
  await load()
}

/** 后端返回 ISO 时间串，页面上只留到分钟 */
const exporting = ref(false)

async function exportExcel() {
  if (!projectStore.currentId) {
    return
  }
  exporting.value = true
  try {
    await fmeaApi.exportExcel(projectStore.currentId, type.value)
    ElMessage.success('已导出七步法标准表（含 AP 矩阵 / SOD 准则 / 数据页）')
  } catch (error) {
    ElMessage.error((error as Error).message || '导出失败')
  } finally {
    exporting.value = false
  }
}

function openPlan() {
  syncPlanForm()
  planDialog.value = true
}

function completenessCount(item: FmeaCompletenessStep): string {
  if (item.number === 6 && item.total === 0) return '0 / 0（无需优化）'
  return `${item.completed} / ${item.total}`
}

function checkActionLabel(number: number): string {
  if (number === 1) return '去填写'
  if (number === 2) return '去查看'
  if (number === 3 || number === 4) return '去定位'
  if (number === 5 || number === 6) return '去处理'
  if (number === 7) return '去完善'
  return ''
}

async function goCheckTarget(target: { structureId: string; name: string }) {
  publishCheckVisible.value = false
  mode.value = 'analysis'
  selectedStructureId.value = target.structureId
  await nextTick()
  await analysisCanvasRef.value?.focusStructure(target.structureId)
}

async function handleCheckAction(item: FmeaCompletenessStep) {
  if (item.number === 1) {
    publishCheckVisible.value = false
    openPlan()
    return
  }
  if (item.number === 2) {
    publishCheckVisible.value = false
    mode.value = 'analysis'
    return
  }
  if (item.number === 3 || item.number === 4) {
    const target = item.targets?.[0]
    if (target) await goCheckTarget(target)
    else {
      publishCheckVisible.value = false
      mode.value = 'analysis'
    }
    return
  }
  publishCheckVisible.value = false
  if (item.number === 5) mode.value = 'risk'
  else if (item.number === 6) mode.value = 'optimize'
  else if (item.number === 7) mode.value = 'report'
}

function openDvp() {
  router.push({ path: '/apqp/gate', query: { phase: '2' } })
}

function exportCharacteristics() {
  const head = ['特性编号', characteristicIdentityLabel.value, '特殊属性值',
    '功能', '特性', '技术要求', '特性分类', 'AP', '结构路径']
  const escape = (value: string) => `"${value.replace(/"/g, '""')}"`
  const lines = [
    head.map(escape).join(','),
    ...filteredCharacteristics.value.map((item) =>
      [
        item.charNo,
        item.productName,
        item.specialSymbol,
        item.functionDesc,
        item.characteristic,
        item.requirement,
        item.category,
        item.ap,
        item.path,
      ].map(escape).join(',')),
  ]
  const blob = new Blob([`\ufeff${lines.join('\r\n')}`], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `${type.value}_特性清单.csv`
  link.click()
  URL.revokeObjectURL(url)
  ElMessage.success(`已导出 ${filteredCharacteristics.value.length} 条特性`)
}
</script>

<template>
  <div class="fmea-workbench print-landscape">
    <div class="workbench-head">
      <div class="workbench-title">
        <div class="eyebrow">FMEA 工作台</div>
        <h1>{{ header?.title || `${type} 产品与过程风险分析` }}</h1>
      </div>
      <div class="page-actions">
        <span class="compact-stats">
          <b class="high">{{ stats.high }}</b>高
          <b class="medium">{{ stats.medium }}</b>中
          <b class="low">{{ stats.low }}</b>低
        </span>
        <el-radio-group :model-value="type" @change="onTypeChange">
          <el-radio-button value="DFMEA">DFMEA</el-radio-button>
          <el-radio-button value="PFMEA">PFMEA</el-radio-button>
        </el-radio-group>
        <el-tag :type="published ? 'success' : canEdit ? 'info' : 'warning'" effect="plain">
          {{ header?.status ?? '草稿' }}{{ !canEdit ? ' · 只读' : '' }}
        </el-tag>
        <el-button @click="stepDrawerVisible = true">七步进度</el-button>
        <el-button :loading="exporting" @click="exportExcel">导出</el-button>
        <el-button v-if="!published && canApprove" type="primary" @click="publish">发布</el-button>
        <el-button v-else-if="published && canApprove" @click="withdraw">撤回</el-button>
      </div>
    </div>

    <nav class="workspace-nav">
      <button v-for="item in WORKSPACE_MODES" :key="item.key" class="mode-button"
              :class="{ active: mode === item.key }" @click="mode = item.key">
        <span>{{ item.label }}</span>
      </button>
    </nav>

    <div class="workbench-content" v-loading="loading">
      <main class="view-area">
        <template v-if="mode === 'analysis'">
          <div class="view-toolbar">
            <el-button size="small" @click="structureDrawerVisible = true">结构导航</el-button>
            <el-button size="small" :disabled="!selectedStructure" @click="openInspector">节点详情</el-button>
            <span v-if="selectedStructure" class="focus-inline">
              <strong>{{ selectedStructure.name }}</strong>
              <small>{{ selectedStructure.nodeType }}</small>
              <el-tag v-if="highestAp(selectedStructure.id)" size="small"
                      :type="AP_TYPE[highestAp(selectedStructure.id)]" effect="plain">
                AP {{ highestAp(selectedStructure.id) }}
              </el-tag>
            </span>
            <span class="toolbar-divider" />
            <template v-if="type === 'DFMEA'">
              <span class="muted">产品结构树 {{ productTreeCount }} 个节点</span>
              <el-button size="small" plain :loading="productTreeMapping"
                         :disabled="readonly || productTreeLoading || !productTreeCount"
                         @click="mapFromProductTree">
                引用产品结构
              </el-button>
            </template>
            <template v-else>
              <el-select v-model="selectedFlowId" size="small" clearable placeholder="选择过程流程图"
                         style="width: 230px">
                <el-option v-for="flow in pfdFlows" :key="flow.id"
                           :label="`${flow.name}（${flow.version}）`" :value="flow.id" />
              </el-select>
              <el-checkbox v-model="isolatePfdView" size="small" :disabled="!selectedFlowId"
                           title="只展示当前流程图对应的 PFMEA 分析树与风险数据">
                仅显示当前流程图
              </el-checkbox>
              <el-button size="small" plain :loading="mapping" :disabled="readonly || !selectedFlowId"
                         @click="mapFromPfd">
                映射 PFD 工序
              </el-button>
            </template>
            <span class="toolbar-divider" />
            <el-button v-if="!readonly && type === 'PFMEA'" size="small"
                       :disabled="!selectedStructure" @click="openStructure(undefined, selectedStructure!.id)">
              新增下级
            </el-button>
            <el-button v-if="!readonly && selectedStructure" size="small" type="primary" plain
                       @click="openAnalysisNode('failureMode', selectedStructure.id)">
              新增失效模式
            </el-button>
            <el-button v-if="!readonly && selectedStructure" size="small" plain
                       @click="openFunction(selectedStructure.id)">
              {{ selectedStructure.functionDesc ? '编辑功能' : '新增功能' }}
            </el-button>
            <el-button v-if="!readonly && selectedStructure" size="small" plain
                       @click="openAddCharacteristic(selectedStructure.id)">
              添加特性
            </el-button>
            <span class="toolbar-spacer" />
            <el-switch v-model="showNodeFailures" size="small" active-text="显示失效" />
          </div>
          <FmeaAnalysisCanvas ref="analysisCanvasRef"
                              :structures="structures" :rows="rows" :selected-id="selectedStructureId"
                              :root-label="analysisObjectName"
                              :readonly="readonly" :show-failures="showNodeFailures"
                              @select="selectStructure" @edit="openStructure"
                              @edit-node="editCanvasNode"
                              @add-node="addCanvasNode"
                              @delete-canvas-node="deleteCanvasNode"
                              @delete-node="deleteStructureById"
                              @delete-row="deleteRowById"
                              @show-network="showNetwork"
                              @add-child="(node: FmeaStructure) => openStructure(undefined, node.id)"
                              @add-row="(node: FmeaStructure) => openAnalysisNode('failureMode', node.id)" />
        </template>

        <template v-else-if="mode === 'relation'">
          <div class="view-toolbar">
            <el-button size="small" @click="structureDrawerVisible = true">选择结构</el-button>
            <el-checkbox v-model="relationShowFunctions">显示功能</el-checkbox>
            <el-checkbox v-model="relationShowFailures">显示失效</el-checkbox>
            <el-button size="small" @click="relationExpanded = !relationExpanded">
              {{ relationExpanded ? '收起' : '展开全部' }}
            </el-button>
            <span class="toolbar-divider" />
            <el-button size="small" @click="load()">刷新</el-button>
            <span class="muted">以当前聚焦对象为中心查看上级 FE 与下级 FC</span>
          </div>
          <div v-if="selectedStructure" class="relation-grid">
            <section class="relation-column">
              <header>
                <div><small>上级</small><strong>聚焦对象的失效影响 FE</strong></div>
                <el-button link type="primary" @click="relationExpanded = !relationExpanded">
                  {{ relationExpanded ? '收起' : '展开' }}
                </el-button>
              </header>
              <div class="relation-scroll">
                <div v-if="selectedParent" class="relation-group">
                  <button class="relation-node" @click="selectStructure(selectedParent.id)">
                    <el-tag size="small" effect="plain">{{ selectedParent.nodeType }}</el-tag>
                    {{ selectedParent.name }}
                  </button>
                  <div v-if="relationShowFunctions" class="relation-function">
                    {{ selectedParent.functionDesc || '功能未填写' }}
                    <span>{{ selectedParent.requirement || '要求未填写' }}</span>
                  </div>
                  <template v-if="relationShowFailures">
                    <div v-for="row in (relationExpanded ? parentRows : parentRows.slice(0, 4))" :key="row.id"
                         class="failure-item" @click="openAnalysisRowNode(row, 'failureEffect')">
                      <span class="failure-dot fe" />
                      <span>{{ row.feDesc || row.fmDesc || '失效影响未填写' }}</span>
                      <el-tag :type="AP_TYPE[row.ap]" size="small" effect="plain">{{ row.ap }}</el-tag>
                    </div>
                  </template>
                </div>
                <el-empty v-else description="该层级没有上级对象" :image-size="54" />
              </div>
            </section>

            <section class="relation-column focus-column">
              <header>
                <div><small>聚焦层级</small><strong>{{ selectedStructure.name }}</strong></div>
                <el-tag size="small" :type="AP_TYPE[highestAp(selectedStructure.id)]" effect="plain">
                  {{ highestAp(selectedStructure.id) || '—' }}
                </el-tag>
              </header>
              <div class="relation-scroll">
                <div v-if="relationShowFunctions" class="focus-functions">
                  <div class="relation-function strong">
                    {{ selectedStructure.functionDesc || '功能未填写' }}
                    <span>{{ selectedStructure.requirement || '要求未填写' }}</span>
                  </div>
                </div>
                <template v-if="relationShowFailures">
                  <div v-for="row in (relationExpanded ? selectedStructureRows : selectedStructureRows.slice(0, 8))"
                       :key="row.id" class="focus-failure" @click="openAnalysisRowNode(row, 'failureMode')">
                    <div>
                      <span class="failure-dot fm" />
                      <strong>{{ row.fmDesc || '失效模式未填写' }}</strong>
                    </div>
                    <p>{{ row.feDesc || '失效影响未填写' }}</p>
                    <el-tag :type="AP_TYPE[row.ap]" size="small" effect="plain">AP {{ row.ap }}</el-tag>
                  </div>
                  <el-empty v-if="!selectedStructureRows.length" description="当前节点还没有失效分析"
                            :image-size="54" />
                </template>
              </div>
            </section>

            <section class="relation-column">
              <header>
                <div><small>下级</small><strong>聚焦对象的失效原因 FC</strong></div>
                <el-button link type="primary" @click="relationExpanded = !relationExpanded">
                  {{ relationExpanded ? '收起' : '展开' }}
                </el-button>
              </header>
              <div class="relation-scroll">
                <div v-for="group in (relationExpanded ? childGroups : childGroups.slice(0, 5))"
                     :key="group.node.id" class="relation-group">
                  <button class="relation-node" @click="selectStructure(group.node.id)">
                    <el-tag size="small" effect="plain">{{ group.node.nodeType }}</el-tag>
                    {{ group.node.name }}
                  </button>
                  <div v-if="relationShowFunctions" class="relation-function">
                    {{ group.node.functionDesc || '功能未填写' }}
                    <span>{{ group.node.requirement || '要求未填写' }}</span>
                  </div>
                  <template v-if="relationShowFailures">
                    <div v-for="row in (relationExpanded ? group.rows : group.rows.slice(0, 3))" :key="row.id"
                         class="failure-item" @click="openAnalysisRowNode(row, 'failureCause')">
                      <span class="failure-dot fc" />
                      <span>{{ row.fcDesc || row.fmDesc || '失效原因未填写' }}</span>
                      <el-tag :type="AP_TYPE[row.ap]" size="small" effect="plain">{{ row.ap }}</el-tag>
                    </div>
                  </template>
                </div>
                <el-empty v-if="!childGroups.length" description="当前对象没有下级节点" :image-size="54" />
              </div>
            </section>
          </div>
          <el-empty v-else description="请先从左侧结构树选择聚焦对象" :image-size="80" />
        </template>

        <template v-else-if="mode === 'risk'">
          <div class="table-page">
            <div class="view-toolbar table-toolbar">
              <el-input v-model="riskKeyword" size="small" clearable placeholder="搜索功能、失效模式或原因"
                        style="width: 260px" />
              <el-select v-model="riskStructureId" size="small" clearable filterable placeholder="全部结构"
                         style="width: 210px">
                <el-option v-for="item in riskStructureOptions" :key="item.value"
                           :label="item.label" :value="item.value" />
              </el-select>
              <el-select v-model="riskAp" size="small" clearable placeholder="全部 AP" style="width: 110px">
                <el-option label="高" value="H" />
                <el-option label="中" value="M" />
                <el-option label="低" value="L" />
              </el-select>
              <el-button v-if="!readonly" size="small" type="primary" plain
                         :disabled="!selectedRiskRows.length" @click="markSelectedForOptimization">
                标记优化（{{ selectedRiskRows.length }}）
              </el-button>
              <span class="toolbar-spacer" />
              <span class="muted">AP 为风险判定主口径；RPN 仅作兼容参考</span>
            </div>
            <div class="table-card">
              <el-table :data="riskPageRows" row-key="id" border size="small" class="data-table risk-table"
                        @selection-change="onRiskSelectionChange">
                <el-table-column v-if="!readonly" type="selection" width="44" align="center"
                                 class-name="compact-col" />
                <el-table-column label="序号" width="56" align="center" class-name="compact-col">
                  <template #default="{ $index }">
                    <span class="row-index num">{{ (riskPage - 1) * riskPageSize + $index + 1 }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="结构 / 功能要求" min-width="170">
                  <template #default="{ row }">
                    <el-tooltip :content="structurePath(row.structureId) || '—'"
                                placement="top" :show-after="300">
                      <div class="structure-cell">
                        <strong>{{ structureName(row.structureId) }}</strong>
                        <small>{{ structureSubtitle(row.structureId) }}</small>
                      </div>
                    </el-tooltip>
                  </template>
                </el-table-column>
                <el-table-column prop="fmDesc" label="失效模式 FM" min-width="145" show-overflow-tooltip />
                <el-table-column prop="feDesc" label="失效后果 FE" min-width="145" show-overflow-tooltip />
                <el-table-column prop="severity" label="S" width="50" align="center" class-name="compact-col" />
                <el-table-column prop="occurrence" label="O" width="50" align="center" class-name="compact-col" />
                <el-table-column prop="detection" label="D" width="50" align="center" class-name="compact-col" />
                <el-table-column label="AP" width="58" align="center" class-name="compact-col">
                  <template #default="{ row }">
                    <ApBadge :value="row.ap" />
                  </template>
                </el-table-column>
                <el-table-column label="RPN" width="58" align="center" class-name="compact-col">
                  <template #default="{ row }">{{ rpn(row) }}</template>
                </el-table-column>
                <el-table-column label="处置 / 措施" width="96" align="center" class-name="compact-col">
                  <template #default="{ row }">
                    <span v-if="hasOptimization(row)"
                          class="status-pill status-pill--info">
                      {{ row.decision === '降低' ? '降低风险' : row.actionStatus || '已标记' }}
                    </span>
                    <span v-else-if="row.decisionRequired"
                          class="status-pill status-pill--danger">待处置</span>
                    <span v-else class="muted">—</span>
                  </template>
                </el-table-column>
                <el-table-column v-if="!readonly" label="操作" width="176"
                                 align="center" class-name="compact-col">
                  <template #default="{ row }">
                    <div class="row-actions">
                      <el-button link type="primary" size="small"
                                 @click="markForOptimization(row)">标记优化</el-button>
                      <el-dropdown trigger="click">
                        <el-button link type="primary" size="small">编辑节点</el-button>
                        <template #dropdown>
                          <el-dropdown-menu>
                            <el-dropdown-item @click="openAnalysisRowNode(row, 'failureMode')">
                              失效模式 FM
                            </el-dropdown-item>
                            <el-dropdown-item @click="openAnalysisRowNode(row, 'failureEffect')">
                              失效后果 FE
                            </el-dropdown-item>
                            <el-dropdown-item @click="openAnalysisRowNode(row, 'failureCause')">
                              失效原因 FC
                            </el-dropdown-item>
                            <el-dropdown-item @click="openAnalysisRowNode(row, 'preventionControl')">
                              预防措施 PC
                            </el-dropdown-item>
                            <el-dropdown-item @click="openAnalysisRowNode(row, 'detectionControl')">
                              探测措施 DC
                            </el-dropdown-item>
                          </el-dropdown-menu>
                        </template>
                      </el-dropdown>
                      <el-button link type="danger" size="small" @click="removeRow(row)">删除</el-button>
                    </div>
                  </template>
                </el-table-column>
              </el-table>
              <el-pagination v-model:current-page="riskPage" v-model:page-size="riskPageSize"
                             :total="riskFilteredRows.length" :page-sizes="[10, 20, 50, 100]"
                             layout="total, sizes, prev, pager, next, jumper" class="table-pager" />
            </div>
          </div>
        </template>

        <template v-else-if="mode === 'optimize'">
          <div class="table-page">
            <div class="view-toolbar table-toolbar">
              <el-input v-model="optimizationKeyword" size="small" clearable
                        placeholder="搜索结构、失效模式、措施或责任人" style="width: 280px" />
              <el-select v-model="optimizationStatus" size="small" clearable placeholder="全部状态"
                         style="width: 130px">
                <el-option v-for="status in ACTION_STATUS" :key="status" :label="status" :value="status" />
              </el-select>
              <span class="toolbar-spacer" />
              <span class="muted">共 {{ optimizationRows.length }} 条</span>
              <el-button v-if="!readonly" size="small" type="primary" plain @click="selectOptimizationRow">
                从风险分析选择
              </el-button>
            </div>
            <div class="table-card">
              <el-table :data="optimizationPageRows" row-key="id" border size="small"
                        class="data-table optimize-table">
                <el-table-column label="序号" width="56" align="center" class-name="compact-col">
                  <template #default="{ $index }">
                    <span class="row-index num">{{ (optimizationPage - 1) * optimizationPageSize + $index + 1 }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="结构 / 功能要求" min-width="140">
                  <template #default="{ row }">
                    <el-tooltip :content="structurePath(row.structureId) || '—'"
                                placement="top" :show-after="300">
                      <div class="structure-cell">
                        <strong>{{ structureName(row.structureId) }}</strong>
                        <small>{{ structureSubtitle(row.structureId) }}</small>
                      </div>
                    </el-tooltip>
                  </template>
                </el-table-column>
                <el-table-column prop="fmDesc" label="失效模式 FM" min-width="120" show-overflow-tooltip />
                <el-table-column label="当前风险" width="150" align="center" class-name="compact-col">
                  <template #default="{ row }">
                    <div class="risk-cell">
                      <span class="risk-score num">
                        {{ sodText(row.severity, row.occurrence, row.detection) || '—' }}
                      </span>
                      <ApBadge :value="row.ap" />
                    </div>
                  </template>
                </el-table-column>
                <el-table-column prop="actionDesc" label="建议措施" min-width="110" show-overflow-tooltip>
                  <template #default="{ row }">
                    <span v-if="row.actionDesc">{{ row.actionDesc }}</span>
                    <span v-else class="muted">尚未制定措施</span>
                  </template>
                </el-table-column>
                <el-table-column prop="actionOwner" label="责任人" width="72" align="center"
                                 class-name="compact-col" show-overflow-tooltip />
                <el-table-column prop="actionDue" label="目标日期" width="98" align="center"
                                 class-name="compact-col" />
                <el-table-column label="状态" width="92" align="center" class-name="compact-col">
                  <template #default="{ row }">
                    <el-dropdown v-if="!readonly" trigger="click"
                                 @command="(value: string) => setActionStatus(row, value)">
                      <button type="button" class="status-pill status-pill--button"
                              :class="actionStatusClass(row.actionStatus)">
                        {{ row.actionStatus ?? '未开始' }}
                        <span class="status-pill__caret" aria-hidden="true" />
                      </button>
                      <template #dropdown>
                        <el-dropdown-menu>
                          <el-dropdown-item v-for="status in ACTION_STATUS" :key="status"
                                            :command="status">{{ status }}</el-dropdown-item>
                        </el-dropdown-menu>
                      </template>
                    </el-dropdown>
                    <span v-else class="status-pill"
                          :class="actionStatusClass(row.actionStatus)">
                      {{ row.actionStatus ?? '未开始' }}
                    </span>
                  </template>
                </el-table-column>
                <el-table-column label="措施后风险" width="150" align="center" class-name="compact-col">
                  <template #default="{ row }">
                    <div v-if="sodText(row.postSeverity, row.postOccurrence, row.postDetection)"
                         class="risk-cell">
                      <span class="risk-score num">
                        {{ sodText(row.postSeverity, row.postOccurrence, row.postDetection) }}
                      </span>
                      <ApBadge :value="row.postAp" />
                    </div>
                    <span v-else class="muted">未重评</span>
                  </template>
                </el-table-column>
                <el-table-column v-if="!readonly" label="操作" width="94" align="center" class-name="compact-col">
                  <template #default="{ row }">
                    <div class="row-actions">
                      <el-button link type="primary" size="small" @click="openOptimization(row)">
                        编辑措施
                      </el-button>
                    </div>
                  </template>
                </el-table-column>
              </el-table>
              <el-pagination v-model:current-page="optimizationPage" v-model:page-size="optimizationPageSize"
                             :total="optimizationRows.length" :page-sizes="[10, 20, 50, 100]"
                             layout="total, sizes, prev, pager, next, jumper" class="table-pager" />
            </div>
          </div>
        </template>

        <template v-else-if="mode === 'report'">
          <div class="table-page">
            <div class="view-toolbar table-toolbar">
              <el-button size="small" @click="openPlan">策划与准备</el-button>
              <el-switch v-model="reportHideEmpty" active-text="隐藏无分析行结构" />
              <span class="toolbar-spacer" />
              <el-tag effect="plain">{{ type }} 报告</el-tag>
              <el-tag :type="published ? 'success' : 'info'" effect="plain">{{ header?.status ?? '草稿' }}</el-tag>
              <el-button size="small" :loading="exporting" @click="exportExcel">导出标准表</el-button>
            </div>
            <div class="table-card report-card">
              <div class="report-table-shell">
                <el-table :data="reportRows" row-key="key" border size="small" class="report-table"
                          max-height="calc(100vh - 280px)"
                          scrollbar-always-on
                          @row-click="(entry: ReportEntry) => entry.row && openAnalysisRowNode(entry.row, 'failureMode')">
                <el-table-column :label="reportIdentityLabel" width="220" fixed="left">
                  <template #default="{ row, $index }">
                    <el-tooltip :content="structurePath(row.node.id) || row.node.name"
                                placement="top" :show-after="300">
                      <div class="structure-cell">
                        <div class="identity-line">
                          <span class="row-index num">{{ $index + 1 }}</span>
                          <strong>{{ row.node.name }}</strong>
                        </div>
                        <small>{{ row.node.functionDesc || row.node.requirement || row.node.nodeType }}</small>
                      </div>
                    </el-tooltip>
                  </template>
                </el-table-column>
                <el-table-column label="第二步：结构分析" align="center"
                                 label-class-name="report-step report-step-structure">
                  <el-table-column label="上级产品" min-width="180">
                    <template #default="{ row }">
                      <span>{{ row.parent?.name || '—' }}</span>
                    </template>
                  </el-table-column>
                  <el-table-column label="下级产品" min-width="180">
                    <template #default="{ row }">{{ row.lowerNames || '—' }}</template>
                  </el-table-column>
                </el-table-column>
                <el-table-column label="第三步：功能分析" align="center"
                                 label-class-name="report-step report-step-function">
                  <el-table-column label="上级功能要求" min-width="220">
                    <template #default="{ row }">
                      <div class="stacked-text">
                        <strong>{{ row.parent?.functionDesc || '—' }}</strong>
                        <small v-if="row.parent?.requirement">{{ row.parent.requirement }}</small>
                      </div>
                    </template>
                  </el-table-column>
                  <el-table-column label="当前功能要求" min-width="230">
                    <template #default="{ row }">
                      <div class="stacked-text">
                        <strong>{{ row.node.functionDesc || '—' }}</strong>
                        <small v-if="row.node.requirement">{{ row.node.requirement }}</small>
                      </div>
                    </template>
                  </el-table-column>
                  <el-table-column label="下级功能要求" min-width="230">
                    <template #default="{ row }">{{ childFunctionSummary(row.node) || '—' }}</template>
                  </el-table-column>
                </el-table-column>
                <el-table-column label="第四步：失效分析" align="center"
                                 label-class-name="report-step report-step-failure">
                  <el-table-column prop="row.feDesc" label="失效影响 FE" min-width="200" />
                  <el-table-column prop="row.fmDesc" label="失效模式 FM" min-width="200" />
                  <el-table-column prop="row.fcDesc" label="失效原因 FC" min-width="200" />
                </el-table-column>
                <el-table-column label="第五步：风险分析" align="center"
                                 label-class-name="report-step report-step-risk">
                  <el-table-column prop="row.pcDesc" label="预防控制 PC" min-width="210" />
                  <el-table-column prop="row.dcDesc" label="探测控制 DC" min-width="210" />
                  <el-table-column prop="row.severity" label="S" width="60" align="center" />
                  <el-table-column prop="row.occurrence" label="O" width="60" align="center" />
                  <el-table-column prop="row.detection" label="D" width="60" align="center" />
                  <el-table-column label="AP" width="68" align="center">
                    <template #default="{ row }">
                      <ApBadge :value="row.row?.ap" />
                    </template>
                  </el-table-column>
                  <el-table-column label="RPN" width="68" align="center">
                    <template #default="{ row }">{{ row.row ? rpn(row.row) : '—' }}</template>
                  </el-table-column>
                </el-table-column>
                <el-table-column label="第六步：优化" align="center"
                                 label-class-name="report-step report-step-optimize">
                  <el-table-column prop="row.actionDesc" label="建议措施" min-width="220" />
                  <el-table-column label="状态" width="110">
                    <template #default="{ row }">
                      <span v-if="row.row?.actionStatus" class="status-pill"
                            :class="actionStatusClass(row.row.actionStatus)">
                        {{ row.row.actionStatus }}
                      </span>
                      <span v-else class="muted">—</span>
                    </template>
                  </el-table-column>
                  <el-table-column label="措施后 S/O/D" width="150" align="center">
                    <template #default="{ row }">
                      {{ sodText(row.row?.postSeverity, row.row?.postOccurrence, row.row?.postDetection) || '—' }}
                    </template>
                  </el-table-column>
                  <el-table-column label="措施后 AP" width="90" align="center">
                    <template #default="{ row }">
                      <ApBadge :value="row.row?.postAp" />
                    </template>
                  </el-table-column>
                </el-table-column>
                </el-table>
              </div>
            </div>
          </div>
        </template>

        <template v-else-if="mode === 'characteristics'">
          <div class="table-page">
            <div class="view-toolbar table-toolbar">
              <el-select v-model="characteristicCategory" size="small" clearable placeholder="全部特性分类"
                         style="width: 160px">
                <el-option v-for="option in CHARACTER_CATEGORIES" :key="option"
                           :label="option" :value="option" />
              </el-select>
              <el-input v-model="characteristicListKeyword" size="small" clearable
                        :placeholder="`搜索特性编号、${characteristicIdentityLabel}、功能或技术要求`"
                        style="width: 320px" />
              <span class="toolbar-spacer" />
              <span class="muted">共 {{ filteredCharacteristics.length }} 条特性</span>
              <el-button size="small" @click="exportCharacteristics">导出清单</el-button>
            </div>
            <div class="table-card">
              <el-table :data="characteristicListPageRows" row-key="id" border size="small"
                        class="data-table characteristic-table" scrollbar-always-on>
                <el-table-column prop="charNo" label="特性编号" width="100" />
                <el-table-column prop="productName" :label="characteristicIdentityLabel"
                                 min-width="180" show-overflow-tooltip />
                <el-table-column prop="specialSymbol" label="特殊属性值" width="120" />
                <el-table-column prop="functionDesc" label="功能" min-width="200" show-overflow-tooltip />
                <el-table-column label="特性 / 技术要求" min-width="260">
                  <template #default="{ row }">
                    <div class="stacked-text">
                      <strong>{{ row.characteristic }}</strong>
                      <small v-if="row.requirement && row.requirement !== '—'">{{ row.requirement }}</small>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column prop="category" label="特性分类" width="110">
                  <template #default="{ row }">
                    <span class="status-pill"
                          :class="row.category === '特殊特性' ? 'status-pill--danger' : row.category === '关键特性' ? 'status-pill--warning' : 'status-pill--neutral'">
                      {{ row.category }}
                    </span>
                  </template>
                </el-table-column>
                <el-table-column label="最高 AP" width="90" align="center">
                  <template #default="{ row }">
                    <ApBadge :value="row.ap" />
                  </template>
                </el-table-column>
                <el-table-column prop="path" label="结构路径" min-width="220" show-overflow-tooltip />
              </el-table>
              <el-pagination v-model:current-page="characteristicListPage"
                             v-model:page-size="characteristicListPageSize"
                             :total="filteredCharacteristics.length" :page-sizes="[10, 20, 50, 100]"
                             layout="total, sizes, prev, pager, next, jumper" class="table-pager" />
            </div>
          </div>
        </template>

        <template v-else>
          <div class="table-page">
            <div class="view-toolbar table-toolbar">
              <el-input v-model="dvpKeyword" size="small" clearable
                        :placeholder="`搜索特性编号、${characteristicIdentityLabel}或技术要求`"
                        style="width: 320px" />
              <el-select v-model="dvpAp" size="small" clearable placeholder="全部 AP" style="width: 110px">
                <el-option label="高" value="H" />
                <el-option label="中" value="M" />
                <el-option label="低" value="L" />
              </el-select>
              <span class="toolbar-spacer" />
              <span class="muted">共 {{ dvpRows.length }} 条 DVP 验证输入</span>
              <el-button size="small" type="primary" plain @click="openDvp">打开 P2-02 DVP&R</el-button>
            </div>
            <div class="table-card">
              <el-table :data="dvpPageRows" row-key="id" border size="small"
                        class="data-table dvp-table"
                        scrollbar-always-on>
                <el-table-column prop="charNo" label="特性编号" width="100" />
                <el-table-column prop="productName" :label="characteristicIdentityLabel"
                                 min-width="180" show-overflow-tooltip />
                <el-table-column prop="functionDesc" label="功能" min-width="200" show-overflow-tooltip />
                <el-table-column label="特性 / 技术要求" min-width="280">
                  <template #default="{ row }">
                    <div class="stacked-text">
                      <strong>{{ row.characteristic }}</strong>
                      <small v-if="row.requirement && row.requirement !== '—'">{{ row.requirement }}</small>
                    </div>
                  </template>
                </el-table-column>
                <el-table-column label="最高 AP" width="90" align="center">
                  <template #default="{ row }">
                    <ApBadge :value="row.ap" />
                  </template>
                </el-table-column>
                <el-table-column prop="path" label="结构路径" min-width="240" show-overflow-tooltip />
                <el-table-column label="操作" width="120" align="center">
                  <template #default>
                    <div class="row-actions">
                      <el-button link type="primary" size="small" @click="openDvp">打开 DVP&R</el-button>
                    </div>
                  </template>
                </el-table-column>
              </el-table>
              <el-pagination v-model:current-page="dvpPage" v-model:page-size="dvpPageSize"
                             :total="dvpRows.length" :page-sizes="[10, 20, 50, 100]"
                             layout="total, sizes, prev, pager, next, jumper" class="table-pager" />
            </div>
          </div>
        </template>
      </main>
    </div>

    <el-drawer v-model="stepDrawerVisible" title="七步法进度" size="360px">
      <div class="step-drawer" v-loading="completenessLoading">
        <div v-if="activePfdId" class="check-scope">
          当前流程图：<strong>{{ currentPfdName || '未命名流程图' }}</strong>
        </div>
        <button v-for="item in completeness?.steps ?? []" :key="item.number"
                class="step-drawer-item" :class="{ complete: item.complete }"
                @click="openStep(item.number)">
          <span class="step-no">{{ item.number }}</span>
          <span class="step-name">{{ item.name }}</span>
          <span class="step-count">{{ completenessCount(item) }}</span>
        </button>
        <p v-if="stats.pending" class="drawer-hint">{{ stats.pending }} 行 AP 高风险仍待处置。</p>
      </div>
    </el-drawer>

    <el-drawer v-model="structureDrawerVisible" title="结构导航" size="380px">
      <div class="drawer-structure">
        <el-input v-model="keyword" size="small" clearable placeholder="搜索名称 / 功能 / 要求" />
        <div class="tree-scroll drawer-tree">
          <el-tree ref="sideTreeRef" :data="structures" node-key="id"
                   :props="{ label: 'name', children: 'children' }"
                   :filter-node-method="filterStructureTree"
                   default-expand-all highlight-current
                   :current-node-key="selectedStructureId ?? undefined"
                   empty-text="还没有结构节点"
                   @node-click="chooseStructure">
            <template #default="{ data }">
              <div class="side-tree-node">
                <div class="side-tree-line">
                  <span class="tree-name">{{ data.name }}</span>
                  <el-tag v-if="nodeRows(data.id).length" size="small" effect="plain">
                    {{ nodeRows(data.id).length }}
                  </el-tag>
                </div>
                <div class="side-tree-meta">
                  <span>{{ data.nodeType }}</span>
                  <span v-if="data.functionDesc">{{ data.functionDesc }}</span>
                </div>
              </div>
            </template>
          </el-tree>
        </div>
        <div class="side-footer">
          <el-button v-if="!readonly" size="small" :disabled="structures.length > 0" @click="openStructure()">
            新建根节点
          </el-button>
          <el-button v-if="type === 'DFMEA'" size="small" @click="router.push('/tools/product-tree')">
            产品结构树
          </el-button>
        </div>
      </div>
    </el-drawer>

    <el-drawer v-model="inspectorDrawerVisible" title="节点详情" size="420px">
      <template v-if="selectedStructure">
        <div class="inspector-head">
          <div>
            <el-tag size="small">{{ selectedStructure.nodeType }}</el-tag>
            <h3>{{ selectedStructure.name }}</h3>
            <p>{{ chainOf(selectedStructure.id).map((item) => item.name).join(' / ') }}</p>
          </div>
        </div>
        <div v-if="!readonly" class="inspector-actions">
          <el-button size="small" @click="openStructure(selectedStructure)">编辑</el-button>
          <el-button v-if="type === 'PFMEA'" size="small"
                     @click="openStructure(undefined, selectedStructure.id)">新增下级</el-button>
          <el-button size="small" type="primary" plain
                     @click="openAnalysisNode('failureMode', selectedStructure.id)">新增失效模式</el-button>
          <el-button v-if="!readonly" size="small" plain
                     @click="openAnalysisNode('preventionControl', selectedStructure.id)">预防 PC</el-button>
          <el-button v-if="!readonly" size="small" plain
                     @click="openAnalysisNode('detectionControl', selectedStructure.id)">探测 DC</el-button>
          <el-button v-if="type === 'PFMEA'" size="small" type="danger" plain
                     @click="removeStructure(selectedStructure)">删除</el-button>
        </div>
        <section class="inspector-section">
          <label>功能</label>
          <p>{{ selectedStructure.functionDesc || '功能未填写' }}</p>
          <label>要求</label>
          <p>{{ selectedStructure.requirement || '要求未填写' }}</p>
        </section>
        <section class="inspector-section">
          <div class="inspector-section-title">
            <span>失效与风险</span>
            <el-tag v-if="highestAp(selectedStructure.id)" :type="AP_TYPE[highestAp(selectedStructure.id)]"
                    size="small" effect="dark">
              AP {{ highestAp(selectedStructure.id) }}
            </el-tag>
          </div>
          <div v-for="row in selectedStructureRows" :key="row.id" class="inspector-row"
               @click="openAnalysisRowNode(row, 'failureMode')">
            <span class="failure-dot fm" />
            <div>
              <strong>{{ row.fmDesc || '失效模式未填写' }}</strong>
              <small>{{ row.fcDesc || '失效原因未填写' }}</small>
            </div>
            <el-tag :type="AP_TYPE[row.ap]" size="small" effect="plain">{{ row.ap }}</el-tag>
          </div>
          <el-empty v-if="!selectedStructureRows.length" description="尚未录入失效分析" :image-size="46" />
        </section>
        <div class="inspector-footer">
          <el-button size="small" :disabled="readonly || !aiConfigured" @click="openAiFunctions(selectedStructure)">
            AI 推荐功能
          </el-button>
          <el-button size="small" :disabled="readonly || !aiConfigured" @click="openAiCandidates">
            AI 推荐失效
          </el-button>
        </div>
      </template>
    </el-drawer>

    <el-dialog v-model="planDialog" title="规划与准备（第 1 步 / 5T）" width="760px">
      <el-form label-width="112px" :disabled="readonly">
        <el-form-item label="分析对象">
          <el-input v-model="planForm.title" placeholder="如 RMLE(C) 精密超低阻固定电阻器" />
        </el-form-item>
        <el-form-item label="团队">
          <el-input v-model="planForm.planTeam" type="textarea" :rows="2"
                    placeholder="跨职能成员：设计 / 工艺 / 质量 / 设备 / 生产" />
        </el-form-item>
        <el-form-item label="分析范围">
          <el-input v-model="planForm.planScope" type="textarea" :rows="3"
                    placeholder="明确包含与不包含的产品、结构、工序和边界" />
        </el-form-item>
        <el-form-item label="进度安排">
          <el-input v-model="planForm.planSchedule" placeholder="各分析阶段的计划日期" />
        </el-form-item>
        <el-form-item label="任务与目标">
          <el-input v-model="planForm.planTask" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="使用工具">
          <el-input v-model="planForm.planTools" placeholder="结构树 / 功能网 / 框图 / AP 矩阵 / AI 辅助" />
        </el-form-item>
        <el-form-item label="结论与遗留风险">
          <el-input v-model="planForm.summary" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="planDialog = false">取消</el-button>
        <el-button type="primary" :loading="savingPlan" :disabled="readonly" @click="savePlan">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="publishCheckVisible"
               :title="activePfdId ? `发布前检查 · ${currentPfdName || '当前流程图'}` : '发布前检查'"
               width="880px">
      <div v-if="activePfdId" class="check-scope">
        本次检查仅统计当前流程图及其下级分析，不包含其他 PFD。
      </div>
      <el-alert :type="completeness?.publishable ? 'success' : 'error'" :closable="false" show-icon>
        <template #title>{{ completeness?.publishable ? '检查通过，可以发布' : '存在阻塞项，暂不能发布' }}</template>
      </el-alert>
      <el-table v-if="completeness" :data="completeness.steps" size="small" border style="margin-top: 12px">
        <el-table-column prop="number" label="#" width="52" align="center" />
        <el-table-column prop="name" label="步骤" width="130" />
        <el-table-column label="完成度" width="130">
          <template #default="{ row }">{{ completenessCount(row) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.complete ? 'success' : 'danger'" size="small">{{ row.complete ? '通过' : '待完善' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="说明" min-width="300">
          <template #default="{ row }">
            <template v-if="row.targets?.length">
              <span>{{ row.number === 3 ? '缺少功能描述' : '缺少完整失效链' }}：</span>
              <el-link v-for="target in row.targets" :key="target.structureId" type="primary"
                       class="check-node-link" @click="goCheckTarget(target)">
                「{{ target.name }}」
              </el-link>
            </template>
            <span v-else-if="row.messages.length">{{ row.messages.slice(0, 3).join('；') }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="快捷操作" width="100" align="center">
          <template #default="{ row }">
            <el-button v-if="checkActionLabel(row.number)" link type="primary"
                       @click="handleCheckAction(row)">
              {{ checkActionLabel(row.number) }}
            </el-button>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>
      <el-alert v-if="completeness?.warnings.length" type="warning" :closable="false" style="margin-top: 12px" title="提示项">
        <div v-for="warning in completeness.warnings" :key="warning">{{ warning }}</div>
      </el-alert>
      <template #footer>
        <el-button @click="publishCheckVisible = false">返回修改</el-button>
        <el-button type="primary" :disabled="!completeness?.publishable" @click="confirmPublish">确认发布</el-button>
      </template>
    </el-dialog>

    <!-- 结构节点 -->
    <el-dialog v-model="structureDialog" :title="structureForm.id ? '编辑结构节点' : '新增结构节点'"
               width="min(600px, 94vw)">
      <el-form class="fmea-node-form" label-width="130px"
                @keydown.ctrl.enter.stop.prevent="saveStructure">
        <el-alert v-if="structureForm.productNodeId" type="info" :closable="false" show-icon
                  title="该节点引用自产品结构树；名称与层级请到产品结构树维护，这里只维护结构属性"
                  style="margin-bottom: 12px" />
        <el-form-item label="节点类型">
          <el-radio-group v-model="structureForm.nodeType" :disabled="Boolean(structureForm.productNodeId)">
            <el-radio v-for="option in NODE_TYPES[type]" :key="option" :value="option">{{ option }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="structureForm.name" placeholder="如 30 激光调阻"
                    :disabled="Boolean(structureForm.productNodeId)" />
        </el-form-item>
        <el-form-item v-if="structureForm.nodeType === '工作要素'" label="4M 类别">
          <el-select v-model="structureForm.workElementCategory" clearable style="width: 100%"
                     placeholder="选择工作要素类别">
            <el-option v-for="item in elementCategoryOptions" :key="item"
                       :label="item" :value="item" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="structureDialog = false">取消</el-button>
        <el-button type="primary" title="Ctrl+Enter 保存" @click="saveStructure">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="functionDialog"
               :title="nodeById.get(functionForm.structureId)?.functionDesc ? '编辑功能' : '新增功能'"
               width="min(600px, 94vw)" @keydown.esc="functionDialog = false"
               @keydown.alt.enter.stop.prevent="saveFunction">
      <el-form class="fmea-node-form" label-width="130px">
        <el-form-item label="所属结构">
          <el-tag effect="plain">{{ nodeById.get(functionForm.structureId)?.name || '—' }}</el-tag>
        </el-form-item>
        <el-form-item label="功能描述" required>
          <el-input v-model="functionForm.description" type="textarea" resize="none"
                    :autosize="LONG_TEXT_AUTOSIZE" placeholder="动词 + 名词" />
        </el-form-item>
        <el-form-item label="功能分类">
          <el-select v-model="functionForm.category" clearable style="width: 100%">
            <el-option v-for="item in functionCategoryOptions" :key="item"
                       :label="item" :value="item" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="functionDialog = false">取消（Esc）</el-button>
        <el-button type="primary" @click="saveFunction">确定（Alt+Enter）</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="characteristicDialog" width="min(1180px, 96vw)" top="5vh"
               :title="`添加-${characteristicOwner?.functionDesc || characteristicOwner?.name || '当前功能'}-特性`"
               @keydown.esc="characteristicDialog = false"
               @keydown.alt.enter.stop.prevent="saveCharacteristicBatch">
      <div class="characteristic-layout">
        <section class="characteristic-left">
          <el-tabs v-model="characteristicTab">
            <el-tab-pane :label="type === 'PFMEA' ? '过程/产品特性库选择' : '产品特性库选择'" name="library">
              <div class="characteristic-tools">
                <el-radio-group v-if="type === 'PFMEA'" v-model="characteristicLibraryScope" size="small"
                                @change="changeCharacteristicLibraryScope">
                  <el-radio-button value="PROCESS">过程特性库</el-radio-button>
                  <el-radio-button value="PRODUCT">产品特性库</el-radio-button>
                </el-radio-group>
                <el-input v-model="characteristicKeyword" clearable placeholder="搜索编号、特性描述"
                          @keyup.enter="loadCharacteristicLibrary" />
                <el-button @click="loadCharacteristicLibrary">搜索</el-button>
                <el-button type="primary" plain :disabled="!characteristicLibrarySelection.length"
                           @click="addSelectedLibraryCharacteristics">
                  添加所选（{{ characteristicLibrarySelection.length }}）
                </el-button>
              </div>
              <el-table v-loading="characteristicLibraryLoading" :data="characteristicLibrary"
                        row-key="id" border size="small" max-height="360"
                        @selection-change="onCharacteristicSelectionChange"
                        @row-dblclick="addLibraryCharacteristic">
                <el-table-column type="selection" width="42" />
                <el-table-column prop="code" label="编号" width="110" />
                <el-table-column prop="description" label="特性描述" min-width="220" show-overflow-tooltip />
                <el-table-column prop="category" label="特性类别" width="110" />
                <el-table-column label="操作" width="72">
                  <template #default="{ row }">
                    <el-button link type="primary" @click="addLibraryCharacteristic(row)">添加</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <el-pagination v-model:current-page="characteristicPage" :page-size="characteristicPageSize"
                             :total="characteristicLibraryTotal" layout="total, prev, pager, next"
                             class="characteristic-pager" @current-change="loadCharacteristicLibrary" />
            </el-tab-pane>
            <el-tab-pane label="新建特性" name="new">
              <el-form class="fmea-node-form" label-width="130px">
                <el-form-item label="特性描述" required>
                  <el-input v-model="characteristicNew.description" type="textarea" resize="none"
                            :autosize="LONG_TEXT_AUTOSIZE" />
                </el-form-item>
                <el-form-item label="特性分类">
                  <el-select v-model="characteristicNew.category" clearable style="width: 100%">
                    <el-option v-for="item in characteristicCategoryOptions" :key="item"
                               :label="item" :value="item" />
                  </el-select>
                </el-form-item>
                <el-form-item label="技术要求 / 公差">
                  <el-input v-model="characteristicNew.technicalRequirement" type="textarea" resize="none"
                            :autosize="REQUIREMENT_AUTOSIZE" />
                </el-form-item>
                <el-form-item label="特殊符号">
                  <el-input v-model="characteristicNew.specialSymbol" placeholder="如 CC / SC" />
                </el-form-item>
                <el-form-item>
                  <el-checkbox v-model="characteristicNew.saveToLibrary">同步保存到特性库</el-checkbox>
                  <el-button type="primary" plain style="margin-left: 10px"
                             @click="stageNewCharacteristic">加入已选</el-button>
                </el-form-item>
              </el-form>
            </el-tab-pane>
          </el-tabs>
        </section>
        <section class="characteristic-right">
          <div class="characteristic-right-head">
            <strong>已选特性</strong>
            <span>{{ characteristicSelected.length }} 条</span>
          </div>
          <el-table :data="characteristicSelected" row-key="key" border size="small" max-height="440">
            <el-table-column prop="description" label="特性描述" min-width="180" show-overflow-tooltip />
            <el-table-column prop="category" label="特性分类" width="100" />
            <el-table-column prop="technicalRequirement" label="技术要求" min-width="150" show-overflow-tooltip />
            <el-table-column label="操作" width="64">
              <template #default="{ $index }">
                <el-button link type="danger" @click="removeSelectedCharacteristic($index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>
      </div>
      <template #footer>
        <el-button @click="characteristicDialog = false">取消（Esc）</el-button>
        <el-button type="primary" @click="saveCharacteristicBatch">确定（Alt+Enter）</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="characteristicEditDialog"
               :title="`编辑特性 · ${editingCharacteristic?.description || ''}`" width="min(620px, 94vw)">
      <el-form class="fmea-node-form" label-width="130px"
                @keydown.alt.enter.stop.prevent="saveCharacteristicEdit">
        <el-form-item label="来源">
          <el-button link type="primary" @click="openCharacteristicReplacement">从特性库重选替换</el-button>
        </el-form-item>
        <el-form-item label="特性描述" required>
          <el-input v-model="characteristicEditForm.description" type="textarea" resize="none"
                    :autosize="LONG_TEXT_AUTOSIZE" />
        </el-form-item>
        <el-form-item label="特性分类">
          <el-select v-model="characteristicEditForm.category" clearable style="width: 100%">
            <el-option v-for="item in characteristicCategoryOptions" :key="item"
                       :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item label="技术要求 / 公差">
          <el-input v-model="characteristicEditForm.technicalRequirement" type="textarea" resize="none"
                    :autosize="REQUIREMENT_AUTOSIZE" />
        </el-form-item>
        <el-form-item label="特殊符号">
          <el-input v-model="characteristicEditForm.specialSymbol" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="characteristicEditDialog = false">取消（Esc）</el-button>
        <el-button type="primary" @click="saveCharacteristicEdit">保存（Alt+Enter）</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="characteristicPickerVisible" title="从特性库重选特性" width="min(820px, 94vw)">
      <div class="characteristic-tools">
        <el-input v-model="characteristicPickerKeyword" clearable placeholder="搜索特性库"
                  @keyup.enter="loadCharacteristicReplacement" />
        <el-button @click="loadCharacteristicReplacement">搜索</el-button>
      </div>
      <el-table v-loading="characteristicPickerLoading" :data="characteristicPickerRows"
                border size="small" max-height="420">
        <el-table-column prop="code" label="编号" width="110" />
        <el-table-column prop="description" label="特性描述" min-width="220" />
        <el-table-column prop="category" label="类别" width="110" />
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button link type="primary" @click="selectCharacteristicReplacement(row)">替换</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="characteristicPickerVisible = false">取消</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="analysisDialog" :title="`${analysisEditingId ? '编辑' : '新增'}${analysisTitle}`"
               width="min(620px, 94vw)" @keydown.esc="analysisDialog = false"
               @keydown.alt.enter.stop.prevent="saveAnalysisNode">
      <el-form class="fmea-node-form" label-width="130px">
        <el-form-item label="所属结构">
          <el-tag effect="plain">{{ nodeById.get(analysisForm.structureId)?.name || '—' }}</el-tag>
        </el-form-item>
        <el-form-item v-if="analysisKind === 'failureMode' && failureModeOptions.length" label="快速检索">
          <el-select v-model="analysisQuickPick" filterable clearable style="width: 100%"
                     placeholder="从已有失效模式中选择" @change="pickFailureMode">
            <el-option v-for="item in failureModeOptions" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item :label="analysisTitle" required>
          <el-input v-model="analysisForm.description" type="textarea" resize="none"
                    :autosize="LONG_TEXT_AUTOSIZE" />
        </el-form-item>
        <template v-if="analysisKind === 'failureEffect'">
          <el-form-item label="严重度 S">
            <el-select v-model="analysisForm.severity" style="width: 100%" placeholder="选择 1-10">
              <el-option v-for="score in 10" :key="score" :label="String(score)" :value="score" />
            </el-select>
            <div class="card-hint">1~3 轻微影响；4~6 中等影响；7~9 严重影响；10 安全/法规风险。</div>
          </el-form-item>
          <el-form-item label="影响范围">
            <el-select v-model="analysisForm.impactScope" clearable style="width: 100%">
              <el-option v-for="item in impactScopeOptions" :key="item"
                         :label="item" :value="item" />
            </el-select>
          </el-form-item>
        </template>
        <el-form-item v-if="analysisKind === 'failureCause'" label="原因分类">
          <el-select v-model="analysisForm.causeCategory" clearable style="width: 100%">
            <el-option v-for="value in elementCategoryOptions" :key="value"
                       :label="value" :value="value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="analysisKind === 'preventionControl'" label="频度 O">
          <el-select v-model="analysisForm.occurrence" style="width: 100%" placeholder="选择 1-10">
            <el-option v-for="score in 10" :key="score" :label="String(score)" :value="score" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="analysisKind === 'detectionControl'" label="探测度 D">
          <el-select v-model="analysisForm.detection" style="width: 100%" placeholder="选择 1-10">
            <el-option v-for="score in 10" :key="score" :label="String(score)" :value="score" />
          </el-select>
        </el-form-item>
        <div class="card-hint">
          保存后只更新当前节点；AP 仅当 S/O/D 三项完整时重新计算，其余字段保持不变。
        </div>
      </el-form>
      <template #footer>
        <el-button @click="analysisDialog = false">取消（Esc）</el-button>
        <el-button type="primary" @click="saveAnalysisNode">保存（Alt+Enter）</el-button>
      </template>
    </el-dialog>

    <!-- 第 6 步优化措施：只编辑当前风险行的优化字段 -->
    <el-dialog v-model="optimizationDialog"
               :title="`编辑优化措施 · ${optimizationTarget?.fmDesc || '当前失效模式'}`"
               width="min(760px, 94vw)" top="5vh"
               @keydown.esc="optimizationDialog = false"
               @keydown.alt.enter.stop.prevent="saveOptimization"
               @keydown.ctrl.enter.stop.prevent="saveOptimization">
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 14px"
                :title="`当前风险：AP ${optimizationTarget?.ap || '待评分'}；措施后 S/O/D 三项填全后由服务端重算 AP。`" />
      <el-form class="fmea-node-form" label-width="130px">
        <div class="form-block">
          <div class="block-title">优化（第 6 步）</div>
          <el-form-item label="建议措施" required>
            <el-input v-model="optimizationForm.actionDesc" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" />
          </el-form-item>
          <el-row :gutter="12">
            <el-col :span="8">
              <el-form-item label="责任人">
                <el-input v-model="optimizationForm.actionOwner" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="目标日期">
                <el-date-picker v-model="optimizationForm.actionDue" type="date" value-format="YYYY-MM-DD"
                                style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="状态">
                <el-select v-model="optimizationForm.actionStatus" style="width: 100%">
                  <el-option v-for="status in ACTION_STATUS" :key="status" :label="status" :value="status" />
                </el-select>
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item label="采取的措施">
            <el-input v-model="optimizationForm.actionTaken" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" />
          </el-form-item>
          <el-row :gutter="12">
            <el-col :span="8">
              <el-form-item label="措施后 S">
                <el-input-number v-model="optimizationForm.postSeverity" :min="1" :max="10"
                                 style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="措施后 O">
                <el-input-number v-model="optimizationForm.postOccurrence" :min="1" :max="10"
                                 style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="8">
              <el-form-item label="措施后 D">
                <el-input-number v-model="optimizationForm.postDetection" :min="1" :max="10"
                                 style="width: 100%" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-row :gutter="12">
            <el-col :span="8">
              <el-form-item label="完成日期">
                <el-date-picker v-model="optimizationForm.actionDoneAt" type="date" value-format="YYYY-MM-DD"
                                style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :span="16">
              <el-form-item label="措施后 AP">
                <el-tag v-if="optimizationTarget?.postAp" effect="plain">
                  {{ optimizationTarget.postAp }}（保存后以服务端结果刷新）
                </el-tag>
                <span v-else class="muted">S/O/D 填全并保存后显示</span>
              </el-form-item>
            </el-col>
          </el-row>
        </div>

        <div class="form-block">
          <div class="block-title">处置决定与备注</div>
          <div class="card-hint" style="margin-bottom: 8px">
            AP=高 时必须给出处置决定（降低 / 接受 / 转移），决定说明记录理由。
          </div>
          <el-form-item label="处置决定">
            <el-select v-model="optimizationForm.decision" clearable style="width: 100%">
              <el-option label="降低" value="降低" />
              <el-option label="接受" value="接受" />
              <el-option label="转移" value="转移" />
            </el-select>
          </el-form-item>
          <el-form-item label="决定说明">
            <el-input v-model="optimizationForm.decisionNote" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" />
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="optimizationForm.remark" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" />
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="optimizationDialog = false">取消（Esc）</el-button>
        <el-button type="primary" @click="saveOptimization">保存（Ctrl/Alt+Enter）</el-button>
      </template>
    </el-dialog>

    <!-- AI 候选失效：生成草稿 → 编辑/勾选 → 填 S/O/D → 批量保存 -->
    <el-dialog v-model="aiCandidateDialog" title="AI 候选失效（确认后才写入）" width="min(1180px, 96vw)"
               top="5vh" :close-on-click-modal="!aiCandidateBusy"
               :close-on-press-escape="!aiCandidateBusy" :show-close="!aiCandidateBusy">
      <el-alert type="warning" :closable="false" show-icon style="margin-bottom: 10px"
                :title="`只发送焦点节点及必要上下文到${aiProvider === 'OLLAMA' ? '管理员配置的本地 Ollama 地址' : '云端兼容 AI 服务'}；候选是草稿，确认前不写入、不评分、不发布。`" />
      <div class="toolbar">
        <el-select v-model="aiCandidateStructureId" placeholder="选择焦点结构节点"
                   style="width: 360px; max-width: 100%">
          <el-option v-for="item in flattened" :key="item.node.id"
                     :label="`${'　'.repeat(item.depth)}${item.node.nodeType} ${item.node.name}`"
                     :value="item.node.id" />
        </el-select>
        <el-button type="primary" :loading="aiCandidateBusy" :disabled="!aiCandidateStructureId"
                   @click="generateAiCandidates">
          生成候选
        </el-button>
        <span class="muted">
          {{ aiProvider === 'OLLAMA' ? '本地模型' : '云端模型' }}：{{ aiCandidateModel || '—' }}
        </span>
        <span v-if="!aiConfigured" class="muted">AI 未配置，请管理员到「系统管理 → AI 配置」设置</span>
      </div>
      <el-alert v-for="(warning, index) in aiCandidateWarnings" :key="index" type="warning"
                :closable="false" :title="warning" style="margin-bottom: 6px" />
      <el-table :data="aiCandidates" border size="small" max-height="460" style="margin-top: 8px">
        <el-table-column width="46" align="center">
          <template #default="{ row }">
            <el-checkbox v-model="row.selected" />
          </template>
        </el-table-column>
        <el-table-column label="失效影响 FE" min-width="155">
          <template #default="{ row }">
            <el-input v-model="row.feDesc" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="失效模式 FM" min-width="145">
          <template #default="{ row }">
            <el-input v-model="row.fmDesc" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="失效原因 FC *" min-width="155">
          <template #default="{ row }">
            <el-input v-model="row.fcDesc" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="建议预防控制 PC" min-width="145">
          <template #default="{ row }">
            <el-input v-model="row.pcDesc" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="建议探测控制 DC" min-width="145">
          <template #default="{ row }">
            <el-input v-model="row.dcDesc" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="S *" width="76">
          <template #default="{ row }">
            <el-input-number v-model="row.severity" :min="1" :max="10" size="small"
                             controls-position="right" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="O *" width="76">
          <template #default="{ row }">
            <el-input-number v-model="row.occurrence" :min="1" :max="10" size="small"
                             controls-position="right" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="D *" width="76">
          <template #default="{ row }">
            <el-input-number v-model="row.detection" :min="1" :max="10" size="small"
                             controls-position="right" style="width: 100%" />
          </template>
        </el-table-column>
        <el-table-column label="推荐理由" min-width="150">
          <template #default="{ row }">
            <el-input v-model="row.rationale" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
      </el-table>
      <div class="card-hint" style="margin-top: 8px">
        失效原因 FC 与 S/O/D 必填；保存后来源标记为 AI_ASSISTED，仍需人工复核并走正常发布流程。
      </div>
      <template #footer>
        <el-button :disabled="aiCandidateBusy" @click="aiCandidateDialog = false">取消</el-button>
        <el-button type="primary" :loading="aiCandidateBusy"
                   :disabled="!aiCandidates.some((candidate) => candidate.selected)"
                   @click="saveAiCandidates">
          保存选中（{{ aiCandidates.filter((candidate) => candidate.selected).length }} 条）
        </el-button>
      </template>
    </el-dialog>

    <!-- AI 推荐功能（AIAG-VDA 2.3）：生成草稿 → 人工修改 → 逐条应用 -->
    <el-dialog v-model="aiFunctionDialog" title="AI 推荐功能与要求（应用后才写入）"
               width="min(1020px, 96vw)" top="6vh" :close-on-click-modal="!aiFunctionBusy"
               :close-on-press-escape="!aiFunctionBusy" :show-close="!aiFunctionBusy">
      <el-alert type="warning" :closable="false" show-icon style="margin-bottom: 10px"
                :title="`只发送当前结构节点及必要上下文到${aiProvider === 'OLLAMA' ? '管理员配置的本地 Ollama 地址' : '云端兼容 AI 服务'}；候选是草稿，点「应用」前不写入。`" />
      <div class="toolbar">
        <el-tag type="info" effect="plain">
          {{ aiFunctionNode ? `${aiFunctionNode.nodeType} ${aiFunctionNode.name}` : '—' }}
        </el-tag>
        <el-button type="primary" :loading="aiFunctionBusy" :disabled="!aiFunctionNode"
                   @click="generateAiFunctions">
          {{ aiFunctionCandidates.length ? '重新生成' : '生成推荐' }}
        </el-button>
        <span class="muted">
          {{ aiProvider === 'OLLAMA' ? '本地模型' : '云端模型' }}：{{ aiFunctionModel || '—' }}
        </span>
        <span v-if="!aiConfigured" class="muted">AI 未配置，请管理员到「系统管理 → AI 配置」设置</span>
      </div>
      <el-alert v-for="(warning, index) in aiFunctionWarnings" :key="index" type="warning"
                :closable="false" :title="warning" style="margin-bottom: 6px" />
      <el-table v-if="aiFunctionCandidates.length" :data="aiFunctionCandidates" border size="small"
                max-height="440" style="margin-top: 8px">
        <el-table-column label="功能（动词 + 名词）*" min-width="240">
          <template #default="{ row }">
            <el-input v-model="row.functionDesc" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="要求（可测量指标）*" min-width="240">
          <template #default="{ row }">
            <el-input v-model="row.requirement" type="textarea" resize="none"
                      :autosize="REQUIREMENT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="推荐理由" min-width="180">
          <template #default="{ row }">
            <el-input v-model="row.rationale" type="textarea" resize="none"
                      :autosize="LONG_TEXT_AUTOSIZE" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" align="center">
          <template #default="{ row }">
            <el-button link type="primary" size="small" :disabled="aiFunctionBusy"
                       @click="applyAiFunction(row)">应用</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-else-if="!aiFunctionBusy" :image-size="72"
                description="尚未生成候选；点「生成推荐」按 AIAG-VDA 2.3 生成功能与可测量要求" />
      <div class="card-hint" style="margin-top: 8px">
        功能写成“动词 + 名词”，要求写成可测量的指标（公差、性能、节拍等）；
        应用会覆盖该节点现有功能/要求，应用后请继续人工复核。
      </div>
      <template #footer>
        <el-button :disabled="aiFunctionBusy" @click="aiFunctionDialog = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.fmea-node-form :deep(.el-form-item__label) {
  white-space: nowrap;
}

.fmea-workbench {
  width: 100%;
  min-height: calc(100vh - 48px);
  overflow-x: hidden;
  padding: 10px 14px 20px;
  background: #f7f9fc;
}

.workbench-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
}

.workbench-title {
  min-width: 0;

  .eyebrow {
    margin-bottom: 0;
    color: var(--apqp-primary);
    font-size: 10px;
    font-weight: 700;
    letter-spacing: 0.08em;
    text-transform: uppercase;
  }

  h1 {
    margin: 0;
    overflow: hidden;
    color: var(--apqp-text);
    font-size: 17px;
    font-weight: 650;
    line-height: 1.35;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

}

.page-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
}

.compact-stats {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 3px 8px;
  border: 1px solid var(--apqp-border);
  border-radius: 14px;
  color: var(--apqp-text-muted);
  background: #fff;
  font-size: 10px;

  b {
    margin-right: 2px;
    font-size: 12px;

    &.high { color: #dc2626; }
    &.medium { color: #d97706; }
    &.low { color: #16a34a; }
  }
}

.workspace-nav {
  display: flex;
  align-items: stretch;
  gap: 2px;
  overflow-x: auto;
  margin: 0 0 8px;
  padding: 0 4px;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  background: #fff;
}

.mode-button {
  display: flex;
  flex: none;
  align-items: center;
  gap: 6px;
  padding: 8px 12px;
  border: 0;
  border-bottom: 2px solid transparent;
  color: var(--apqp-text-secondary);
  background: transparent;
  cursor: pointer;

  span {
    font-size: 13px;
    font-weight: 600;
  }

  &:hover {
    color: var(--apqp-primary);
    background: var(--apqp-primary-soft);
  }

  &.active {
    border-bottom-color: var(--apqp-primary);
    color: var(--apqp-primary);
    background: var(--apqp-primary-soft);
  }
}

.toolbar-spacer {
  flex: 1;
}

.focus-inline {
  display: flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
  color: var(--apqp-text-secondary);

  strong {
    overflow: hidden;
    max-width: 220px;
    font-size: 12px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  small {
    color: var(--apqp-text-muted);
    font-size: 10px;
  }
}

.workbench-content {
  width: 100%;
  min-width: 0;
  min-height: 0;
  overflow-x: hidden;
}

.drawer-structure {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 120px);
  min-height: 360px;
}

.drawer-structure > .el-input {
  margin-bottom: 9px;
}

.drawer-tree {
  flex: 1;
  min-height: 0;
  overflow: auto;
}

.step-drawer {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.step-drawer-item {
  display: grid;
  grid-template-columns: 30px minmax(0, 1fr) auto;
  align-items: center;
  gap: 8px;
  padding: 9px 10px;
  border: 1px solid var(--apqp-border);
  border-radius: 6px;
  color: var(--apqp-text-secondary);
  background: #fff;
  text-align: left;
  cursor: pointer;

  &:hover {
    border-color: var(--apqp-primary-border);
    background: var(--apqp-primary-soft);
  }

  &.complete {
    border-color: #bbf7d0;
    background: #f0fdf4;
  }
}

.step-no {
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  color: #fff;
  background: var(--apqp-primary);
  font-size: 11px;
  font-weight: 700;
}

.step-name {
  font-size: 13px;
  font-weight: 600;
}

.step-count {
  color: var(--apqp-text-muted);
  font-size: 11px;
}

.check-scope {
  margin-bottom: 10px;
  color: var(--apqp-text-secondary);
  font-size: 12px;
}

.check-node-link {
  margin-right: 8px;
  vertical-align: baseline;
}

.drawer-hint {
  margin: 8px 2px 0;
  color: var(--apqp-warning);
  font-size: 11px;
}

.tree-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 0 6px 8px;
}

.drawer-structure :deep(.el-tree-node__content) {
  height: auto;
  min-height: 42px;
  margin: 1px 0;
  padding-top: 3px;
  padding-bottom: 3px;
  border-radius: 5px;
}

.drawer-structure :deep(.el-tree-node.is-current > .el-tree-node__content) {
  color: var(--apqp-primary);
  background: var(--apqp-primary-soft);
}

.side-tree-node {
  width: 100%;
  min-width: 0;
  padding-right: 5px;
}

.side-tree-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 5px;
}

.tree-name {
  overflow: hidden;
  font-size: 12px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.side-tree-meta {
  display: flex;
  gap: 7px;
  margin-top: 2px;
  overflow: hidden;
  color: var(--apqp-text-muted);
  font-size: 10px;
  white-space: nowrap;

  span:last-child {
    overflow: hidden;
    text-overflow: ellipsis;
  }
}

.side-footer {
  display: flex;
  gap: 5px;
  padding: 8px 9px;
  border-top: 1px solid var(--apqp-border);
}

.view-area {
  display: flex;
  flex-direction: column;
  width: 100%;
  min-width: 0;
  min-height: 0;
  overflow-x: hidden;
}

.view-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px;
  min-height: 36px;
  margin-bottom: 6px;
  padding: 4px 8px;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  background: #fff;
}

.table-page {
  display: flex;
  flex-direction: column;
  gap: 12px;
  width: 100%;
  min-width: 0;
  max-width: 100%;
  overflow-x: hidden;
}

.table-toolbar {
  min-height: 48px;
  margin-bottom: 0;
  padding: 12px 16px;
  border-color: #e5e7eb;
  border-radius: 8px;
  background: #fff;
  gap: 8px;

  :deep(.el-input__wrapper),
  :deep(.el-select__wrapper) {
    min-height: 32px;
  }

  :deep(.el-button) {
    height: 32px;
  }
}

.table-card {
  width: 100%;
  min-width: 0;
  max-width: 100%;
  overflow: hidden;
  border: 1px solid #e5e7eb;
  border-radius: 8px;
  background: #fff;

  :deep(.el-table) {
    --el-table-border-color: #f1f5f9;
    --el-table-header-bg-color: #f8fafc;
    --el-table-header-text-color: #334155;
    --el-table-row-hover-bg-color: #f8fafc;
    width: 100%;
  }

  :deep(th.el-table__cell) {
    height: 42px;
    padding: 0;
    background: #f8fafc;
    color: #334155;
    font-size: 13px;
    font-weight: 600;
    white-space: nowrap;
  }

  :deep(td.el-table__cell) {
    padding: 11px 0;
    border-bottom-color: #f1f5f9;
  }

  :deep(.el-table .cell) {
    padding: 0 14px;
    line-height: 1.5;
  }

  :deep(.el-table__header .cell) {
    white-space: nowrap;
  }

  :deep(.compact-col .cell) {
    padding: 0 6px;
    white-space: nowrap;
  }

  :deep(.el-tag) {
    height: 22px;
    padding: 0 7px;
    border-radius: 4px;
    font-size: 11px;
  }
}

.structure-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
  line-height: 1.45;

  > strong,
  .identity-line strong {
    overflow: hidden;
    color: #1e293b;
    font-size: 13px;
    font-weight: 600;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  small {
    overflow: hidden;
    color: #64748b;
    font-size: 11px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.identity-line {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
}

.row-index {
  flex: none;
  min-width: 20px;
  color: #94a3b8;
  font-size: 11px;
}

.stacked-text {
  display: flex;
  flex-direction: column;
  gap: 3px;
  line-height: 1.5;

  strong {
    color: #334155;
    font-weight: 500;
  }

  small {
    color: #64748b;
    font-size: 11px;
  }
}

.risk-score {
  display: inline-flex;
  min-height: 22px;
  align-items: center;
  padding: 0 6px;
  border: 1px solid #e2e8f0;
  border-radius: 4px;
  color: #475569;
  background: #f8fafc;
  font-size: 11.5px;
  white-space: nowrap;
}

.risk-cell {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  white-space: nowrap;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  font-size: 13px;
  white-space: nowrap;

  :deep(.el-button) {
    height: auto;
    margin-left: 0;
    padding: 0;
    font-size: 13px;
    line-height: 22px;
  }

  :deep(.el-dropdown) {
    display: inline-flex;
    align-items: center;
  }
}

.status-pill {
  display: inline-flex;
  height: 22px;
  align-items: center;
  padding: 0 9px;
  border: 1px solid #e2e8f0;
  border-radius: 999px;
  color: #475569;
  background: #f8fafc;
  font-size: 11px;
  font-weight: 500;
  line-height: 1;
  white-space: nowrap;
}

.status-pill--success {
  border-color: #bbf7d0;
  color: #15803d;
  background: #f0fdf4;
}

.status-pill--warning {
  border-color: #fde68a;
  color: #b45309;
  background: #fffbeb;
}

.status-pill--danger {
  border-color: #fecaca;
  color: #b91c1c;
  background: #fef2f2;
}

.status-pill--info {
  border-color: #bfdbfe;
  color: #1d4ed8;
  background: #eff6ff;
}

.status-pill--neutral {
  border-color: #e2e8f0;
  color: #64748b;
  background: #f8fafc;
}

.status-pill--button {
  gap: 6px;
  font-family: inherit;
  cursor: pointer;

  &:hover {
    border-color: #cbd5e1;
    background: #fff;
  }

  &:focus-visible {
    outline: 2px solid #93c5fd;
    outline-offset: 2px;
  }
}

.status-pill__caret {
  width: 5px;
  height: 5px;
  border-right: 1px solid currentColor;
  border-bottom: 1px solid currentColor;
  transform: translateY(-1px) rotate(45deg);
}

.toolbar-divider {
  width: 1px;
  height: 18px;
  margin: 0 2px;
  background: var(--apqp-border);
}

.inspector-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
  padding: 2px 0 11px;
  border-bottom: 1px solid var(--apqp-border);

  h3 {
    margin: 7px 0 2px;
    font-size: 16px;
  }

  p {
    margin: 0;
    color: var(--apqp-text-muted);
    font-size: 10px;
    line-height: 1.5;
  }
}

.inspector-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  padding: 9px 11px;
  border-bottom: 1px solid var(--apqp-border);
}

.inspector-section {
  padding: 10px 12px;
  border-bottom: 1px solid var(--apqp-border);

  label {
    display: block;
    margin-bottom: 2px;
    color: var(--apqp-text-muted);
    font-size: 10px;
  }

  p {
    margin: 0 0 8px;
    font-size: 12px;
    line-height: 1.55;
  }
}

.inspector-section-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 7px;
  font-size: 12px;
  font-weight: 600;
}

.inspector-row {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  padding: 7px 2px;
  border-bottom: 1px dashed var(--apqp-border);
  cursor: pointer;

  > div {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;
  }

  strong {
    overflow: hidden;
    font-size: 11px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  small {
    overflow: hidden;
    color: var(--apqp-text-muted);
    font-size: 10px;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.inspector-footer {
  display: flex;
  gap: 5px;
  padding: 10px 0 2px;
}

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
      letter-spacing: 0.06em;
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

.relation-function {
  margin: 5px 4px;
  color: #2563eb;
  font-size: 12px;
  line-height: 1.55;

  span {
    display: block;
    margin-top: 2px;
    color: var(--apqp-text-muted);
    font-size: 10px;
  }

  &.strong {
    padding: 9px;
    border-left: 3px solid #2563eb;
    background: #f8fbff;
    font-size: 13px;
  }
}

.focus-functions {
  margin-bottom: 9px;
}

.failure-item {
  display: grid;
  grid-template-columns: 8px minmax(0, 1fr) auto;
  align-items: center;
  gap: 6px;
  padding: 6px 5px;
  color: #dc2626;
  font-size: 11px;
  line-height: 1.45;
  cursor: pointer;
}

.failure-dot {
  width: 6px;
  height: 6px;
  border: 1.5px solid #dc2626;
  border-radius: 50%;
  background: #fff;

  &.fc {
    border-color: #d97706;
  }
}

.focus-failure {
  margin-bottom: 7px;
  padding: 8px 9px;
  border: 1px solid #fee2e2;
  border-radius: 5px;
  background: #fffafa;
  cursor: pointer;

  > div {
    display: flex;
    align-items: center;
    gap: 6px;
  }

  strong {
    color: #dc2626;
    font-size: 12px;
  }

  p {
    margin: 4px 0 5px 12px;
    color: var(--apqp-text-secondary);
    font-size: 11px;
  }
}

.data-table {
  width: 100%;
  flex: 0 0 auto;
}

.table-pager {
  justify-content: flex-end;
  margin: 0;
  padding: 12px 16px;
  border: 0;
  border-top: 1px solid #f1f5f9;
  border-radius: 0;
  background: #fff;
}

.report-table-shell {
  padding-bottom: 10px;
}

.report-table {
  width: 100%;
}

.report-table :deep(.el-table__header-wrapper) {
  position: relative;
  z-index: 2;
}

.report-table :deep(.cell) {
  line-height: 1.45;
  white-space: normal;
  word-break: break-word;
}

.report-table :deep(.el-scrollbar__wrap) {
  overscroll-behavior-inline: contain;
}

.report-table :deep(.el-scrollbar__bar.is-horizontal) {
  bottom: 4px;
  height: 9px;
}

.report-table :deep(.el-scrollbar__thumb) {
  background: #94a3b8;
}

.report-table :deep(.el-table-fixed-column--left) {
  box-shadow: 3px 0 8px -5px rgba(15, 23, 42, 0.45);
}

.report-table :deep(.report-step) {
  background: #f8fafc !important;
  color: #334155 !important;
}

.report-table :deep(.report-step-structure) {
  background: #f1f5f9 !important;
}

.report-table :deep(.report-step-function) {
  background: #f0fdf4 !important;
}

.report-table :deep(.report-step-failure) {
  background: #fff7ed !important;
}

.report-table :deep(.report-step-risk) {
  background: #fffbeb !important;
}

.report-table :deep(.report-step-optimize) {
  background: #f5f3ff !important;
}

.report-table :deep(.el-table__row) {
  cursor: pointer;
}

.form-block {
  margin-bottom: 12px;
  padding: 12px 16px 2px;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  background: var(--apqp-bg-subtle);
}

.characteristic-layout {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(360px, 0.85fr);
  gap: 14px;
}

.characteristic-left,
.characteristic-right {
  min-width: 0;
  padding: 2px 10px 10px;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  background: #fff;
}

.characteristic-tools {
  display: flex;
  gap: 7px;
  margin-bottom: 8px;
}

.characteristic-pager {
  justify-content: flex-end;
  margin-top: 8px;
}

.characteristic-right-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 43px;
  color: var(--apqp-text-secondary);

  span {
    color: var(--apqp-text-muted);
    font-size: 11px;
  }
}

.block-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  margin-bottom: 10px;
  padding-left: 8px;
  border-left: 3px solid var(--apqp-primary);
  color: var(--apqp-text-secondary);
  font-size: var(--apqp-font-xs);
  font-weight: 600;
}

.ap-preview {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-left: auto;
  font-weight: 400;

  em {
    color: var(--apqp-text-muted);
    font-size: 11px;
    font-style: normal;
  }
}

@media (max-width: 1280px) {
  .compact-stats {
    display: none;
  }
}

@media (max-width: 1040px) {
  .relation-grid {
    grid-template-columns: 1fr;
    height: auto;
  }

  .relation-column {
    min-height: 280px;
    max-height: 440px;
  }

  .characteristic-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 760px) {
  .fmea-workbench {
    padding: 10px;
  }

  .focus-inline small,
  .compact-stats {
    display: none;
  }

}
</style>
