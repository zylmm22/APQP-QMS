<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FmeaAiInlineResult, FmeaAiLayer } from '@/api/fmea'
import type { FmeaReference, FmeaRow, FmeaStructure } from '@/api/quality'
import FmeaAiMenu from '@/components/FmeaAiMenu.vue'
import FmeaRadialMenu from '@/components/FmeaRadialMenu.vue'
import {
  aiMenuHint,
  buildAiMenuItems,
  type FmeaAiHighlight,
  type FmeaAiMenuTarget,
} from '@/utils/fmeaAiMenu'
import {
  isRadialActionEnabled,
  type FmeaRadialNodeKind,
  type RadialAction,
} from '@/utils/fmeaRadial'
import { token } from '@/utils/cssVar'

const props = withDefaults(defineProps<{
  structures: FmeaStructure[]
  rows: FmeaRow[]
  references?: FmeaReference[]
  fmeaId?: string | null
  selectedId: string | null
  rootLabel?: string | null
  readonly?: boolean
  showFailures?: boolean
  aiAvailable?: boolean
  fmeaType?: 'DFMEA' | 'PFMEA'
  aiBusy?: { active: boolean; layer: FmeaAiLayer | null; nodeId?: string | null } | null
  aiHighlight?: FmeaAiHighlight | null
}>(), {
  references: () => [],
  fmeaId: null,
  readonly: false,
  rootLabel: null,
  showFailures: true,
  aiAvailable: false,
  fmeaType: 'PFMEA',
  aiBusy: null,
  aiHighlight: null,
})

const emit = defineEmits<{
  select: [id: string | null]
  edit: [node: FmeaStructure]
  'edit-node': [node: CanvasNodeEvent]
  'add-node': [node: CanvasAddEvent]
  'delete-canvas-node': [node: CanvasNodeEvent]
  'edit-row-optimize': [id: string]
  'delete-node': [id: string]
  'delete-row': [id: string]
  'show-network': [payload: { kind: 'function' | 'failure'; structureId: string; rowId?: string }]
  'ai-generate': [payload: {
    layer: FmeaAiLayer
    node: {
      id: string
      kind: NodeKind
      structureId: string
      rowId?: string
      label: string
      nodeType?: string
    }
  }]
  'add-child': [node: FmeaStructure]
  'add-row': [node: FmeaStructure]
  'link-cause': [payload: { structureId: string; sourceRowId: string; label: string }]
  'link-effect': [payload: { structureId: string; sourceRowId: string; label: string }]
  'focus-reference': [payload: { structureId: string; rowId?: string; targetKind?: string }]
  'delete-reference': [linkId: string]
  'delete-selection': [nodes: CanvasNodeEvent[]]
}>()

type NodeKind = FmeaRadialNodeKind
type NodeSide = 'left' | 'right' | 'root'
type AnalysisKind = 'failureMode' | 'failureEffect' | 'failureCause' | 'preventionControl' | 'detectionControl'
type StructureLevel = 1 | 2 | 3
type FailureRole = 'processFailure' | 'elementFailure' | 'legacy'

interface CanvasNode {
  id: string
  kind: NodeKind
  label: string
  lines: string[]
  detail: string
  detailLines: string[]
  width: number
  height: number
  lineHeight?: number
  structureId: string
  rowId?: string
  nodeType?: string
  structureLevel?: StructureLevel
  failureRole?: FailureRole
  workElementCategory?: string
  reference?: boolean
  manual?: boolean
  referenceLinkId?: string
  sourceStructureId?: string
  sourceRowId?: string
  sourceTargetKind?: 'ELEMENT_FAILURE' | 'STEP_FAILURE' | 'EXTERNAL_FE'
  auxLabel?: string
  ap?: string
  badge?: string
  root?: boolean
  hasChildren: boolean
  analysisChildren?: CanvasNode[]
  structureChildren?: CanvasNode[]
  children: CanvasNode[]
  parentId: string | null
}

interface PositionedNode extends CanvasNode {
  x: number
  y: number
  centerX: number
  centerY: number
  side: NodeSide
}

interface CanvasEdge {
  id: string
  sourceId?: string
  path: string
  color: string
  targetKind: NodeKind
  targetId: string
  dashed?: boolean
}

interface ContextMenuState {
  node: PositionedNode
  x: number
  y: number
}

interface CanvasNodeEvent {
  id: string
  kind: NodeKind
  structureId: string
  rowId?: string
  label: string
  nodeType?: string
  failureRole?: FailureRole
  referenceLinkId?: string
  reference?: boolean
}

interface CanvasAddEvent {
  kind: 'function' | 'characteristic' | AnalysisKind
  structureId: string
  sourceRowId?: string
  label?: string
  parentKind?: NodeKind
  parentRole?: FailureRole
}

interface NodeDragState {
  startX: number
  startY: number
  base: Map<string, { x: number; y: number }>
  moved: boolean
}

const canvasHost = ref<HTMLDivElement>()
const svgRef = ref<SVGSVGElement>()
const collapsedIds = ref(new Set<string>())
const canvasSize = reactive({ width: 900, height: 560 })
const view = reactive({ scale: 1, x: 24, y: 24 })
const panning = ref(false)
const contextMenu = ref<ContextMenuState | null>(null)
const activeNodeId = ref<string | null>(null)
const focusedNodeId = ref<string | null>(null)
const selectedIds = ref(new Set<string>())
const spacePressed = ref(false)
const customOffsets = ref<Record<string, { x: number; y: number }>>({})
const marquee = reactive({
  active: false,
  additive: false,
  startX: 0,
  startY: 0,
  x: 0,
  y: 0,
  width: 0,
  height: 0,
  moved: false,
})
let marqueeBase = new Set<string>()
let nodeDrag: NodeDragState | null = null
let suppressClick = false
let resizeObserver: ResizeObserver | null = null
let panStart = { x: 0, y: 0, tx: 0, ty: 0 }
let panMoved = false
let initialViewApplied = false
let viewBeforeFocus: { scale: number; x: number; y: number } | null = null

const offsetStorageKey = computed(() =>
  props.fmeaId ? `apqp-fmea-canvas-offsets:${props.fmeaId}` : '')

function loadOffsets() {
  const key = offsetStorageKey.value
  if (!key) {
    customOffsets.value = {}
    return
  }
  try {
    const parsed = JSON.parse(localStorage.getItem(key) || '{}')
    const next: Record<string, { x: number; y: number }> = {}
    Object.entries(parsed).forEach(([id, value]) => {
      const point = value as { x?: unknown; y?: unknown }
      if (typeof point?.x === 'number' && typeof point?.y === 'number') {
        next[id] = { x: point.x, y: point.y }
      }
    })
    customOffsets.value = next
  } catch {
    customOffsets.value = {}
  }
}

function persistOffsets() {
  const key = offsetStorageKey.value
  if (!key) return
  if (Object.keys(customOffsets.value).length) {
    localStorage.setItem(key, JSON.stringify(customOffsets.value))
  } else {
    localStorage.removeItem(key)
  }
}

function resetCustomOffsets() {
  customOffsets.value = {}
  persistOffsets()
}

watch(offsetStorageKey, loadOffsets, { immediate: true })

const aiButtonRef = ref<HTMLButtonElement>()
const aiMenuOpen = ref(false)
const aiMenuPosition = reactive({ top: 16, right: 16 })
let aiHoverTimer: ReturnType<typeof setTimeout> | null = null
let revealFrame: number | null = null

const MIN_SCALE = 0.2
const MAX_SCALE = 2.5
const DEFAULT_SCALE = 1

const structureById = computed(() =>
  new Map(flattenStructures(props.structures).map((node) => [node.id, node])))

function flattenStructures(nodes: FmeaStructure[]): FmeaStructure[] {
  const result: FmeaStructure[] = []
  const walk = (items: FmeaStructure[]) => {
    items.forEach((item) => {
      result.push(item)
      walk(item.children ?? [])
    })
  }
  walk(nodes)
  return result
}

function visualLength(value: string): number {
  return [...value].reduce((length, char) => length + (/[\u0000-\u00ff]/.test(char) ? 0.55 : 1), 0)
}

let textMeasureContext: CanvasRenderingContext2D | null = null

function measureTextWidth(text: string, font: string): number {
  if (!textMeasureContext && typeof document !== 'undefined') {
    textMeasureContext = document.createElement('canvas').getContext('2d')
  }
  if (!textMeasureContext) return visualLength(text) * 12
  textMeasureContext.font = font
  return textMeasureContext.measureText(text).width
}

function wrapText(
  value: string | null | undefined,
  maxWidth: number,
  font: string,
  maxLines = 3,
): string[] {
  const text = (value ?? '').replace(/\s+/g, ' ').trim()
  if (!text) return ['']
  const lines: string[] = []
  let current = ''
  // 分数标签作为不可拆分 token，避免 (O:1,D:2) 被切成两行。
  const tokens = text.match(/\([SOD]:[^)]*\)|[\s\S]/gu) ?? []
  for (const token of tokens) {
    const candidate = current + token
    if (current && measureTextWidth(candidate, font) > maxWidth) {
      lines.push(current)
      current = token
      if (lines.length === maxLines - 1) break
    } else {
      current = candidate
    }
  }
  if (current) lines.push(current)
  // 收尾标点不能单独起一行：`检验环境（照明、洁净、温湿度）` 的 `）` 会孤立换行。
  const closing = new Set([')', '）', ',', '，', '、', ';', '；', ']', '】'])
  for (let index = 1; index < lines.length; index++) {
    while (lines[index] && closing.has([...lines[index]][0])) {
      const chars = [...lines[index]]
      lines[index - 1] += chars.shift()
      lines[index] = chars.join('')
    }
  }
  const cleaned = lines.filter((line) => line.length > 0)
  const consumed = cleaned.join('').length
  if (consumed < [...text].length && cleaned.length) {
    cleaned[cleaned.length - 1] = `${cleaned[cleaned.length - 1].replace(/…$/, '')}…`
  }
  return cleaned.slice(0, maxLines)
}

function groupedRows(rows: FmeaRow[], keyOf: (row: FmeaRow) => string | null): Array<{ key: string; rows: FmeaRow[] }> {
  const map = new Map<string, FmeaRow[]>()
  rows.forEach((row) => {
    const key = (keyOf(row) ?? '').trim() || '未填写'
    const list = map.get(key) ?? []
    list.push(row)
    map.set(key, list)
  })
  return [...map.entries()].map(([key, items]) => ({ key, rows: items }))
}

function infoNode(
  id: string,
  kind: NodeKind,
  badge: string,
  label: string,
  parentId: string,
  structureId: string,
  rowId?: string,
  children: CanvasNode[] = [],
  ap?: string,
): CanvasNode {
  const font = '12px "Microsoft YaHei", "PingFang SC", sans-serif'
  const width = 380
  const lines = wrapText(label, width - 48, font, 4)
  return {
    id,
    kind,
    label,
    lines,
    detail: '',
    detailLines: [],
    width,
    height: Math.max(30, lines.length * 18 + 8),
    lineHeight: 18,
    structureId,
    rowId,
    nodeType: kind,
    ap,
    badge,
    hasChildren: children.length > 0,
    analysisChildren: children,
    structureChildren: [],
    children,
    parentId,
  }
}

function makeFailureMode(
  structureId: string,
  groupIndex: number,
  failureMode: string,
  rows: FmeaRow[],
  parentId: string,
): CanvasNode {
  const id = `fm:${structureId}:${groupIndex}`
  const ap = rows.some((row) => row.ap === 'H')
    ? 'H'
    : rows.some((row) => row.ap === 'M') ? 'M' : rows[0]?.ap || 'L'
  const children: CanvasNode[] = []
  const causes = groupedRows(rows, (row) => row.fcDesc)
  causes.forEach((cause, causeIndex) => {
    const sample = cause.rows[0]
    const causeLabel = `${cause.key} (O:${sample?.occurrence ?? '—'},D:${sample?.detection ?? '—'})`
    const causeId = `${id}:fc:${causeIndex}`
    const controls: CanvasNode[] = []
    const preventions = groupedRows(cause.rows, (row) => row.pcDesc)
    preventions.forEach((prevention, preventionIndex) => {
      controls.push(infoNode(
        `${causeId}:pc:${preventionIndex}`,
        'preventionControl',
        'PC',
        `${prevention.key}${prevention.rows[0]?.occurrence ? ` (O:${prevention.rows[0].occurrence})` : ''}`,
        causeId,
        structureId,
        prevention.rows[0]?.id,
        [],
        prevention.rows[0]?.ap,
      ))
    })
    const detections = groupedRows(cause.rows, (row) => row.dcDesc)
    detections.forEach((detection, detectionIndex) => {
      controls.push(infoNode(
        `${causeId}:dc:${detectionIndex}`,
        'detectionControl',
        'DC',
        `${detection.key}${detection.rows[0]?.detection ? ` (D:${detection.rows[0].detection})` : ''}`,
        causeId,
        structureId,
        detection.rows[0]?.id,
        [],
        detection.rows[0]?.ap,
      ))
    })
    children.push(infoNode(
      causeId,
      'failureCause',
      'FC',
      causeLabel,
      id,
      structureId,
      sample?.id,
      controls,
      sample?.ap,
    ))
  })

  const effects = groupedRows(rows, (row) => row.feDesc)
  effects.forEach((effect, effectIndex) => {
    const sample = effect.rows[0]
    children.push(infoNode(
      `${id}:fe:${effectIndex}`,
      'failureEffect',
      'FE',
      `${effect.key}${sample?.severity ? ` (S:${sample.severity})` : ''}`,
      id,
      structureId,
      sample?.id,
      [],
      sample?.ap,
    ))
  })

  return infoNode(
    id,
    'failureMode',
    'FM',
    failureMode,
    parentId,
    structureId,
    rows[0]?.id,
    children,
    ap,
  )
}

function makeFunction(node: FmeaStructure, relatedRows: FmeaRow[], parentId: string): CanvasNode | null {
  if (!node.functionDesc && !node.requirement && !relatedRows.length) return null
  const label = node.functionDesc || '功能未填写'
  const functionFont = '12px "Microsoft YaHei", "PingFang SC", sans-serif'
  const lines = wrapText(label, 380, functionFont, 4)
  const id = `function:${node.id}`
  const characteristicId = `${id}:characteristic`
  const failureChildren = props.showFailures
    ? groupedRows(relatedRows, (row) => row.fmDesc)
      .map((group, index) => makeFailureMode(node.id, index, group.key, group.rows, `${id}:characteristic`))
    : []
  const characteristicNodes: CanvasNode[] = (node.characteristics?.length
    ? node.characteristics.map((item) => ({
      id: `characteristic:${item.id}`,
      kind: 'characteristic' as const,
      label: item.description,
      lines: wrapText(item.description, 380, functionFont, 4),
      detail: item.technicalRequirement || item.category || '',
      detailLines: [],
      width: 400,
      height: Math.max(30, wrapText(item.description, 380, functionFont, 4).length * 18 + 8),
      structureId: node.id,
      rowId: undefined,
      nodeType: item.category || '特性',
      hasChildren: false,
      children: [],
      parentId: id,
    }))
    : [{
      id: characteristicId,
      kind: 'characteristic' as const,
      label: node.requirement || '特性 / 要求未填写',
      lines: wrapText(node.requirement || '特性 / 要求未填写', 380, functionFont, 4),
      detail: '',
      detailLines: [],
      width: 400,
      height: Math.max(30, wrapText(node.requirement || '特性 / 要求未填写', 380, functionFont, 4).length * 18 + 8),
      structureId: node.id,
      rowId: undefined,
      nodeType: '特性 / 要求',
      hasChildren: false,
      children: [],
      parentId: id,
    }])
  if (characteristicNodes.length) {
    characteristicNodes[0].children = failureChildren
    characteristicNodes[0].hasChildren = failureChildren.length > 0
  }
  return {
    id,
    kind: 'function',
    label,
    lines,
    detail: node.nodeType,
    detailLines: [],
    width: 400,
    height: Math.max(32, lines.length * 19 + 8),
    structureId: node.id,
    nodeType: node.nodeType,
    hasChildren: characteristicNodes.length > 0,
    children: characteristicNodes,
    parentId,
  }
}

function makeStructure(node: FmeaStructure, parentId: string | null, root = false): CanvasNode {
  const id = `structure:${node.id}`
  const relatedRows = props.rows.filter((row) => row.structureId === node.id)
  const fn = makeFunction(node, relatedRows, id)
  const children = [
    ...(fn ? [fn] : []),
    ...node.children.map((child) => makeStructure(child, id, false)),
  ]
  const titleFont = `${root ? 15 : 13}px "Microsoft YaHei", "PingFang SC", sans-serif`
  const width = root
    ? 330
    : Math.max(110, Math.min(210, Math.ceil(measureTextWidth(node.name, titleFont) + 32)))
  const lines = wrapText(node.name, width - 24, titleFont, 2)
  return {
    id,
    kind: 'structure',
    label: node.name,
    lines,
    detail: node.nodeType,
    detailLines: [],
    width,
    height: Math.max(root ? 39 : 30, lines.length * 20 + 10),
    structureId: node.id,
    nodeType: node.nodeType,
    root,
    hasChildren: children.length > 0,
    children,
    parentId,
  }
}

/* ------------------------------------------------- PFMEA 二维结构 / 分析链 */

const referenceByFm = computed(() => {
  const map = new Map<string, FmeaReference[]>()
  ;(props.references ?? []).forEach((reference) => {
    if (!reference.sourceStructureId) return
    const key = `${reference.sourceStructureId}|${normalizeText(reference.sourceFmDesc)}`
    const list = map.get(key) ?? []
    list.push(reference)
    map.set(key, list)
  })
  return map
})

function normalizeText(value: string | null | undefined): string {
  return (value ?? '').replace(/\s+/g, '').toLowerCase()
}

function structureLevelOf(node: FmeaStructure, depth: number): StructureLevel {
  if (node.nodeType === '过程项') return 1
  if (node.nodeType === '过程步骤') return 2
  if (node.nodeType === '工作要素') return 3
  return Math.min(3, Math.max(1, depth)) as StructureLevel
}

function elementLabel(node: FmeaStructure): string {
  const name = node.name?.trim() || '未命名要素'
  const category = node.workElementCategory?.trim()
  if (!category || /^[人机料法环][:：]/.test(name)) return name
  return `${category}:${name}`
}

function structureFont(level: StructureLevel): string {
  return `${level === 1 ? 15 : 13}px "Microsoft YaHei", "PingFang SC", sans-serif`
}

function structureWidth(level: StructureLevel, label: string): number {
  const min = level === 1 ? 220 : 150
  const max = level === 1 ? 360 : 300
  return Math.max(min, Math.min(max, Math.ceil(measureTextWidth(label, structureFont(level))) + 36))
}

function groupNonEmpty(rows: FmeaRow[], pick: (row: FmeaRow) => string | null | undefined) {
  const map = new Map<string, FmeaRow[]>()
  rows.forEach((row) => {
    const value = pick(row)?.trim()
    if (!value) return
    const list = map.get(value) ?? []
    list.push(row)
    map.set(value, list)
  })
  return [...map.entries()].map(([key, items]) => ({ key, rows: items }))
}

function rollupAp(rows: FmeaRow[]): string | undefined {
  if (rows.some((row) => row.ap === 'H')) return 'H'
  if (rows.some((row) => row.ap === 'M')) return 'M'
  return rows[0]?.ap || undefined
}

function maxScore(rows: FmeaRow[], pick: (row: FmeaRow) => number | null | undefined): number | null {
  let value: number | null = null
  rows.forEach((row) => {
    const current = pick(row)
    if (typeof current === 'number') {
      value = value == null ? current : Math.max(value, current)
    }
  })
  return value
}

function ownControls(rows: FmeaRow[], parentId: string, structureId: string): CanvasNode[] {
  const result: CanvasNode[] = []
  groupNonEmpty(rows, (row) => row.pcDesc).forEach((group, index) => {
    result.push(infoNode(
      `${parentId}:pc:${index}`,
      'preventionControl',
      'PC',
      `${group.key}${group.rows[0]?.occurrence ? ` (O:${group.rows[0].occurrence})` : ''}`,
      parentId,
      structureId,
      group.rows[0]?.id,
      [],
      group.rows[0]?.ap,
    ))
  })
  groupNonEmpty(rows, (row) => row.dcDesc).forEach((group, index) => {
    result.push(infoNode(
      `${parentId}:dc:${index}`,
      'detectionControl',
      'DC',
      `${group.key}${group.rows[0]?.detection ? ` (D:${group.rows[0].detection})` : ''}`,
      parentId,
      structureId,
      group.rows[0]?.id,
      [],
      group.rows[0]?.ap,
    ))
  })
  return result
}

function manualCauseNode(
  fcKey: string,
  rows: FmeaRow[],
  parentId: string,
  structureId: string,
  index: number,
): CanvasNode {
  const sample = rows[0]
  const id = `${parentId}:fc:${index}`
  return infoNode(
    id,
    'failureCause',
    'FC',
    `${fcKey} (O:${sample?.occurrence ?? '—'},D:${sample?.detection ?? '—'}) · 手工`,
    parentId,
    structureId,
    sample?.id,
    ownControls(rows, id, structureId),
    rollupAp(rows),
  )
}

function referenceCauseNode(reference: FmeaReference, parentId: string, structureId: string): CanvasNode {
  const origin = reference.targetKind === 'ELEMENT_FAILURE'
    ? reference.targetStructureName
    : reference.targetStepName || reference.targetStructureName
  const resolved = reference.resolved && reference.targetDesc
  const label = resolved
    ? `${origin ?? '来源'}：${reference.targetDesc} (O:${reference.occurrence ?? '—'},D:${reference.detection ?? '—'})`
    : '来源已删除'
  const id = `ref:fc:${reference.id}`
  const controls: CanvasNode[] = [
    ...reference.pcDescs.map((desc, index) => infoNode(
      `${id}:pc:${index}`, 'preventionControl', 'PC', `${desc} (继承)`, id, structureId,
      undefined, [], undefined,
    )),
    ...reference.dcDescs.map((desc, index) => infoNode(
      `${id}:dc:${index}`, 'detectionControl', 'DC', `${desc} (继承)`, id, structureId,
      undefined, [], undefined,
    )),
  ]
  controls.forEach((child) => {
    child.reference = true
    child.referenceLinkId = reference.id
    child.sourceStructureId = reference.targetStructureId ?? undefined
    child.sourceRowId = reference.targetRowId ?? undefined
    child.sourceTargetKind = reference.targetKind
  })
  return {
    ...infoNode(id, 'failureCause', 'FC', label, parentId, structureId, undefined, controls),
    reference: true,
    referenceLinkId: reference.id,
    sourceStructureId: reference.targetStructureId ?? undefined,
    sourceRowId: reference.targetRowId ?? undefined,
    sourceTargetKind: reference.targetKind,
  }
}

function referenceEffectNode(reference: FmeaReference, parentId: string, structureId: string): CanvasNode {
  const resolved = reference.resolved && reference.targetDesc
  const label = resolved
    ? `${reference.targetDesc} (S:${reference.severity ?? '—'})`
    : '来源已删除'
  return {
    ...infoNode(`ref:fe:${reference.id}`, 'failureEffect', 'FE', label, parentId, structureId),
    reference: true,
    referenceLinkId: reference.id,
    sourceStructureId: reference.targetStructureId ?? undefined,
    sourceRowId: reference.targetRowId ?? undefined,
    sourceTargetKind: reference.targetKind,
  }
}

function processFailureNode(
  structureId: string,
  fmKey: string,
  rows: FmeaRow[],
  parentId: string,
): CanvasNode {
  const anchor = rows[0]
  const id = `fm:${structureId}:${anchor.id}`
  const children: CanvasNode[] = []
  groupNonEmpty(rows, (row) => row.feDesc).forEach((group, index) => {
    const sample = group.rows[0]
    children.push(infoNode(
      `${id}:fe:${index}`,
      'failureEffect',
      'FE',
      `${group.key}${sample?.severity ? ` (S:${sample.severity})` : ''}`,
      id,
      structureId,
      sample?.id,
      [],
      sample?.ap,
    ))
  })
  groupNonEmpty(rows, (row) => row.fcDesc).forEach((group, index) => {
    children.push(manualCauseNode(group.key, group.rows, id, structureId, index))
  })
  const references = referenceByFm.value.get(`${structureId}|${normalizeText(fmKey)}`) ?? []
  references.forEach((reference) => {
    if (reference.linkType === 'CAUSE') {
      children.push(referenceCauseNode(reference, id, structureId))
    } else {
      children.push(referenceEffectNode(reference, id, structureId))
    }
  })
  return {
    ...infoNode(id, 'failureMode', 'FM', fmKey, parentId, structureId,
      anchor.id, children, rollupAp(rows)),
    failureRole: 'processFailure',
  }
}

function elementFailureNode(
  structureId: string,
  fmKey: string,
  rows: FmeaRow[],
  parentId: string,
): CanvasNode {
  const anchor = rows[0]
  const id = `ef:${structureId}:${anchor.id}`
  const ownCauses = groupNonEmpty(rows, (row) => row.fcDesc)
  const children = ownCauses.length
    ? ownCauses.map((group, index) => manualCauseNode(group.key, group.rows, id, structureId, index))
    : ownControls(rows, id, structureId)
  return {
    ...infoNode(
      id,
      'failureMode',
      '',
      `${fmKey} (O:${maxScore(rows, (row) => row.occurrence) ?? '—'},`
      + `D:${maxScore(rows, (row) => row.detection) ?? '—'})`,
      parentId,
      structureId,
      anchor.id,
      children,
      rollupAp(rows),
    ),
    auxLabel: '要素失效',
    failureRole: 'elementFailure',
  }
}

function makePfmeaFailures(
  structureId: string,
  rows: FmeaRow[],
  parentId: string,
  level: StructureLevel,
): CanvasNode[] {
  if (!props.showFailures) return []
  const result: CanvasNode[] = []
  const withMode = rows.filter((row) => row.fmDesc?.trim())
  groupNonEmpty(withMode, (row) => row.fmDesc).forEach((group) => {
    result.push(level === 3
      ? elementFailureNode(structureId, group.key, group.rows, parentId)
      : processFailureNode(structureId, group.key, group.rows, parentId))
  })
  if (level === 3) {
    // 旧数据：只有手工 FC、没有 FM 的行也保留，直接挂在要素下。
    const onlyCause = rows.filter((row) => !row.fmDesc?.trim() && row.fcDesc?.trim())
    groupNonEmpty(onlyCause, (row) => row.fcDesc).forEach((group, index) => {
      result.push(manualCauseNode(group.key, group.rows, parentId, structureId, index))
    })
  }
  return result
}

function makePfmeaFunction(
  node: FmeaStructure,
  rows: FmeaRow[],
  parentId: string,
  level: StructureLevel,
): CanvasNode | null {
  // 没有功能/特性时，失效直接挂在结构节点正下方；不再伪造「功能未填写/特性未填写」两层。
  const hasData = Boolean(node.functionDesc || node.requirement || node.characteristics?.length)
  if (!hasData) return null
  const label = node.functionDesc || '功能未填写'
  const font = '12px "Microsoft YaHei", "PingFang SC", sans-serif'
  const id = `function:${node.id}`
  const lines = wrapText(label, 380, font, 4)
  const characteristics: CanvasNode[] = node.characteristics?.length
    ? node.characteristics.map((item) => ({
      id: `characteristic:${item.id}`,
      kind: 'characteristic' as const,
      label: item.description,
      lines: wrapText(item.description, 380, font, 4),
      detail: item.technicalRequirement || item.category || '',
      detailLines: [],
      width: 380,
      height: Math.max(30, wrapText(item.description, 380, font, 4).length * 18 + 8),
      lineHeight: 18,
      structureId: node.id,
      nodeType: item.category || '特性',
      hasChildren: false,
      analysisChildren: [],
      structureChildren: [],
      children: [],
      parentId: id,
    }))
    : [{
      id: `${id}:characteristic`,
      kind: 'characteristic' as const,
      label: node.requirement || '特性 / 要求未填写',
      lines: wrapText(node.requirement || '特性 / 要求未填写', 380, font, 4),
      detail: '',
      detailLines: [],
      width: 380,
      height: Math.max(30, wrapText(node.requirement || '特性 / 要求未填写', 380, font, 4).length * 18 + 8),
      lineHeight: 18,
      structureId: node.id,
      nodeType: '特性 / 要求',
      hasChildren: false,
      analysisChildren: [],
      structureChildren: [],
      children: [],
      parentId: id,
    }]
  const first = characteristics[0]
  if (first) {
    const failures = makePfmeaFailures(node.id, rows, first.id, level)
    first.children = failures
    first.analysisChildren = failures
    first.hasChildren = failures.length > 0
  }
  return {
    id,
    kind: 'function',
    label,
    lines,
    detail: node.nodeType,
    detailLines: [],
    width: 380,
    height: Math.max(32, lines.length * 18 + 12),
    lineHeight: 18,
    structureId: node.id,
    nodeType: node.nodeType,
    hasChildren: characteristics.length > 0,
    analysisChildren: characteristics,
    structureChildren: [],
    children: characteristics,
    parentId,
  }
}

function makePfmeaStructure(node: FmeaStructure, parentId: string | null, depth: number): CanvasNode {
  const level = structureLevelOf(node, depth)
  const id = `structure:${node.id}`
  const label = level === 3 ? elementLabel(node) : (node.name?.trim() || '未命名结构')
  const font = structureFont(level)
  const width = structureWidth(level, label)
  const lines = wrapText(label, width - 28, font, level === 1 ? 2 : 3)
  const rows = props.rows.filter((row) => row.structureId === node.id)
  const fn = makePfmeaFunction(node, rows, id, level)
  const analysisChildren = fn ? [fn] : makePfmeaFailures(node.id, rows, id, level)
  const structureChildren = (node.children ?? []).map((child) => makePfmeaStructure(child, id, depth + 1))
  const children = [...analysisChildren, ...structureChildren]
  return {
    id,
    kind: 'structure',
    label,
    lines,
    detail: node.nodeType,
    detailLines: [],
    width,
    height: Math.max(level === 1 ? 39 : 34, lines.length * 18 + 12),
    lineHeight: 18,
    structureId: node.id,
    nodeType: node.nodeType,
    structureLevel: level,
    workElementCategory: node.workElementCategory ?? undefined,
    root: level === 1 && parentId === null,
    hasChildren: children.length > 0,
    analysisChildren,
    structureChildren,
    children,
    parentId,
  }
}

const forest = computed(() =>
  props.structures.map((node, index) => props.fmeaType === 'PFMEA'
    ? makePfmeaStructure(node, null, index === 0 ? 1 : 1)
    : makeStructure(node, null, index === 0)))

function pruneCollapsed(node: CanvasNode): CanvasNode {
  const collapsed = collapsedIds.value.has(node.id)
  if (node.analysisChildren || node.structureChildren) {
    // 折叠只裁剪渲染子树，不能改 hasChildren：它决定折叠按钮是否还在。
    // 之前按裁剪后的 children.length 重算，折叠后按钮退化成叶子圆点，就再也展开不了。
    const sourceChildren = (node.analysisChildren?.length ?? 0) + (node.structureChildren?.length ?? 0)
    const analysisChildren = collapsed ? [] : (node.analysisChildren ?? []).map(pruneCollapsed)
    const structureChildren = collapsed ? [] : (node.structureChildren ?? []).map(pruneCollapsed)
    const children = [...analysisChildren, ...structureChildren]
    return {
      ...node,
      analysisChildren,
      structureChildren,
      children,
      hasChildren: sourceChildren > 0,
    }
  }
  return {
    ...node,
    children: collapsed ? [] : node.children.map(pruneCollapsed),
  }
}

const visibleForest = computed(() => forest.value.map(pruneCollapsed))
const visibleNodes = computed(() => {
  const result: CanvasNode[] = []
  const walk = (nodes: CanvasNode[]) => {
    nodes.forEach((node) => {
      result.push(node)
      walk(node.children)
    })
  }
  walk(visibleForest.value)
  return result
})

function flattenCanvas(nodes: CanvasNode[]): CanvasNode[] {
  return nodes.flatMap((node) => [node, ...flattenCanvas(node.children)])
}

const allCanvasNodes = computed(() => flattenCanvas(forest.value))
const focusedNode = computed(() =>
  focusedNodeId.value ? allCanvasNodes.value.find((node) => node.id === focusedNodeId.value) ?? null : null)
const fullFocusedNode = computed(() => {
  if (focusedNode.value) return focusedNode.value
  const first = props.structures[0]
  if (!first) return null
  return allCanvasNodes.value.find((node) => node.kind === 'structure' && node.structureId === first.id) ?? null
})

interface LayoutBag {
  nodes: PositionedNode[]
  edges: CanvasEdge[]
}

function shiftPath(path: string, dx: number, dy: number): string {
  let command = ''
  let pairIndex = 0
  return path.replace(/[MHV]|-?\d+(?:\.\d+)?/g, (token) => {
    if (/[MHV]/.test(token)) {
      command = token
      pairIndex = 0
      return token
    }
    const value = Number(token)
    if (command === 'H') return String(value + dx)
    if (command === 'V') return String(value + dy)
    const shifted = value + (pairIndex % 2 === 0 ? dx : dy)
    pairIndex += 1
    return String(shifted)
  })
}

function firstLineCenterY(node: CanvasNode, y = 0): number {
  const lineHeight = node.lineHeight ?? 18
  return y + node.height / 2 - ((node.lines.length - 1) * lineHeight) / 2
}

function addPositioned(
  bag: LayoutBag,
  node: CanvasNode,
  x: number,
  y: number,
  side: NodeSide,
): PositionedNode {
  const positioned: PositionedNode = {
    ...node,
    x,
    y,
    centerX: x + node.width / 2,
    centerY: y + node.height / 2,
    side,
  }
  bag.nodes.push(positioned)
  return positioned
}

function createFocusNode(node: CanvasNode, useProjectLabel = false): CanvasNode {
  const label = useProjectLabel
    ? props.rootLabel?.trim() || node.label?.trim() || 'FMEA 分析对象'
    : node.label?.trim() || 'FMEA 分析对象'
  const font = '15px "Microsoft YaHei", "PingFang SC", sans-serif'
  const naturalWidth = Math.ceil(measureTextWidth(label, font) + 40)
  const width = Math.min(680, Math.max(180, naturalWidth))
  const lines = wrapText(label, width - 40, font, 3)
  return {
    ...node,
    label,
    lines,
    width,
    height: Math.max(39, lines.length * 19 + 12),
    root: useProjectLabel,
  }
}

function edgeToChild(
  parent: PositionedNode,
  child: PositionedNode,
): CanvasEdge {
  const sy = parent.y + parent.height
  const ty = firstLineCenterY(child, child.y)
  return {
    id: `${parent.id}->${child.id}`,
    sourceId: parent.id,
    path: `M ${child.x} ${sy} V ${ty}`,
    color: edgeColor(child.kind),
    targetKind: child.kind,
    targetId: child.id,
  }
}

function placeIndentedTree(
  node: CanvasNode,
  x: number,
  y: number,
  indent: number,
  bag: LayoutBag,
): { positioned: PositionedNode; bottom: number } {
  const positioned = addPositioned(bag, node, x, y, 'right')
  let cursor = y + node.height + 10
  node.children.forEach((child) => {
    const result = placeIndentedTree(child, x + indent, cursor, indent, bag)
    bag.edges.push(edgeToChild(positioned, result.positioned))
    cursor = result.bottom + 10
  })
  return { positioned, bottom: Math.max(y + node.height, cursor - 10) }
}

function linkHorizontal(
  bag: LayoutBag,
  left: PositionedNode,
  right: PositionedNode,
  idPrefix: string,
) {
  const sx = left.x + left.width
  const sy = firstLineCenterY(left, left.y)
  const tx = right.x
  const ty = firstLineCenterY(right, right.y)
  bag.edges.push({
    id: `${idPrefix}:${left.id}->${right.id}`,
    sourceId: left.id,
    path: `M ${sx} ${sy} H ${(sx + tx) / 2} V ${ty} H ${tx}`,
    color: edgeColor(right.kind),
    targetKind: right.kind,
    targetId: right.id,
  })
}

function buildFocusedLayout(focusRaw: CanvasNode): LayoutBag {
  const bag: LayoutBag = { nodes: [], edges: [] }
  const focus = createFocusNode(pruneCollapsed(focusRaw))
  const root = addPositioned(bag, focus, -focus.width / 2, 0, 'root')

  const ancestors: CanvasNode[] = []
  let parentId = focusRaw.parentId
  let guard = 0
  while (parentId && guard++ < 12) {
    const parent = allCanvasNodes.value.find((node) => node.id === parentId)
    if (!parent) break
    ancestors.unshift(parent)
    parentId = parent.parentId
  }
  const visibleAncestors = focusRaw.kind === 'structure'
    ? ancestors.slice(-1)
    : ancestors
  let leftBelow: PositionedNode = root
  visibleAncestors.slice().reverse().forEach((ancestor, index) => {
    const context: CanvasNode = { ...pruneCollapsed(ancestor), children: [] }
    const x = -focus.width / 2 - 250 - index * 28
    const y = -24 - index * 66
    const positioned = addPositioned(bag, context, x - context.width, y, 'right')
    linkHorizontal(bag, positioned, leftBelow, 'focus-parent')
    leftBelow = positioned
  })

  const focusChildren = focus.children
  if (focusRaw.kind === 'structure') {
    const functions = focusChildren.filter((child) => child.kind === 'function')
    let cursor = focus.height + 42
    functions.forEach((fn) => {
      const result = placeIndentedTree(fn, -focus.width / 2 + 40, cursor, 24, bag)
      bag.edges.push(edgeToChild(root, result.positioned))
      cursor = result.bottom + 14
    })

    const structures = focusChildren.filter((child) => child.kind === 'structure')
    const trunkX = focus.width / 2 + 220
    let rightY = firstLineCenterY(root, root.y)
    structures.forEach((child) => {
      const y = rightY - firstLineCenterY(child, 0)
      const positioned = addPositioned(bag, child, trunkX, y, 'right')
      linkHorizontal(bag, root, positioned, 'focus-child')
      let childCursor = y + child.height + 12
      child.children.forEach((item) => {
        const result = placeIndentedTree(item, trunkX + 24, childCursor, 22, bag)
        bag.edges.push(edgeToChild(positioned, result.positioned))
        childCursor = result.bottom + 10
      })
      rightY = Math.max(y + child.height, childCursor - 10) + 30
    })
  } else {
    let cursor = focus.height + 36
    focusChildren.forEach((child) => {
      const result = placeIndentedTree(child, -focus.width / 2 + 48, cursor, 24, bag)
      bag.edges.push(edgeToChild(root, result.positioned))
      cursor = result.bottom + 12
    })
  }

  if (!bag.nodes.length) return bag
  const minX = Math.min(...bag.nodes.map((node) => node.x)) - 60
  const minY = Math.min(...bag.nodes.map((node) => node.y)) - 52
  const shiftX = 60 - minX
  const shiftY = 52 - minY
  bag.nodes.forEach((node) => {
    node.x += shiftX
    node.y += shiftY
    node.centerX += shiftX
    node.centerY += shiftY
  })
  bag.edges.forEach((edge) => {
    edge.path = shiftPath(edge.path, shiftX, shiftY)
  })
  return bag
}

/* --------------------------------------------- PFMEA 二维布局（横结构 / 纵分析） */

interface BandMetrics {
  ownHeight: number
  analysisHeight: number
  childrenHeight: number
  bandHeight: number
}

const bandMetrics = new WeakMap<CanvasNode, BandMetrics>()
const analysisHeights = new WeakMap<CanvasNode, number>()

function analysisTreeHeight(node: CanvasNode): number {
  const cached = analysisHeights.get(node)
  if (cached != null) return cached
  const children = node.analysisChildren ?? []
  let total = node.height
  if (children.length) {
    total += 28
    children.forEach((child, index) => {
      total += analysisTreeHeight(child) + (index ? 20 : 0)
    })
  }
  analysisHeights.set(node, total)
  return total
}

function measureStructureBand(node: CanvasNode): BandMetrics {
  const cached = bandMetrics.get(node)
  if (cached) return cached
  const analysisChildren = node.analysisChildren ?? []
  const analysisHeight = analysisChildren.reduce(
    (sum, child, index) => sum + analysisTreeHeight(child) + (index ? 20 : 0), 0)
  const ownHeight = node.height + (analysisHeight ? 28 + analysisHeight : 0)
  let childrenHeight = 0
  ;(node.structureChildren ?? []).forEach((child, index) => {
    childrenHeight += measureStructureBand(child).bandHeight + (index ? 40 : 0)
  })
  const metrics = {
    ownHeight,
    analysisHeight,
    childrenHeight,
    bandHeight: Math.max(ownHeight, childrenHeight),
  }
  bandMetrics.set(node, metrics)
  return metrics
}

function analysisExtent(children: CanvasNode[], depth: number): number {
  let width = 0
  children.forEach((child) => {
    width = Math.max(width, 18 + depth * 22 + child.width)
    width = Math.max(width, analysisExtent(child.analysisChildren ?? [], depth + 1))
  })
  return width
}

function structureExtent(node: CanvasNode): number {
  return Math.max(node.width, analysisExtent(node.analysisChildren ?? [], 1))
}

function computeStructureColumns(forest: CanvasNode[]): Record<number, number> {
  const extentByDepth: Record<number, number> = {}
  const walk = (nodes: CanvasNode[], depth: number) => {
    nodes.forEach((node) => {
      extentByDepth[depth] = Math.max(extentByDepth[depth] ?? 0, structureExtent(node))
      walk(node.structureChildren ?? [], depth + 1)
    })
  }
  walk(forest, 1)
  const colX: Record<number, number> = { 1: 0 }
  for (let depth = 2; depth <= 5; depth++) {
    colX[depth] = colX[depth - 1] + (extentByDepth[depth - 1] ?? 0) + 96
  }
  return colX
}

function placeAnalysisTree(
  node: CanvasNode,
  x: number,
  y: number,
  bag: LayoutBag,
): PositionedNode {
  const positioned = addPositioned(bag, node, x, y, 'right')
  const children = node.analysisChildren ?? []
  if (!children.length) return positioned
  const trunkX = x + 18
  let cursor = y + node.height + 28
  children.forEach((child) => {
    const childNode = placeAnalysisTree(child, trunkX + 22, cursor, bag)
    bag.edges.push({
      id: `${node.id}->${child.id}`,
      sourceId: node.id,
      path: `M ${trunkX} ${y + node.height} V ${firstLineCenterY(childNode, childNode.y)} H ${childNode.x}`,
      color: edgeColor(child.kind),
      targetKind: child.kind,
      targetId: child.id,
      dashed: Boolean(child.reference),
    })
    cursor += analysisTreeHeight(child) + 20
  })
  return positioned
}

function placeStructureBand(
  node: CanvasNode,
  x: number,
  y: number,
  depth: number,
  bag: LayoutBag,
  colX: Record<number, number>,
): PositionedNode {
  const positioned = addPositioned(bag, node, x, y, 'right')
  const analysisChildren = node.analysisChildren ?? []
  if (analysisChildren.length) {
    const trunkX = x + 18
    let cursor = y + node.height + 28
    analysisChildren.forEach((child) => {
      const childNode = placeAnalysisTree(child, trunkX + 22, cursor, bag)
      bag.edges.push({
        id: `${node.id}->${child.id}`,
        sourceId: node.id,
        path: `M ${trunkX} ${y + node.height} V ${firstLineCenterY(childNode, childNode.y)} H ${childNode.x}`,
        color: edgeColor(child.kind),
        targetKind: child.kind,
        targetId: child.id,
        dashed: Boolean(child.reference),
      })
      cursor += analysisTreeHeight(child) + 20
    })
  }

  const structureChildren = node.structureChildren ?? []
  const childX = colX[depth + 1]
  if (structureChildren.length && childX != null) {
    const busX = childX - 48
    // 下级结构与父结构顶部对齐：4M 要素应紧贴对应工序右侧，而不是被父级分析链推到很下面。
    const offset = 0
    let cursor = y + offset
    structureChildren.forEach((child) => {
      const childNode = placeStructureBand(child, childX, cursor, depth + 1, bag, colX)
      bag.edges.push({
        id: `${node.id}=>${child.id}`,
        sourceId: node.id,
        path: `M ${x + node.width} ${firstLineCenterY(node, y)} H ${busX}`
          + ` V ${firstLineCenterY(childNode, childNode.y)} H ${childNode.x}`,
        color: edgeColor('structure'),
        targetKind: 'structure',
        targetId: child.id,
      })
      cursor += measureStructureBand(child).bandHeight + 40
    })
  }
  return positioned
}

const pfmeaLayout = computed<LayoutBag>(() => {
  const bag: LayoutBag = { nodes: [], edges: [] }
  const roots = visibleForest.value
  if (!roots.length) return bag
  const colX = computeStructureColumns(roots)
  let y = 0
  roots.forEach((root) => {
    measureStructureBand(root)
    placeStructureBand(root, colX[1] ?? 0, y, 1, bag, colX)
    y += measureStructureBand(root).bandHeight + 64
  })
  if (!bag.nodes.length) return bag
  const minX = Math.min(...bag.nodes.map((node) => node.x)) - 52
  const minY = Math.min(...bag.nodes.map((node) => node.y)) - 46
  const shiftX = 52 - minX
  const shiftY = 46 - minY
  bag.nodes.forEach((node) => {
    node.x += shiftX
    node.y += shiftY
    node.centerX += shiftX
    node.centerY += shiftY
  })
  bag.edges.forEach((edge) => {
    edge.path = shiftPath(edge.path, shiftX, shiftY)
  })
  return bag
})

const layout = computed<LayoutBag>(() => {
  if (props.fmeaType === 'PFMEA' && !focusedNodeId.value) {
    return pfmeaLayout.value
  }
  const bag: LayoutBag = { nodes: [], edges: [] }
  const focusRaw = fullFocusedNode.value
  if (!focusRaw) return bag
  if (focusedNodeId.value) return buildFocusedLayout(focusRaw)

  const focus = createFocusNode(pruneCollapsed(focusRaw), true)
  const rootX = -focus.width / 2
  const rootY = 0
  const root = addPositioned(bag, focus, rootX, rootY, 'root')
  const focusFunctions = focus.children.filter((child) => child.kind === 'function')
  const childStructures = focus.children.filter((child) => child.kind === 'structure')

  let upstreamCursorY = rootY
  props.structures.slice(1).forEach((sideStructure) => {
    const raw = allCanvasNodes.value.find((node) =>
      node.kind === 'structure' && node.structureId === sideStructure.id)
    if (!raw) return
    const parent = pruneCollapsed(raw)
    const upstream: CanvasNode = {
      ...parent,
      children: parent.children.filter((child) => child.kind === 'function'),
    }
    const upX = rootX - 370 - upstream.width
    const upY = upstreamCursorY + firstLineCenterY(focus, 0) - firstLineCenterY(upstream, 0)
    const upstreamPositioned = addPositioned(bag, upstream, upX, upY, 'right')
    const upStartX = upstreamPositioned.x + upstreamPositioned.width
    const upStartY = firstLineCenterY(upstreamPositioned, upstreamPositioned.y)
    const upEndY = firstLineCenterY(root, root.y)
    bag.edges.push({
      id: `${root.id}<-${upstreamPositioned.id}`,
      sourceId: upstreamPositioned.id,
      path: `M ${upStartX} ${upStartY} H ${(upStartX + root.x) / 2} V ${upEndY} H ${root.x}`,
      color: token('--color-node-structure-edge'),
      targetKind: 'structure',
      targetId: root.id,
    })
    let cursor = upY + upstream.height + 24
    upstream.children.forEach((child) => {
      const result = placeIndentedTree(child, upX + 48, cursor, 22, bag)
      bag.edges.push(edgeToChild(upstreamPositioned, result.positioned))
      cursor = result.bottom + 12
    })
    upstreamCursorY = cursor + 24
  })

  let ownCursor = rootY + focus.height + 42
  focusFunctions.forEach((fn) => {
    const result = placeIndentedTree(fn, rootX + 50, ownCursor, 22, bag)
    bag.edges.push({
      id: `${root.id}=>${result.positioned.id}`,
      sourceId: root.id,
      path: `M ${rootX + 20} ${rootY + focus.height} H ${result.positioned.x}`
        + ` V ${firstLineCenterY(result.positioned, result.positioned.y)}`,
      color: edgeColor(result.positioned.kind),
      targetKind: result.positioned.kind,
      targetId: result.positioned.id,
    })
    ownCursor = result.bottom + 14
  })

  const rightTrunkX = rootX + focus.width + 210
  let rightCursorY = firstLineCenterY(focus, rootY)
  childStructures.forEach((child) => {
    const childY = rightCursorY - firstLineCenterY(child, 0)
    const positionedChild = addPositioned(bag, child, rightTrunkX, childY, 'right')
    bag.edges.push({
      id: `${root.id}=>${positionedChild.id}`,
      sourceId: root.id,
      path: `M ${root.x + root.width} ${firstLineCenterY(root, root.y)}`
        + ` H ${positionedChild.x} V ${firstLineCenterY(positionedChild, positionedChild.y)}`,
      color: edgeColor('structure'),
      targetKind: 'structure',
      targetId: positionedChild.id,
    })
    let childCursor = childY + child.height + 12
    child.children.forEach((item) => {
      const result = placeIndentedTree(item, rightTrunkX + 24, childCursor, 22, bag)
      bag.edges.push(edgeToChild(positionedChild, result.positioned))
      childCursor = result.bottom + 10
    })
    rightCursorY = Math.max(childY + child.height, childCursor - 10) + 30
  })

  if (!bag.nodes.length) return bag
  const minX = Math.min(...bag.nodes.map((node) => node.x)) - 52
  const minY = Math.min(...bag.nodes.map((node) => node.y)) - 46
  const shiftX = 52 - minX
  const shiftY = 46 - minY
  bag.nodes.forEach((node) => {
    node.x += shiftX
    node.y += shiftY
    node.centerX += shiftX
    node.centerY += shiftY
  })
  bag.edges.forEach((edge) => {
    edge.path = shiftPath(edge.path, shiftX, shiftY)
  })
  return bag
})

const positionedNodes = computed(() => layout.value.nodes.map((node) => {
  const offset = customOffsets.value[node.id]
  if (!offset) return node
  return {
    ...node,
    x: node.x + offset.x,
    y: node.y + offset.y,
    centerX: node.centerX + offset.x,
    centerY: node.centerY + offset.y,
  }
}))

function rerouteEdge(edge: CanvasEdge, nodeById: Map<string, PositionedNode>): CanvasEdge {
  const source = edge.sourceId ? nodeById.get(edge.sourceId) : undefined
  const target = nodeById.get(edge.targetId)
  if (!source || !target) return edge
  if (edge.targetKind === 'structure') {
    const sx = source.x + source.width
    const sy = firstLineCenterY(source, source.y)
    const tx = target.x
    const ty = firstLineCenterY(target, target.y)
    return { ...edge, path: `M ${sx} ${sy} H ${(sx + tx) / 2} V ${ty} H ${tx}` }
  }
  const sx = source.x + 18
  const sy = source.y + source.height
  const tx = target.x
  const ty = firstLineCenterY(target, target.y)
  return { ...edge, path: `M ${sx} ${sy} V ${ty} H ${tx}` }
}

const edges = computed(() => {
  const nodeById = new Map(positionedNodes.value.map((node) => [node.id, node]))
  return layout.value.edges.map((edge) => rerouteEdge(edge, nodeById))
})
const visibleNodeById = computed(() => new Map(positionedNodes.value.map((node) => [node.id, node])))

const canvasBounds = computed(() => {
  if (!positionedNodes.value.length) return { x: 0, y: 0, width: 1, height: 1 }
  const minX = Math.min(...positionedNodes.value.map((node) => node.x)) - 48
  const minY = Math.min(...positionedNodes.value.map((node) => node.y)) - 36
  const maxX = Math.max(...positionedNodes.value.map((node) => node.x + node.width)) + 48
  const maxY = Math.max(...positionedNodes.value.map((node) => node.y + node.height)) + 48
  return { x: minX, y: minY, width: maxX - minX, height: maxY - minY }
})

/** 连线颜色跟着节点类型走，取语义令牌；token() 内部缓存，不会为每条边算一次样式 */
function edgeColor(kind: NodeKind): string {
  const nameByKind: Record<NodeKind, string> = {
    structure: '--color-node-structure-edge',
    function: '--color-node-function-edge',
    characteristic: '--color-node-characteristic-edge',
    failureMode: '--color-node-failure-mode-edge',
    failureEffect: '--color-node-failure-effect-edge',
    failureCause: '--color-node-failure-cause-edge',
    preventionControl: '--color-node-prevention-edge',
    detectionControl: '--color-node-detection-edge',
  }
  return token(nameByKind[kind], token('--color-border-strong'))
}

const canvasTransform = computed(() =>
  `translate(${view.x} ${view.y}) scale(${view.scale})`)

function measure() {
  const rect = canvasHost.value?.getBoundingClientRect()
  if (!rect) return
  canvasSize.width = Math.max(320, Math.round(rect.width))
  canvasSize.height = Math.max(360, Math.round(rect.height))
}

function fit() {
  measure()
  const bounds = canvasBounds.value
  const scale = Math.min(
    (canvasSize.width - 36) / Math.max(1, bounds.width),
    (canvasSize.height - 36) / Math.max(1, bounds.height),
    DEFAULT_SCALE,
  )
  view.scale = Math.max(MIN_SCALE, scale)
  view.x = (canvasSize.width - bounds.width * view.scale) / 2 - bounds.x * view.scale
  view.y = (canvasSize.height - bounds.height * view.scale) / 2 - bounds.y * view.scale
}

function resetView() {
  measure()
  view.scale = DEFAULT_SCALE
  const root = positionedNodes.value.find((node) => node.root)
  if (!root) {
    view.x = 24
    view.y = 24
    return
  }
  view.x = canvasSize.width / 2 - (root.x + root.width / 2)
  view.y = 72 - root.y
}

async function focusStructure(structureId: string) {
  let structure = structureById.value.get(structureId)
  if (!structure) return
  const nextCollapsed = new Set(collapsedIds.value)
  let parentId = structure.parentId
  while (parentId) {
    nextCollapsed.delete(`structure:${parentId}`)
    structure = structureById.value.get(parentId)
    parentId = structure?.parentId ?? null
  }
  if (nextCollapsed.size !== collapsedIds.value.size) collapsedIds.value = nextCollapsed
  activeNodeId.value = `structure:${structureId}`
  emit('select', structureId)
  await nextTick()
  const node = visibleNodeById.value.get(`structure:${structureId}`)
  if (!node) return
  measure()
  view.x = canvasSize.width / 2 - node.centerX * view.scale
  view.y = canvasSize.height / 2 - node.centerY * view.scale
}

async function focusCanvasNode(nodeId: string) {
  const node = allCanvasNodes.value.find((item) => item.id === nodeId)
  if (!node) return
  if (!focusedNodeId.value) {
    viewBeforeFocus = { scale: view.scale, x: view.x, y: view.y }
  }
  const nextCollapsed = new Set(collapsedIds.value)
  nextCollapsed.delete(nodeId)
  let parentId: string | null = node.parentId
  while (parentId) {
    nextCollapsed.delete(parentId)
    parentId = allCanvasNodes.value.find((item) => item.id === parentId)?.parentId ?? null
  }
  collapsedIds.value = nextCollapsed
  focusedNodeId.value = nodeId
  activeNodeId.value = nodeId
  emit('select', node.structureId || null)
  closeContextMenu()
  await nextTick()
  const visible = visibleNodeById.value.get(nodeId)
  if (!visible) return
  measure()
  view.x = canvasSize.width / 2 - visible.centerX * view.scale
  view.y = canvasSize.height / 2 - visible.centerY * view.scale
}

function exitFocus() {
  if (!focusedNodeId.value) return
  focusedNodeId.value = null
  if (viewBeforeFocus) {
    view.scale = viewBeforeFocus.scale
    view.x = viewBeforeFocus.x
    view.y = viewBeforeFocus.y
    viewBeforeFocus = null
  }
}

function initializeView() {
  if (initialViewApplied || !positionedNodes.value.length) return
  // 二维结构树横向更宽，首次进入先整体适应画布，避免只看到过程项一角。
  if (props.fmeaType === 'PFMEA') fit()
  else resetView()
  initialViewApplied = true
}

function zoomAt(nextScale: number, clientX: number, clientY: number) {
  const rect = svgRef.value?.getBoundingClientRect()
  if (!rect) return
  const px = clientX - rect.left
  const py = clientY - rect.top
  const scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, nextScale))
  const worldX = (px - view.x) / view.scale
  const worldY = (py - view.y) / view.scale
  view.scale = scale
  view.x = px - worldX * scale
  view.y = py - worldY * scale
}

function zoomFromCenter(factor: number) {
  const rect = svgRef.value?.getBoundingClientRect()
  if (!rect) return
  zoomAt(view.scale * factor, rect.left + rect.width / 2, rect.top + rect.height / 2)
}

function zoomIn() {
  zoomFromCenter(1.16)
}

function zoomOut() {
  zoomFromCenter(1 / 1.16)
}

function onWheel(event: WheelEvent) {
  closeContextMenu()
  closeAiMenu()
  cancelReveal()
  const factor = Math.exp(-event.deltaY * 0.0012)
  zoomAt(view.scale * factor, event.clientX, event.clientY)
}

function isCtrl(event: MouseEvent | PointerEvent | KeyboardEvent): boolean {
  return event.ctrlKey || event.metaKey
}

function clearSelection(emitSelect = true) {
  selectedIds.value = new Set()
  activeNodeId.value = null
  if (emitSelect) emit('select', null)
}

function toggleSelected(id: string) {
  const next = new Set(selectedIds.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  selectedIds.value = next
  activeNodeId.value = next.size ? id : null
}

function beginPan(event: PointerEvent) {
  if (panning.value) return
  closeContextMenu()
  closeAiMenu()
  cancelReveal()
  panning.value = true
  panMoved = false
  panStart = { x: event.clientX, y: event.clientY, tx: view.x, ty: view.y }
  window.addEventListener('pointermove', movePan)
  window.addEventListener('pointerup', endPan)
  window.addEventListener('pointercancel', endPan)
  event.preventDefault()
}

function movePan(event: PointerEvent) {
  if (!panning.value) return
  const dx = event.clientX - panStart.x
  const dy = event.clientY - panStart.y
  if (!panMoved && Math.hypot(dx, dy) < 3) return
  panMoved = true
  view.x = panStart.tx + dx
  view.y = panStart.ty + dy
}

function endPan() {
  panning.value = false
  panMoved = false
  window.removeEventListener('pointermove', movePan)
  window.removeEventListener('pointerup', endPan)
  window.removeEventListener('pointercancel', endPan)
}

function onCanvasPointerDown(event: PointerEvent) {
  if (event.button === 1 || event.button === 2
      || (event.button === 0 && spacePressed.value)) {
    beginPan(event)
    return
  }
  if (event.button !== 0) return
  suppressClick = false
  closeContextMenu()
  closeAiMenu()
  cancelReveal()
  startMarquee(event)
}

function startMarquee(event: PointerEvent) {
  const rect = canvasHost.value?.getBoundingClientRect()
  if (!rect) return
  marquee.active = true
  marquee.additive = isCtrl(event)
  marquee.startX = event.clientX - rect.left
  marquee.startY = event.clientY - rect.top
  marquee.x = marquee.startX
  marquee.y = marquee.startY
  marquee.width = 0
  marquee.height = 0
  marquee.moved = false
  marqueeBase = marquee.additive ? new Set(selectedIds.value) : new Set()
  if (!marquee.additive) clearSelection(false)
  window.addEventListener('pointermove', moveMarquee)
  window.addEventListener('pointerup', endMarquee)
  window.addEventListener('pointercancel', endMarquee)
  event.preventDefault()
}

function moveMarquee(event: PointerEvent) {
  if (!marquee.active) return
  const rect = canvasHost.value?.getBoundingClientRect()
  if (!rect) return
  const currentX = Math.max(0, Math.min(rect.width, event.clientX - rect.left))
  const currentY = Math.max(0, Math.min(rect.height, event.clientY - rect.top))
  if (!marquee.moved && Math.hypot(currentX - marquee.startX, currentY - marquee.startY) < 3) return
  marquee.moved = true
  marquee.x = Math.min(marquee.startX, currentX)
  marquee.y = Math.min(marquee.startY, currentY)
  marquee.width = Math.abs(currentX - marquee.startX)
  marquee.height = Math.abs(currentY - marquee.startY)
  const left = (marquee.x - view.x) / view.scale
  const top = (marquee.y - view.y) / view.scale
  const right = (marquee.x + marquee.width - view.x) / view.scale
  const bottom = (marquee.y + marquee.height - view.y) / view.scale
  const hits = new Set(marqueeBase)
  positionedNodes.value.forEach((node) => {
    if (node.x < right && node.x + node.width > left
        && node.y < bottom && node.y + node.height > top) {
      hits.add(node.id)
    }
  })
  selectedIds.value = hits
}

function endMarquee() {
  if (marquee.active && !marquee.moved && !marquee.additive) {
    clearSelection(true)
  }
  marquee.active = false
  marquee.moved = false
  window.removeEventListener('pointermove', moveMarquee)
  window.removeEventListener('pointerup', endMarquee)
  window.removeEventListener('pointercancel', endMarquee)
}

function descendantIds(node: PositionedNode): Set<string> {
  const ids = new Set<string>()
  const walk = (current: PositionedNode) => {
    ids.add(current.id)
    current.children.forEach((child) => {
      const positioned = visibleNodeById.value.get(child.id)
      if (positioned) walk(positioned)
    })
  }
  walk(node)
  return ids
}

function startNodeDrag(event: PointerEvent, node: PositionedNode) {
  if (event.button === 1) {
    beginPan(event)
    return
  }
  if (event.button !== 0) return
  suppressClick = false
  if (spacePressed.value) {
    beginPan(event)
    return
  }
  closeContextMenu()
  closeAiMenu()
  cancelReveal()
  if (isCtrl(event)) {
    toggleSelected(node.id)
    emit('select', node.structureId || null)
    suppressClick = true
    event.preventDefault()
    return
  }
  if (!selectedIds.value.has(node.id)) {
    selectedIds.value = new Set([node.id])
  }
  activeNodeId.value = node.id
  emit('select', node.structureId || null)
  const ids = new Set<string>()
  selectedIds.value.forEach((id) => {
    const current = visibleNodeById.value.get(id)
    if (current) descendantIds(current).forEach((value) => ids.add(value))
  })
  const base = new Map<string, { x: number; y: number }>()
  ids.forEach((id) => {
    const offset = customOffsets.value[id] ?? { x: 0, y: 0 }
    base.set(id, { x: offset.x, y: offset.y })
  })
  nodeDrag = { startX: event.clientX, startY: event.clientY, base, moved: false }
  window.addEventListener('pointermove', moveNodeDrag)
  window.addEventListener('pointerup', endNodeDrag)
  window.addEventListener('pointercancel', endNodeDrag)
  event.preventDefault()
}

function moveNodeDrag(event: PointerEvent) {
  if (!nodeDrag) return
  const dx = (event.clientX - nodeDrag.startX) / view.scale
  const dy = (event.clientY - nodeDrag.startY) / view.scale
  if (!nodeDrag.moved && Math.hypot(dx, dy) * view.scale < 3) return
  nodeDrag.moved = true
  const next = { ...customOffsets.value }
  nodeDrag.base.forEach((base, id) => {
    next[id] = { x: base.x + dx, y: base.y + dy }
  })
  customOffsets.value = next
}

function endNodeDrag() {
  if (nodeDrag?.moved) {
    persistOffsets()
    suppressClick = true
  }
  nodeDrag = null
  window.removeEventListener('pointermove', moveNodeDrag)
  window.removeEventListener('pointerup', endNodeDrag)
  window.removeEventListener('pointercancel', endNodeDrag)
}

function resetCanvas() {
  resetCustomOffsets()
  fit()
}

function openContextMenu(event: MouseEvent, node: PositionedNode) {
  const rect = canvasHost.value?.getBoundingClientRect()
  if (!rect) return
  if (!selectedIds.value.has(node.id)) {
    selectedIds.value = new Set([node.id])
  }
  activeNodeId.value = node.id
  emit('select', node.structureId || null)
  const horizontalMargin = 220
  contextMenu.value = {
    node,
    x: Math.max(horizontalMargin, Math.min(rect.width - horizontalMargin, event.clientX - rect.left)),
    y: Math.max(170, Math.min(rect.height - 220, event.clientY - rect.top)),
  }
}

function closeContextMenu() {
  contextMenu.value = null
}

function findParentStructureId(node: CanvasNode): string | null {
  if (!node.parentId) return null
  return visibleNodeById.value.get(node.parentId)?.structureId ?? null
}

function findChildStructureId(node: CanvasNode): string | null {
  return node.children.find((child) => child.kind === 'structure')?.structureId ?? null
}

function canvasNodeEvent(node: CanvasNode): CanvasNodeEvent {
  return {
    id: node.id,
    kind: node.kind,
    structureId: node.structureId,
    rowId: node.rowId,
    label: node.label,
    nodeType: node.nodeType,
    failureRole: node.failureRole,
    referenceLinkId: node.referenceLinkId,
    reference: node.reference,
  }
}

function executeNodeAction(action: RadialAction, node: PositionedNode) {
  const allowed = isRadialActionEnabled(action, node.kind, {
    isRoot: Boolean(node.root),
    hasChildren: node.hasChildren,
    readonly: props.readonly,
  })
  if (!allowed) return
  if (action === 'edit') {
    onNodeDoubleClick(node)
  } else if (action === 'delete') {
    if (node.reference && node.referenceLinkId) {
      emit('delete-reference', node.referenceLinkId)
    } else if (node.kind === 'function' || node.kind === 'characteristic') {
      emit('delete-canvas-node', canvasNodeEvent(node))
    } else if (node.rowId) emit('delete-row', node.rowId)
    else if (node.kind === 'structure') emit('delete-node', node.structureId)
  } else if (action === 'parent') {
    const id = findParentStructureId(node)
    if (id) emit('select', id)
  } else if (action === 'child') {
    const id = findChildStructureId(node)
    if (id) emit('select', id)
  } else if (action === 'focus') {
    void focusCanvasNode(node.id)
  } else if (action === 'function') {
    if (node.kind === 'function') emit('edit-node', canvasNodeEvent(node))
    else emit('add-node', { kind: 'function', structureId: node.structureId })
  } else if (action === 'characteristic') {
    if (node.kind === 'characteristic') emit('edit-node', canvasNodeEvent(node))
    else emit('add-node', { kind: 'characteristic', structureId: node.structureId })
  } else if (action === 'failure') {
    emit('add-node', { kind: 'failureMode', structureId: node.structureId })
  } else if (action === 'cause') {
    if (node.reference) {
      if (node.sourceStructureId) {
        emit('focus-reference', {
          structureId: node.sourceStructureId,
          rowId: node.sourceRowId,
          targetKind: node.sourceTargetKind,
        })
      }
    } else if (node.kind === 'failureMode' && node.failureRole === 'processFailure' && node.rowId) {
      emit('link-cause', { structureId: node.structureId, sourceRowId: node.rowId, label: node.label })
    } else if (node.kind === 'failureCause' && node.rowId) {
      emit('edit-node', canvasNodeEvent(node))
    } else {
      emit('add-node', {
        kind: 'failureCause',
        structureId: node.structureId,
        sourceRowId: node.rowId,
        parentKind: node.kind,
        parentRole: node.failureRole,
      })
    }
  } else if (action === 'effect') {
    if (node.reference) {
      if (node.sourceStructureId) {
        emit('focus-reference', {
          structureId: node.sourceStructureId,
          rowId: node.sourceRowId,
          targetKind: node.sourceTargetKind,
        })
      }
    } else if (node.kind === 'failureMode' && node.failureRole === 'processFailure' && node.rowId) {
      emit('link-effect', { structureId: node.structureId, sourceRowId: node.rowId, label: node.label })
    } else if (node.kind === 'failureEffect' && node.rowId) {
      emit('edit-node', canvasNodeEvent(node))
    } else {
      emit('add-node', {
        kind: 'failureEffect',
        structureId: node.structureId,
        sourceRowId: node.rowId,
        parentKind: node.kind,
        parentRole: node.failureRole,
      })
    }
  } else if (action === 'measure') {
    const kind = node.kind === 'detectionControl' ? 'detectionControl' : 'preventionControl'
    if (node.reference) {
      if (node.sourceStructureId) {
        emit('focus-reference', {
          structureId: node.sourceStructureId,
          rowId: node.sourceRowId,
          targetKind: node.sourceTargetKind,
        })
      }
      return
    }
    if (node.rowId) emit('edit-node', { ...canvasNodeEvent(node), kind })
    else emit('add-node', {
      kind,
      structureId: node.structureId,
      sourceRowId: node.rowId,
      parentKind: node.kind,
      parentRole: node.failureRole,
    })
  } else if (action === 'function-network') {
    emit('show-network', {
      kind: 'function',
      structureId: node.structureId,
      rowId: node.rowId,
    })
  } else if (action === 'failure-network') {
    emit('show-network', {
      kind: 'failure',
      structureId: node.structureId,
      rowId: node.rowId,
    })
  } else if (action === 'ai-assist') {
    activeNodeId.value = node.id
    openAiMenu()
  }
}

function runContextAction(action: RadialAction) {
  const node = contextMenu.value?.node
  if (!node) return
  closeContextMenu()
  executeNodeAction(action, node)
}

const activeNode = computed(() =>
  activeNodeId.value ? visibleNodeById.value.get(activeNodeId.value) ?? null : null)

/* ---------------------------------------------------------- AI 气泡菜单 */

const aiMenuTarget = computed<FmeaAiMenuTarget | null>(() => {
  const node = activeNode.value
  const structureId = node?.structureId ?? props.selectedId
  if (!structureId) return null
  const structure = structureById.value.get(structureId)
  return {
    kind: node?.kind ?? 'structure',
    nodeType: node?.nodeType ?? structure?.nodeType ?? null,
    hasFunction: Boolean(structure?.functionDesc?.trim()),
    structureNodeType: structure?.nodeType ?? null,
    failureRole: node?.failureRole ?? null,
  }
})

const aiMenuItems = computed(() =>
  buildAiMenuItems(props.fmeaType, aiMenuTarget.value, props.readonly, props.aiAvailable))

const aiMenuHintText = computed(() =>
  aiMenuHint(aiMenuTarget.value, props.readonly, props.aiAvailable))

const aiMenuStyle = computed(() => ({
  top: `${aiMenuPosition.top}px`,
  right: `${aiMenuPosition.right}px`,
  maxHeight: `${Math.max(180, canvasSize.height - aiMenuPosition.top - 12)}px`,
}))

const aiLayerLabels: Record<FmeaAiLayer, string> = {
  STRUCTURE: '下级结构',
  PROCESS_STEP: '工序',
  WORK_ELEMENT: '工作要素',
  FUNCTION: '功能',
  CHARACTERISTIC: '特性',
  FAILURE: '失效链',
  CAUSE: '失效原因',
  EFFECT: '失效后果',
  PREVENTION: '预防措施',
  DETECTION: '探测措施',
}

const aiBusyLabel = computed(() => {
  const layer = props.aiBusy?.layer
  return layer ? `AI 正在生成${aiLayerLabels[layer]}…` : 'AI 正在生成…'
})

const aiStatusStyle = computed(() => {
  const nodeId = props.aiBusy?.nodeId
  const node = nodeId ? visibleNodeById.value.get(nodeId) : null
  if (node) {
    const left = view.x + node.x * view.scale
    const top = view.y + (node.y + node.height) * view.scale + 6
    if (left >= 0 && left <= canvasSize.width - 100 && top >= 0 && top <= canvasSize.height - 28) {
      return { left: `${left}px`, top: `${top}px` }
    }
  }
  return { right: 'calc(var(--space-7) + 44px)', bottom: '140px' }
})

const aiNewNodeIds = computed(() => {
  const highlight = props.aiHighlight
  const ids = new Set<string>()
  if (!highlight) return ids
  highlight.structureIds.forEach((id) => ids.add(`structure:${id}`))
  highlight.functionStructureIds.forEach((id) => ids.add(`function:${id}`))
  highlight.characteristicIds.forEach((id) => ids.add(`characteristic:${id}`))
  if (!highlight.labels.length && !highlight.rowIds.length) return ids
  const rowIds = new Set(highlight.rowIds)
  const labels = highlight.labels.map((label) => label.trim()).filter(Boolean)
  allCanvasNodes.value.forEach((node) => {
    if (node.rowId && rowIds.has(node.rowId)) {
      ids.add(node.id)
      return
    }
    if (!labels.length) return
    if (node.kind === 'failureMode') {
      if (labels.includes(node.label.trim())) ids.add(node.id)
      return
    }
    if (['failureEffect', 'failureCause', 'preventionControl', 'detectionControl']
      .includes(node.kind)) {
      if (labels.some((label) => node.label.trim() === label
        || node.label.trim().startsWith(label))) {
        ids.add(node.id)
      }
    }
  })
  return ids
})

function isAiNew(node: CanvasNode): boolean {
  return aiNewNodeIds.value.has(node.id)
}

function measureAiMenuPosition() {
  const host = canvasHost.value?.getBoundingClientRect()
  const button = aiButtonRef.value?.getBoundingClientRect()
  if (!host || !button) return
  aiMenuPosition.top = Math.max(8, Math.round(button.top - host.top))
  aiMenuPosition.right = Math.max(8, Math.round(host.right - button.left + 8))
}

function onDocumentPointerDown(event: PointerEvent) {
  const target = event.target
  if (target instanceof Element && (target.closest('.ai-menu')
    || target.closest('.ai-trigger'))) return
  closeAiMenu()
}

function openAiMenu() {
  if (props.readonly || props.aiBusy?.active) return
  measureAiMenuPosition()
  aiMenuOpen.value = true
  document.addEventListener('pointerdown', onDocumentPointerDown, true)
}

function closeAiMenu() {
  if (!aiMenuOpen.value) return
  aiMenuOpen.value = false
  document.removeEventListener('pointerdown', onDocumentPointerDown, true)
}

function toggleAiMenu() {
  if (aiMenuOpen.value) closeAiMenu()
  else openAiMenu()
}

function clearAiHover() {
  if (aiHoverTimer != null) {
    clearTimeout(aiHoverTimer)
    aiHoverTimer = null
  }
}

function onAiHover() {
  if (aiMenuOpen.value || props.readonly || props.aiBusy?.active) return
  clearAiHover()
  aiHoverTimer = setTimeout(() => {
    aiHoverTimer = null
    openAiMenu()
  }, 220)
}

watch(() => props.selectedId, () => closeAiMenu())

function handleAiGenerate(layer: FmeaAiLayer) {
  const target = aiMenuTarget.value
  const node = activeNode.value
  const structureId = node?.structureId ?? props.selectedId
  if (!target || !structureId) {
    closeAiMenu()
    return
  }
  const structure = structureById.value.get(structureId)
  closeAiMenu()
  emit('ai-generate', {
    layer,
    node: {
      id: node?.id ?? `structure:${structureId}`,
      kind: node?.kind ?? 'structure',
      structureId,
      rowId: node?.rowId,
      label: node?.label ?? structure?.name ?? '',
      nodeType: node?.nodeType ?? structure?.nodeType,
    },
  })
}

function cancelReveal() {
  if (revealFrame != null) {
    cancelAnimationFrame(revealFrame)
    revealFrame = null
  }
}

function animateViewTo(node: PositionedNode) {
  cancelReveal()
  measure()
  const targetX = canvasSize.width / 2 - node.centerX * view.scale
  const targetY = canvasSize.height / 2 - node.centerY * view.scale
  if (typeof window !== 'undefined'
    && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) {
    view.x = targetX
    view.y = targetY
    return
  }
  const startX = view.x
  const startY = view.y
  const started = performance.now()
  const duration = 220
  const step = (now: number) => {
    const progress = Math.min(1, (now - started) / duration)
    const eased = 1 - Math.pow(1 - progress, 3)
    view.x = startX + (targetX - startX) * eased
    view.y = startY + (targetY - startY) * eased
    if (progress < 1) {
      revealFrame = requestAnimationFrame(step)
    } else {
      revealFrame = null
    }
  }
  revealFrame = requestAnimationFrame(step)
}

function findRevealNode(result: FmeaAiInlineResult): CanvasNode | null {
  const byId = (id: string) => allCanvasNodes.value.find((node) => node.id === id) ?? null
  for (const id of result.structureIds) {
    const node = byId(`structure:${id}`)
    if (node) return node
  }
  for (const id of result.functionStructureIds) {
    const node = byId(`function:${id}`)
    if (node) return node
  }
  for (const id of result.characteristicIds) {
    const node = byId(`characteristic:${id}`)
    if (node) return node
  }
  const labels = result.labels.map((label) => label.trim()).filter(Boolean)
  for (const label of labels) {
    const exact = allCanvasNodes.value.find((node) => node.label.trim() === label)
    if (exact) return exact
    const prefix = allCanvasNodes.value.find((node) =>
      ['failureEffect', 'failureCause', 'preventionControl', 'detectionControl']
        .includes(node.kind) && node.label.trim().startsWith(label))
    if (prefix) return prefix
  }
  const rowIds = new Set(result.rowIds)
  if (rowIds.size) {
    return allCanvasNodes.value.find((node) => node.rowId && rowIds.has(node.rowId)) ?? null
  }
  return null
}

async function revealAiResult(result: FmeaAiInlineResult) {
  const target = findRevealNode(result)
  if (!target) return
  const nextCollapsed = new Set(collapsedIds.value)
  nextCollapsed.delete(target.id)
  let parentId = target.parentId
  let guard = 0
  while (parentId && guard++ < 20) {
    nextCollapsed.delete(parentId)
    parentId = allCanvasNodes.value.find((node) => node.id === parentId)?.parentId ?? null
  }
  collapsedIds.value = nextCollapsed
  activeNodeId.value = target.id
  emit('select', target.structureId || null)
  await nextTick()
  let visible = visibleNodeById.value.get(target.id)
  if (!visible) {
    await focusCanvasNode(target.id)
    visible = visibleNodeById.value.get(target.id)
  }
  if (visible) {
    activeNodeId.value = target.id
    animateViewTo(visible)
  }
}

const focusBreadcrumb = computed(() => {
  if (!focusedNodeId.value) return []
  const chain: string[] = []
  let node = allCanvasNodes.value.find((item) => item.id === focusedNodeId.value)
  let guard = 0
  while (node && guard++ < 20) {
    chain.unshift(node.label)
    const parentId = node.parentId
    node = parentId ? allCanvasNodes.value.find((item) => item.id === parentId) : undefined
  }
  return ['全部总览', ...chain]
})

function onContextKeyup(event: KeyboardEvent) {
  if (event.code === 'Space') spacePressed.value = false
}

function onContextKeydown(event: KeyboardEvent) {
  const target = event.target as HTMLElement | null
  if (target && (target.isContentEditable
    || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)
    || (typeof target.closest === 'function'
      && target.closest('[contenteditable="true"]')))) return
  if (event.code === 'Space') {
    spacePressed.value = true
    event.preventDefault()
    return
  }
  if (event.key === 'Escape') {
    marquee.active = false
    selectedIds.value = new Set()
    activeNodeId.value = null
  }
  if (event.key === 'Escape' && aiMenuOpen.value) {
    event.preventDefault()
    closeAiMenu()
    return
  }
  if (event.altKey && event.key.toLowerCase() === 'i') {
    event.preventDefault()
    closeContextMenu()
    openAiMenu()
    return
  }
  if (event.key === 'Escape') {
    const hadContextMenu = Boolean(contextMenu.value)
    if (hadContextMenu) closeContextMenu()
    if (focusedNodeId.value) {
      event.preventDefault()
      exitFocus()
      return
    }
    if (hadContextMenu) {
      event.preventDefault()
      return
    }
  }
  if (event.key === 'Delete' || event.key === 'Backspace') {
    const nodes = [...selectedIds.value]
      .map((id) => visibleNodeById.value.get(id))
      .filter((item): item is PositionedNode => Boolean(item))
    if (nodes.length) {
      event.preventDefault()
      closeContextMenu()
      // Delete/Backspace 统一走批量删除：单节点也能拿到统一的确认与约束提示。
      emit('delete-selection', nodes.map(canvasNodeEvent))
      return
    }
  }
  const node = contextMenu.value?.node ?? activeNode.value
  if (!node) return
  let action: RadialAction | null = null
  if (event.key === 'F2') {
    action = 'edit'
  } else if (event.key === 'Delete' || event.key === 'Backspace') {
    action = 'delete'
  } else if (event.altKey) {
    const key = event.key.toLowerCase()
    const mapping: Record<string, RadialAction> = {
      '0': 'parent',
      '1': 'child',
      '2': 'function',
      '3': 'characteristic',
      '4': 'failure',
      '5': 'cause',
      '6': 'effect',
      '7': 'measure',
      f: 'focus',
      q: 'function-network',
      w: 'failure-network',
    }
    action = mapping[key] ?? null
  }
  if (!action) return
  const allowed = isRadialActionEnabled(action, node.kind, {
    isRoot: Boolean(node.root),
    hasChildren: node.hasChildren,
    readonly: props.readonly,
  })
  if (!allowed) return
  event.preventDefault()
  closeContextMenu()
  executeNodeAction(action, node)
}

function onNodeClick(event: MouseEvent | KeyboardEvent, node: PositionedNode) {
  if (suppressClick) {
    suppressClick = false
    return
  }
  closeAiMenu()
  if (isCtrl(event)) {
    toggleSelected(node.id)
    emit('select', node.structureId || null)
    return
  }
  activeNodeId.value = node.id
  if (!selectedIds.value.has(node.id)) {
    selectedIds.value = new Set([node.id])
  }
  emit('select', node.structureId || null)
}

function onNodeDoubleClick(node: PositionedNode) {
  activeNodeId.value = node.id
  if (node.reference) {
    if (node.sourceStructureId) {
      emit('focus-reference', {
        structureId: node.sourceStructureId,
        rowId: node.sourceRowId,
        targetKind: node.sourceTargetKind,
      })
    }
    return
  }
  if (node.kind !== 'structure') {
    emit('edit-node', canvasNodeEvent(node))
    return
  }
  const structure = structureById.value.get(node.structureId)
  if (structure) emit('edit', structure)
}

function nodeClass(node: PositionedNode) {
  return {
    'is-selected': node.id === activeNodeId.value,
    'is-focus': node.id === focusedNodeId.value,
    'is-failure-info': !['structure', 'function'].includes(node.kind),
    'is-reference': Boolean(node.reference),
    'is-manual': Boolean(node.manual),
    'is-element-failure': node.failureRole === 'elementFailure',
    'is-multi-selected': selectedIds.value.has(node.id),
    'level-1': node.structureLevel === 1,
    'level-2': node.structureLevel === 2,
    'level-3': node.structureLevel === 3,
  }
}

function toggleNode(node: PositionedNode) {
  if (!node.hasChildren) return
  const next = new Set(collapsedIds.value)
  if (next.has(node.id)) next.delete(node.id)
  else next.add(node.id)
  collapsedIds.value = next
}

function expandAll() {
  collapsedIds.value = new Set()
}

function collapseAll() {
  collapsedIds.value = new Set(visibleNodes.value.filter((node) => node.hasChildren).map((node) => node.id))
}

function textStart(node: PositionedNode): number {
  if (node.badge) return 37
  if (node.auxLabel) return 62
  return 12
}

function nodeAnchorX(_node: PositionedNode): number {
  // 结构节点与分析节点统一把折叠圆点放在左侧，和节点文字垂直居中。
  return -11
}

const minimap = computed(() => {
  const width = 150
  const height = 98
  const bounds = canvasBounds.value
  const scale = Math.min((width - 12) / Math.max(1, bounds.width), (height - 12) / Math.max(1, bounds.height))
  const offsetX = (width - bounds.width * scale) / 2
  const offsetY = (height - bounds.height * scale) / 2
  const point = (x: number, y: number) => ({
    x: offsetX + (x - bounds.x) * scale,
    y: offsetY + (y - bounds.y) * scale,
  })
  const positions = new Map(positionedNodes.value.map((node) => [node.id, node]))
  const miniNodes = positionedNodes.value.map((node) => {
    const p = point(node.x + node.width / 2, node.y + node.height / 2)
    return { ...p, kind: node.kind, id: node.id }
  })
  const miniEdges = positionedNodes.value
    .filter((node) => node.parentId)
    .map((node) => {
      const parent = node.parentId ? positions.get(node.parentId) : null
      if (!parent) return null
      const start = point(parent.x + parent.width / 2, parent.y + parent.height / 2)
      const end = point(node.x + node.width / 2, node.y + node.height / 2)
      return { id: `${parent.id}-${node.id}`, ...start, x2: end.x, y2: end.y }
    })
    .filter((edge): edge is { id: string; x: number; y: number; x2: number; y2: number } => edge != null)
  const viewRect = point(-view.x / view.scale, -view.y / view.scale)
  return {
    width,
    height,
    scale,
    miniNodes,
    miniEdges,
    viewport: {
      x: viewRect.x,
      y: viewRect.y,
      width: canvasSize.width / view.scale * scale,
      height: canvasSize.height / view.scale * scale,
    },
  }
})

async function exportImage() {
  const content = svgRef.value?.querySelector('.tree-content')
  if (!content) return
  const bounds = canvasBounds.value
  const width = Math.ceil(bounds.width)
  const height = Math.ceil(bounds.height)
  const clone = content.cloneNode(true) as SVGGElement
  clone.removeAttribute('transform')
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
  svg.setAttribute('xmlns', 'http://www.w3.org/2000/svg')
  svg.setAttribute('viewBox', `${bounds.x} ${bounds.y} ${width} ${height}`)
  svg.setAttribute('width', String(width))
  svg.setAttribute('height', String(height))
  const background = document.createElementNS('http://www.w3.org/2000/svg', 'rect')
  background.setAttribute('x', String(bounds.x))
  background.setAttribute('y', String(bounds.y))
  background.setAttribute('width', String(width))
  background.setAttribute('height', String(height))
  background.setAttribute('fill', token('--color-bg-surface', '#ffffff'))
  // 导出的 SVG 脱离页面，读不到 CSS 变量，这里把令牌解析成具体色值再写进去
  const surface = token('--color-bg-surface', '#ffffff')
  const inverse = token('--color-text-inverse', '#ffffff')
  const style = document.createElementNS('http://www.w3.org/2000/svg', 'style')
  style.textContent = `
    .tree-node text{font-family:"Microsoft YaHei","PingFang SC",sans-serif}
    .edges path{fill:none;stroke-width:1.6}
    .structure-shape{fill:${token('--color-node-structure-fill')};stroke:${token('--color-node-structure-stroke')};stroke-width:1}
    .structure-shape.root{fill:${token('--color-node-structure-root')};stroke:${token('--color-node-structure-root-stroke')};stroke-width:1.4}
    .selection-halo{fill:${token('--color-action-primary-soft')};stroke:${token('--color-node-structure')};stroke-width:1.5}
    .tree-node line{stroke:${token('--color-node-structure-edge')};stroke-width:1.3}
    .toggle-dot{fill:${surface};stroke:${token('--color-action-primary-border')};stroke-width:1.5}
    .node-text{dominant-baseline:central;font-size:12px;fill:${token('--color-text-secondary')}}
    .node-text.structure{fill:${token('--color-node-structure')};font-size:13px}
    .node-text.function{fill:${token('--color-node-function')}}.node-text.characteristic{fill:${token('--color-node-characteristic')}}
    .root-text{fill:${inverse};font-size:15px;font-weight:600}
    .node-text.failureMode{fill:${token('--color-node-failure-mode')};font-weight:400}
    .node-text.failureEffect{fill:${token('--color-node-failure-effect')}}
    .node-text.failureCause{fill:${token('--color-node-failure-cause')}}
    .node-text.preventionControl{fill:${token('--color-node-prevention')}}
    .node-text.detectionControl{fill:${token('--color-node-detection')}}
    .type-badge{fill:${surface};stroke:${token('--color-border-strong')};stroke-width:1.2}
    .badge-text{font-family:Arial,sans-serif;font-size:9px;font-weight:700;fill:${token('--color-text-tertiary')}}
  `
  svg.appendChild(background)
  svg.appendChild(style)
  svg.appendChild(clone)
  const svgText = new XMLSerializer().serializeToString(svg)
  const image = new Image()
  const imageUrl = URL.createObjectURL(new Blob([svgText], { type: 'image/svg+xml;charset=utf-8' }))
  try {
    await new Promise<void>((resolve, reject) => {
      image.onload = () => resolve()
      image.onerror = () => reject(new Error('SVG 图片渲染失败'))
      image.src = imageUrl
    })
    const ratio = Math.min(2, 6000 / Math.max(width, height))
    const canvas = document.createElement('canvas')
    canvas.width = Math.max(1, Math.round(width * ratio))
    canvas.height = Math.max(1, Math.round(height * ratio))
    const ctx = canvas.getContext('2d')
    if (!ctx) throw new Error('无法创建图片画布')
    ctx.scale(ratio, ratio)
    ctx.drawImage(image, 0, 0, width, height)
    const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/png'))
    if (!blob) throw new Error('PNG 生成失败')
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = 'FMEA分析树.png'
    link.click()
    URL.revokeObjectURL(url)
    ElMessage.success('分析树图片已导出')
  } catch (error) {
    ElMessage.error((error as Error).message || '导出图片失败')
  } finally {
    URL.revokeObjectURL(imageUrl)
  }
}

onMounted(() => {
  if (canvasHost.value) {
    resizeObserver = new ResizeObserver(() => {
      measure()
      initializeView()
    })
    resizeObserver.observe(canvasHost.value)
  }
  window.addEventListener('keydown', onContextKeydown)
  window.addEventListener('keyup', onContextKeyup)
  nextTick(initializeView)
})

watch(
  () => positionedNodes.value.length,
  () => nextTick(initializeView),
)

watch(() => props.selectedId, (id) => {
  if (contextMenu.value && contextMenu.value.node.structureId !== id) closeContextMenu()
  const currentActive = activeNodeId.value ? visibleNodeById.value.get(activeNodeId.value) : null
  if (!id) activeNodeId.value = null
  else if (!currentActive || currentActive.structureId !== id) activeNodeId.value = `structure:${id}`
  if (id) {
    const next = new Set(collapsedIds.value)
    let node = structureById.value.get(id)
    while (node?.parentId) {
      next.delete(`structure:${node.parentId}`)
      node = structureById.value.get(node.parentId)
    }
    if (next.size !== collapsedIds.value.size) collapsedIds.value = next
  }
}, { immediate: true })

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  window.removeEventListener('keydown', onContextKeydown)
  window.removeEventListener('keyup', onContextKeyup)
  endPan()
  endMarquee()
  endNodeDrag()
  clearAiHover()
  closeAiMenu()
  cancelReveal()
})

defineExpose({
  focusStructure,
  focusCanvasNode,
  exitFocus,
  fit,
  resetView,
  zoomIn,
  zoomOut,
  exportImage,
  expandAll,
  collapseAll,
  revealAiResult,
})
</script>

<template>
  <div ref="canvasHost" class="fmea-tree-canvas" :class="{ 'is-panning': panning }">
    <svg
      ref="svgRef"
      class="tree-svg"
      :viewBox="`0 0 ${canvasSize.width} ${canvasSize.height}`"
      role="tree"
      aria-label="FMEA 结构、功能与失效分析树"
      @wheel.prevent="onWheel"
      @pointerdown="onCanvasPointerDown"
      @contextmenu.prevent
    >
      <g class="tree-content" :transform="canvasTransform">
        <g class="edges">
          <path v-for="edge in edges" :key="edge.id" :d="edge.path" :stroke="edge.color"
                :stroke-dasharray="edge.dashed ? '5 4' : undefined" />
        </g>
        <g
          v-for="node in positionedNodes"
          :key="node.id"
          class="tree-node"
          :class="[node.kind, nodeClass(node)]"
          :transform="`translate(${node.x} ${node.y})`"
          role="treeitem"
          tabindex="0"
          @pointerdown.stop="startNodeDrag($event, node)"
          @click.stop="onNodeClick($event, node)"
          @dblclick.stop="onNodeDoubleClick(node)"
          @contextmenu.prevent.stop="openContextMenu($event, node)"
          @keydown.enter="onNodeClick($event, node)"
        >
          <rect
            v-if="isAiNew(node)"
            :key="`ai-new-${node.id}-${aiHighlight?.nonce ?? 0}`"
            class="ai-new-halo"
            x="-9"
            y="-5"
            :width="node.width + 18"
            :height="node.height + 10"
            rx="8"
          />
          <rect
            v-if="node.kind === 'structure'"
            class="structure-shape"
            :class="{ root: node.root, 'level-1': node.structureLevel === 1,
                      'level-2': node.structureLevel === 2,
                      'level-3': node.structureLevel === 3 }"
            :width="node.width"
            :height="node.height"
            rx="5"
          />
          <rect
            v-else-if="node.id === focusedNodeId"
            class="focus-shape"
            :width="node.width"
            :height="node.height"
            rx="5"
          />
          <rect
            v-else-if="node.id === activeNodeId"
            class="selection-halo"
            x="-7"
            y="-3"
            :width="node.width + 14"
            :height="node.height + 6"
            rx="6"
          />
          <circle
            v-if="node.hasChildren"
            class="toggle-dot"
            :class="{ large: node.kind === 'structure' }"
            :cx="nodeAnchorX(node)"
            :cy="firstLineCenterY(node)"
            :r="node.kind === 'structure' ? 6.5 : 5"
            @click.stop="toggleNode(node)"
          />
          <circle
            v-else
            class="leaf-mark"
            :cx="nodeAnchorX(node)"
            :cy="firstLineCenterY(node)"
            r="3"
          />
          <line
            v-if="node.hasChildren"
            :x1="nodeAnchorX(node) - 3"
            :x2="nodeAnchorX(node) + 3"
            :y1="firstLineCenterY(node)"
            :y2="firstLineCenterY(node)"
          />
          <line
            v-if="node.hasChildren && collapsedIds.has(node.id)"
            :x1="nodeAnchorX(node)"
            :x2="nodeAnchorX(node)"
            :y1="firstLineCenterY(node) - 3"
            :y2="firstLineCenterY(node) + 3"
          />
          <template v-if="node.badge">
            <rect class="type-badge" :class="node.kind" x="9" :y="firstLineCenterY(node) - 8"
                  width="23" height="16" rx="3" />
            <text class="badge-text" :class="node.kind" x="20.5" :y="firstLineCenterY(node) + 4"
                  text-anchor="middle">{{ node.badge }}</text>
          </template>
          <template v-else-if="node.auxLabel">
            <rect class="aux-badge" x="9" :y="firstLineCenterY(node) - 8"
                  width="46" height="16" rx="3" />
            <text class="aux-text" x="32" :y="firstLineCenterY(node) + 4"
                  text-anchor="middle">{{ node.auxLabel }}</text>
          </template>
          <text
            v-if="node.kind === 'structure' && node.root"
            class="node-text root-text"
            :class="{ 'focus-text': node.id === focusedNodeId }"
            :x="node.width / 2"
            :y="firstLineCenterY(node)"
            text-anchor="middle"
          >
            <tspan v-for="(line, index) in node.lines" :key="index"
                   :x="node.width / 2" :dy="index === 0 ? 0 : (node.lineHeight ?? 18)">
              {{ line }}
            </tspan>
          </text>
          <text
            v-else
            class="node-text"
            :class="node.kind"
            :data-focus="node.id === focusedNodeId ? 'true' : undefined"
            :x="textStart(node)"
            :y="firstLineCenterY(node)"
          >
            <tspan v-for="(line, index) in node.lines" :key="index"
                   :x="textStart(node)" :dy="index === 0 ? 0 : (node.lineHeight ?? 18)">
              {{ line }}
            </tspan>
          </text>
          <title>{{ node.label }}{{ node.detail ? ` · ${node.detail}` : '' }}</title>
        </g>
      </g>
      <rect v-if="marquee.active && marquee.moved" class="marquee-box"
            :x="marquee.x" :y="marquee.y" :width="marquee.width" :height="marquee.height" />
    </svg>

    <FmeaRadialMenu v-if="contextMenu" :x="contextMenu.x" :y="contextMenu.y"
                    :node-kind="contextMenu.node.kind" :is-root="Boolean(contextMenu.node.root)"
                    :has-children="contextMenu.node.hasChildren" :readonly="readonly"
                    @close="closeContextMenu" @action="runContextAction" />

    <FmeaAiMenu v-if="aiMenuOpen" :items="aiMenuItems" :hint="aiMenuHintText"
                :busy="Boolean(aiBusy?.active)" :style="aiMenuStyle"
                @generate="handleAiGenerate" @close="closeAiMenu" />

    <div v-if="aiBusy?.active" class="ai-inline-status" :style="aiStatusStyle" role="status">
      <span class="ai-status-spinner" />
      <span>{{ aiBusyLabel }}</span>
    </div>

    <div v-if="focusedNodeId" class="focus-bar">
      <span class="focus-breadcrumb">
        <template v-for="(item, index) in focusBreadcrumb" :key="`${item}-${index}`">
          <i v-if="index">›</i><b>{{ item }}</b>
        </template>
      </span>
      <button type="button" title="退出聚焦（Esc）" @click="exitFocus">退出聚焦 · Esc</button>
    </div>

    <div class="tree-legend" :class="{ 'has-focus': focusedNodeId }">
      <span><i class="line structure" />结构</span>
      <span><i class="line function" />功能</span>
      <span><i class="line characteristic" />特性/要求</span>
      <span><i class="line failure-chain" />失效链 FM · FE · FC · PC/DC</span>
      <span>{{ positionedNodes.length }} 个可见节点</span>
    </div>

    <div class="zoom-toolbar">
      <button ref="aiButtonRef" type="button" class="ai-trigger"
              :class="{ 'is-ai-busy': aiBusy?.active }"
              :disabled="readonly || aiBusy?.active"
              :aria-expanded="aiMenuOpen"
              aria-haspopup="menu"
              :title="aiBusy?.active ? 'AI 正在生成' : 'AI 辅助生成（Alt+I）'"
              @click="toggleAiMenu"
              @mouseenter="onAiHover"
              @mouseleave="clearAiHover">AI</button>
      <button type="button" title="缩小" @click="zoomOut">−</button>
      <button type="button" title="放大" @click="zoomIn">＋</button>
      <button type="button" title="适应画布" @click="fit">◎</button>
      <button type="button" title="复位排版与视图" @click="resetCanvas">↺</button>
      <button type="button" title="导出图片" @click="exportImage">图</button>
      <button type="button" title="展开全部" @click="expandAll">全</button>
      <button type="button" title="收起全部" @click="collapseAll">收</button>
    </div>

    <svg class="minimap" :viewBox="`0 0 ${minimap.width} ${minimap.height}`" aria-hidden="true">
      <path v-for="edge in minimap.miniEdges" :key="edge.id"
            :d="`M ${edge.x} ${edge.y} H ${(edge.x + edge.x2) / 2} V ${edge.y2} H ${edge.x2}`" />
      <circle v-for="node in minimap.miniNodes" :key="node.id"
              :cx="node.x" :cy="node.y" r="1.8" :class="node.kind" />
      <rect class="viewport" :x="minimap.viewport.x" :y="minimap.viewport.y"
            :width="minimap.viewport.width" :height="minimap.viewport.height" />
    </svg>

    <el-empty v-if="!structures.length" class="canvas-empty"
              description="还没有 FMEA 结构，请先引用产品结构树或映射 PFD" />
  </div>
</template>

<style scoped lang="scss">
.fmea-tree-canvas {
  position: relative;
  width: 100%;
  /* 视口高度减去顶栏、页面页头、视图页签、分析工具栏与内容区内边距，
   * 与全局 .page / AppLayout 的骨架高度保持一致，避免整页出现滚动条 */
  height: calc(100vh - 240px);
  min-height: 570px;
  overflow: hidden;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-surface);
  cursor: grab;

  &.is-panning {
    cursor: grabbing;
  }
}

.tree-svg {
  display: block;
  width: 100%;
  height: 100%;
  touch-action: none;
  user-select: none;
}

.edges path {
  fill: none;
  stroke-width: 1.6;
}

.tree-node {
  cursor: grab;
  outline: none;

  &:active {
    cursor: grabbing;
  }

  &.is-multi-selected {
    filter: drop-shadow(0 0 3px var(--color-action-primary));
  }

  &.is-multi-selected .structure-shape {
    stroke: var(--color-action-primary);
    stroke-width: 2.6;
  }
}

.marquee-box {
  fill: rgba(64, 158, 255, 0.14);
  stroke: var(--color-action-primary);
  stroke-width: 1.2;
  stroke-dasharray: 5 3;
  pointer-events: none;
}

.ai-new-halo {
  fill: var(--color-action-primary-soft);
  stroke: var(--color-action-primary-border);
  stroke-width: 1.5;
  pointer-events: none;
  animation: ai-halo 1.6s var(--ease-standard) both;
}

@keyframes ai-halo {
  0% { opacity: 0; }
  14% { opacity: 1; }
  70% { opacity: 0.85; }
  100% { opacity: 0; }
}

.structure-shape {
  fill: var(--color-node-structure-fill);
  stroke: var(--color-node-structure-stroke);
  stroke-width: 1;

  &.root,
  &.level-1 {
    fill: var(--color-node-structure-root);
    stroke: var(--color-node-structure-root-stroke);
    stroke-width: 1.4;
  }

  &.level-2 {
    fill: var(--color-action-primary);
    stroke: var(--color-action-primary);
    stroke-width: 1.2;
  }

  &.level-3 {
    fill: var(--color-bg-surface);
    stroke: var(--color-action-primary-border);
    stroke-width: 1.4;
  }
}

.tree-node.level-1 .node-text,
.tree-node.level-2 .node-text {
  fill: var(--color-text-inverse);
}

.tree-node.level-3 .node-text {
  fill: var(--color-node-structure);
  font-weight: 600;
}

.tree-node.is-reference .node-text {
  font-style: italic;
}

.tree-node.is-reference .type-badge {
  stroke-dasharray: 3 2;
}

.tree-node.is-element-failure .node-text {
  fill: var(--color-node-failure-mode);
  font-weight: 500;
}

.tree-node.is-selected .structure-shape:not(.root) {
  stroke: var(--color-node-structure);
  stroke-width: 2;
}

.tree-node.is-selected .structure-shape.root {
  stroke: var(--color-text-primary);
  stroke-width: 2.5;
}

.tree-node.is-selected .node-text:not(.root-text) {
  font-weight: 700;
}

.tree-node.is-focus .structure-shape,
.focus-shape {
  fill: var(--color-bg-inverse);
  stroke: var(--color-text-primary);
  stroke-width: 2.4;
}

.node-text[data-focus="true"],
.node-text.focus-text {
  fill: var(--color-text-inverse) !important;
  font-weight: 700;
}

.selection-halo {
  fill: var(--color-action-primary-soft);
  stroke: var(--color-node-structure);
  stroke-width: 1.5;
}

.leaf-mark {
  fill: var(--color-bg-surface);
  stroke: var(--color-node-structure-edge);
  stroke-width: 1.3;
  pointer-events: none;
}

.toggle-dot {
  fill: var(--color-bg-surface);
  stroke: var(--color-action-primary-border);
  stroke-width: 1.5;

  &.large {
    stroke-width: 1.8;
  }

  &.active {
    cursor: pointer;
  }
}

.tree-node line {
  stroke: var(--color-node-structure-edge);
  stroke-width: 1.3;
  pointer-events: none;
}

.node-text {
  /* central 按整个 em 框居中；middle 只对 x-height 居中，
     中文字形比 x-height 高，看起来会偏低。 */
  dominant-baseline: central;
  font-family: var(--font-family-sans);
  font-size: 12px;
  fill: var(--color-text-secondary);

  &.structure {
    fill: var(--color-node-structure);
    font-size: 13px;
  }

  &.function {
    fill: var(--color-node-function);
  }

  &.characteristic {
    fill: var(--color-node-characteristic);
  }

  &.failureMode {
    fill: var(--color-node-failure-mode);
    font-weight: 400;
  }

  &.failureEffect {
    fill: var(--color-node-failure-effect);
  }

  &.failureCause {
    fill: var(--color-node-failure-cause);
  }

  &.preventionControl {
    fill: var(--color-node-prevention);
  }

  &.detectionControl {
    fill: var(--color-node-detection);
  }
}

.root-text {
  fill: var(--color-text-inverse);
  font-size: 15px;
  font-weight: 600;
}

.type-badge {
  fill: var(--color-bg-surface);
  stroke: var(--color-border-strong);
  stroke-width: 1.2;

  &.failureMode { stroke: var(--color-node-failure-mode); }
  &.failureEffect { stroke: var(--color-node-failure-effect); }
  &.failureCause { stroke: var(--color-node-failure-cause); }
  &.preventionControl { stroke: var(--color-node-prevention); }
  &.detectionControl { stroke: var(--color-node-detection); }
}

.badge-text {
  fill: var(--color-text-tertiary);
  font-family: var(--font-family-mono);
  font-size: 9px;
  font-weight: 700;

  &.failureEffect { fill: var(--color-node-failure-effect); }
  &.failureCause { fill: var(--color-node-failure-cause); }
  &.preventionControl { fill: var(--color-node-prevention); }
  &.detectionControl { fill: var(--color-node-detection); }
}

.aux-badge {
  fill: var(--color-status-danger-soft);
  stroke: var(--color-status-danger-border);
  stroke-width: 1;
}

.aux-text {
  fill: var(--color-status-danger);
  font-family: var(--font-family-sans);
  font-size: 9px;
  font-weight: 600;
}

.tree-legend {
  position: absolute;
  top: var(--space-4);
  left: var(--space-5);
  display: flex;
  align-items: center;
  gap: var(--space-5);
  padding: var(--space-2) var(--space-4);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  color: var(--color-text-tertiary);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
  font-size: var(--font-size-2xs);

  &.has-focus {
    top: 52px;
  }

  span {
    display: inline-flex;
    align-items: center;
    gap: var(--space-2);
  }

  .line {
    display: inline-block;
    width: 16px;
    height: 2px;
    background: var(--color-node-structure-edge);

    &.function {
      background: var(--color-node-function-edge);
    }

    &.characteristic {
      background: var(--color-node-characteristic-edge);
    }

    &.failure-chain {
      background: linear-gradient(
        90deg,
        var(--color-node-structure-edge),
        var(--color-node-failure-effect-edge),
        var(--color-node-failure-cause-edge),
        var(--color-node-prevention-edge)
      );
    }
  }
}

/* 聚焦提示条与缩放条统一 32px 控件高度，和 Element Plus 工具栏同一档 */
.focus-bar {
  position: absolute;
  top: var(--space-4);
  left: var(--space-5);
  right: 180px;
  z-index: 4;
  display: flex;
  align-items: center;
  gap: var(--space-5);
  height: var(--control-height);
  padding: 0 var(--space-2) 0 var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);

  .focus-breadcrumb {
    display: flex;
    flex: 1;
    align-items: center;
    gap: var(--space-2);
    min-width: 0;
    overflow: hidden;
    color: var(--color-text-secondary);
    font-size: var(--font-size-xs);
    white-space: nowrap;

    b {
      overflow: hidden;
      max-width: 180px;
      font-weight: var(--font-weight-medium);
      text-overflow: ellipsis;
    }

    i {
      color: var(--color-text-placeholder);
      font-style: normal;
    }
  }

  button {
    flex: none;
    height: 28px;
    padding: 0 var(--space-4);
    border: 1px solid var(--color-border);
    border-radius: var(--radius-sm);
    color: var(--color-text-secondary);
    background: var(--color-bg-surface);
    font-size: var(--font-size-xs);
    cursor: pointer;
    transition: border-color var(--duration-fast) var(--ease-standard),
      color var(--duration-fast) var(--ease-standard);

    &:hover {
      border-color: var(--color-action-primary);
      color: var(--color-action-primary);
    }
  }
}

.ai-inline-status {
  position: absolute;
  z-index: 14;
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  max-width: 240px;
  padding: 4px var(--space-3);
  border: 1px solid var(--color-border-subtle);
  border-radius: var(--radius-full);
  color: var(--color-text-secondary);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-sm);
  font-size: var(--font-size-2xs);
  pointer-events: none;
  white-space: nowrap;
}

.ai-status-spinner {
  width: 10px;
  height: 10px;
  flex: none;
  border: 1.5px solid var(--color-action-primary-border);
  border-top-color: var(--color-action-primary);
  border-radius: 50%;
  animation: ai-spin 0.8s linear infinite;
}

@keyframes ai-spin {
  to { transform: rotate(360deg); }
}

@keyframes ai-breathe {
  0%, 100% { background: transparent; }
  50% { background: var(--color-action-primary-soft); }
}

@media (prefers-reduced-motion: reduce) {
  .ai-new-halo {
    animation: none;
    opacity: 0.9;
  }

  .ai-status-spinner {
    animation: none;
    border-top-color: var(--color-action-primary-border);
  }
}

.zoom-toolbar {
  position: absolute;
  right: var(--space-7);
  bottom: 132px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-lg);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-md);

  button {
    width: var(--control-height);
    height: var(--control-height);
    border: 0;
    border-bottom: 1px solid var(--color-border-subtle);
    color: var(--color-text-secondary);
    background: transparent;
    font-size: var(--font-size-lg);
    cursor: pointer;
    transition: background-color var(--duration-fast) var(--ease-standard),
      color var(--duration-fast) var(--ease-standard);

    &:last-child {
      border-bottom: 0;
    }

    &:hover {
      background: var(--color-bg-subtle);
      color: var(--color-text-primary);
    }

    &.ai-trigger {
      color: var(--color-action-primary);
      font-family: var(--font-family-mono);
      font-size: var(--font-size-sm);
      font-weight: var(--font-weight-bold);

      &.is-ai-busy {
        animation: ai-breathe 1.2s var(--ease-standard) infinite;
      }

      &:disabled {
        color: var(--color-text-disabled);
        cursor: not-allowed;
      }
    }

    &:focus-visible {
      outline: 2px solid var(--color-border-focus);
      outline-offset: -2px;
    }
  }
}

.minimap {
  position: absolute;
  right: var(--space-7);
  bottom: var(--space-6);
  width: 150px;
  height: 98px;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-sm);
  background: var(--color-bg-surface);
  box-shadow: var(--shadow-xs);
  overflow: hidden;

  path {
    fill: none;
    stroke: var(--color-border-strong);
    stroke-width: 0.7;
  }

  circle {
    fill: var(--color-node-structure-edge);

    &.function {
      fill: var(--color-node-function-edge);
    }

    &.characteristic {
      fill: var(--color-node-characteristic-edge);
    }

    &.failureMode {
      fill: var(--color-node-failure-mode-edge);
    }

    &.failureEffect {
      fill: var(--color-node-failure-effect-edge);
    }

    &.failureCause {
      fill: var(--color-node-failure-cause-edge);
    }

    &.preventionControl {
      fill: var(--color-node-prevention-edge);
    }

    &.detectionControl {
      fill: var(--color-node-detection-edge);
    }
  }

  .viewport {
    fill: var(--color-action-primary-soft);
    stroke: var(--color-action-primary);
    stroke-width: 1.4;
  }
}

.canvas-empty {
  position: absolute;
  inset: 52px 0 0;
  background: var(--color-bg-surface);
}
</style>
