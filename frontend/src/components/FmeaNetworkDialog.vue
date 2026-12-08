<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch } from 'vue'
import type { FmeaRelationLink, FmeaRow, FmeaStructure } from '@/api/quality'
import {
  failureCauseLabel,
  flattenStructures,
  functionLabel,
  groupFailureModes,
  otherRelationEnd,
  relationSide,
  rowsByStructure,
  structureById,
  structureTitle,
  type FailureGroup,
} from '@/utils/fmeaRelations'

const props = defineProps<{
  modelValue: boolean
  mode: 'function' | 'failure'
  focusId: string | null
  structures: FmeaStructure[]
  rows: FmeaRow[]
  relations: FmeaRelationLink[]
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
}>()

type NodeKind = 'focus' | 'function' | 'upper' | 'lower' | 'effect' | 'failure' | 'cause'
type LineTone = 'function' | 'characteristic' | 'failure' | 'muted'

interface NetLine {
  text: string
  tone: LineTone
}

interface NetNode {
  id: string
  kind: NodeKind
  title: string | null
  titleLines: string[]
  lineLines: NetLine[]
  width: number
  height: number
  x: number
  y: number
}

interface NetEdge {
  id: string
  from: string
  to: string
  color: string
  path: string
}

const GREEN = '#16a34a'
const RED = '#dc2626'
const AMBER = '#d97706'

const NODE_STYLE: Record<NodeKind, { stroke: string; fill: string; text: string }> = {
  focus: { stroke: '#2563eb', fill: '#eff6ff', text: '#1d4ed8' },
  function: { stroke: '#86efac', fill: '#f0fdf4', text: '#15803d' },
  upper: { stroke: '#86efac', fill: '#f0fdf4', text: '#15803d' },
  lower: { stroke: '#86efac', fill: '#f0fdf4', text: '#15803d' },
  effect: { stroke: '#fbbf24', fill: '#fffbeb', text: '#b45309' },
  failure: { stroke: '#fca5a5', fill: '#fef2f2', text: '#b91c1c' },
  cause: { stroke: '#fdba74', fill: '#fff7ed', text: '#c2410c' },
}

const currentFocusId = ref<string | null>(null)
const showFunctionText = ref(true)
const hiddenStructures = ref(new Set<string>())
const view = reactive({ scale: 1, x: 40, y: 40 })
const viewportRef = ref<HTMLDivElement>()
const svgRef = ref<SVGSVGElement>()
const panning = ref(false)
let panStart = { x: 0, y: 0, vx: 0, vy: 0 }

const structuresFlat = computed(() => flattenStructures(props.structures))
const index = computed(() => structureById(props.structures))
const rowsMap = computed(() => rowsByStructure(props.rows))
const current = computed(() =>
  currentFocusId.value ? index.value.get(currentFocusId.value) ?? null : null)

const focusOptions = computed(() => structuresFlat.value.map((structure) => ({
  value: structure.id,
  label: `${structureTitle(structure)}（${structure.nodeType}）`,
})))

const title = computed(() => {
  const label = props.mode === 'function' ? '功能网' : '失效网'
  return current.value ? `${structureTitle(current.value)} · ${label}` : label
})

/* ------------------------------------------------------------ 失效网过滤 */

const failureLowerStructures = computed<FmeaStructure[]>(() => {
  const focus = current.value
  if (!focus) return []
  const anchors = new Set(groupFailureModes(rowsMap.value.get(focus.id) ?? [])
    .map((group) => group.anchor.id))
  const map = new Map<string, FmeaStructure>()
  props.relations
    .filter((link) => link.linkKind === 'FAILURE')
    .filter((link) => anchors.has(link.sourceId) || anchors.has(link.targetId))
    .forEach((link) => {
      const anchor = anchors.has(link.sourceId) ? link.sourceId : link.targetId
      if (relationSide(link, anchor) !== 'DOWN') return
      const other = otherRelationEnd(link, anchor)
      const row = props.rows.find((item) => item.id === other)
      const structure = row?.structureId ? index.value.get(row.structureId) : undefined
      if (structure) map.set(structure.id, structure)
    })
  return [...map.values()]
})

function toggleStructureVisible(id: string) {
  const next = new Set(hiddenStructures.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  hiddenStructures.value = next
}

/* ------------------------------------------------------------ 图数据 */

function measure(text: string, font: number): number {
  return [...text].reduce((width, char) =>
    width + (/[\u0000-ÿ]/.test(char) ? font * 0.58 : font), 0)
}

function wrapText(text: string, maxWidth: number, font: number): string[] {
  const lines: string[] = []
  let currentLine = ''
  for (const char of [...text]) {
    const candidate = currentLine + char
    if (currentLine && measure(candidate, font) > maxWidth) {
      lines.push(currentLine)
      currentLine = char
    } else {
      currentLine = candidate
    }
  }
  if (currentLine) lines.push(currentLine)
  return lines.length ? lines : ['']
}

function createNode(
  id: string,
  kind: NodeKind,
  titleText: string | null,
  lines: NetLine[],
): NetNode {
  const texts = [titleText ?? '', ...lines.map((line) => line.text)].filter(Boolean)
  const width = Math.min(320, Math.max(150,
    Math.max(0, ...texts.map((text) => measure(text, 13))) + 30))
  const innerWidth = width - 24
  const titleLines = titleText ? wrapText(titleText, innerWidth, 13) : []
  const lineLines = lines.flatMap((line) =>
    wrapText(line.text, innerWidth, 11.5).map((text) => ({ text, tone: line.tone })))
  const height = 14 + titleLines.length * 18 + lineLines.length * 16 + 8
  return {
    id,
    kind,
    title: titleText,
    titleLines,
    lineLines,
    width,
    height: Math.max(44, height),
    x: 0,
    y: 0,
  }
}

function layoutGraph(
  columns: NetNode[][],
  edgeDefs: { id: string; from: string; to: string; color: string }[],
): { nodes: NetNode[]; edges: NetEdge[]; width: number; height: number } {
  const gapX = 90
  const gapY = 26
  const pad = 40
  const widths = columns.map((column) => Math.max(140, ...column.map((node) => node.width)))
  let x = pad
  columns.forEach((column, columnIndex) => {
    column.forEach((node) => {
      node.x = x + (widths[columnIndex] - node.width) / 2
    })
    x += widths[columnIndex] + gapX
  })
  const totalWidth = Math.max(1, x - gapX + pad)
  const columnHeights = columns.map((column) =>
    column.reduce((height, node) => height + node.height, 0)
    + Math.max(0, column.length - 1) * gapY)
  const maxHeight = Math.max(0, ...columnHeights)
  columns.forEach((column, columnIndex) => {
    let y = pad + (maxHeight - columnHeights[columnIndex]) / 2
    column.forEach((node) => {
      node.y = y
      y += node.height + gapY
    })
  })
  const nodeById = new Map(columns.flat().map((node) => [node.id, node]))
  const edges = edgeDefs.flatMap((edge) => {
    const from = nodeById.get(edge.from)
    const to = nodeById.get(edge.to)
    if (!from || !to) return []
    const x1 = from.x + from.width
    const y1 = from.y + from.height / 2
    const x2 = to.x
    const y2 = to.y + to.height / 2
    const mid = (x1 + x2) / 2
    return [{
      ...edge,
      path: `M ${x1} ${y1} C ${mid} ${y1}, ${mid} ${y2}, ${x2} ${y2}`,
    }]
  })
  return {
    nodes: columns.flat(),
    edges,
    width: totalWidth,
    height: Math.max(1, maxHeight + pad * 2),
  }
}

function uniqueStructures(list: (FmeaStructure | undefined)[]): FmeaStructure[] {
  const seen = new Set<string>()
  return list.filter((structure): structure is FmeaStructure => {
    if (!structure || seen.has(structure.id)) return false
    seen.add(structure.id)
    return true
  })
}

function structureOfRow(row: FmeaRow): FmeaStructure | null {
  return row.structureId ? index.value.get(row.structureId) ?? null : null
}

function makeFocusNode(structure: FmeaStructure): NetNode {
  return createNode(`focus-${structure.id}`, 'focus', structureTitle(structure),
    [{ text: structure.nodeType, tone: 'muted' }])
}

function makeFunctionNode(
  id: string,
  kind: 'upper' | 'lower' | 'function',
  structure: FmeaStructure,
  subline: string,
): NetNode {
  return createNode(id, kind, functionLabel(structure), [{ text: subline, tone: 'muted' }])
}

function buildFunctionGraph() {
  const focus = current.value
  if (!focus) return layoutGraph([[createNode('empty', 'focus', '请选择结构', [])]], [])
  const focusLinks = props.relations
    .filter((link) => link.linkKind === 'FUNCTION')
    .filter((link) => link.sourceId === focus.id || link.targetId === focus.id)
  const upperStructures = uniqueStructures(focusLinks
    .filter((link) => relationSide(link, focus.id) === 'UP')
    .map((link) => index.value.get(otherRelationEnd(link, focus.id))))
    .filter((structure) => Boolean(structure.functionDesc?.trim()))
  const lowerStructures = uniqueStructures(focusLinks
    .filter((link) => relationSide(link, focus.id) === 'DOWN')
    .map((link) => index.value.get(otherRelationEnd(link, focus.id))))
    .filter((structure) => Boolean(structure.functionDesc?.trim()))

  const focusNode = makeFocusNode(focus)
  const hasLinks = upperStructures.length + lowerStructures.length > 0
  if (!hasLinks) {
    return layoutGraph([[focusNode]], [])
  }

  const upperNodes = upperStructures.map((structure) =>
    makeFunctionNode(`fun-up-${structure.id}`, 'upper', structure,
      `上级 · ${structureTitle(structure)}`))
  const functionNode = createNode(`fun-focus-${focus.id}`, 'function',
    functionLabel(focus),
    (focus.characteristics ?? []).map((item) => ({
      text: `特性：${item.code ? `${item.code} ` : ''}${item.description}`,
      tone: 'characteristic' as LineTone,
    })))
  const lowerNodes = lowerStructures.map((structure) =>
    makeFunctionNode(`fun-down-${structure.id}`, 'lower', structure,
      `${structure.workElementCategory ? `${structure.workElementCategory}:` : ''}${structure.name}`))

  const edgeDefs = [
    ...upperNodes.map((node) => ({
      id: `e-${node.id}`, from: node.id, to: focusNode.id, color: GREEN,
    })),
    { id: 'e-focus-function', from: focusNode.id, to: functionNode.id, color: GREEN },
    ...lowerNodes.map((node) => ({
      id: `e-${node.id}`, from: functionNode.id, to: node.id, color: GREEN,
    })),
  ]
  return layoutGraph(
    [upperNodes, [focusNode], [functionNode], lowerNodes].filter((column) => column.length),
    edgeDefs,
  )
}

function makeFailureModeNode(group: FailureGroup, focus: FmeaStructure): NetNode {
  if (!showFunctionText.value) {
    return createNode(`fm-${group.anchor.id}`, 'failure', group.label, [])
  }
  const lines: NetLine[] = []
  if (focus.functionDesc?.trim()) {
    lines.push({ text: `功能：${focus.functionDesc}`, tone: 'function' })
  }
  ;(focus.characteristics ?? []).forEach((item) => {
    lines.push({
      text: `特性：${item.code ? `${item.code} ` : ''}${item.description}`,
      tone: 'characteristic',
    })
  })
  lines.push({ text: group.label, tone: 'failure' })
  return createNode(`fm-${group.anchor.id}`, 'failure', null, lines)
}

function makeFailureEffectNode(row: FmeaRow): NetNode {
  const structure = structureOfRow(row)
  return createNode(`fe-${row.id}`, 'effect',
    row.feDesc?.trim() || row.fmDesc?.trim() || '失效影响未填写',
    [{ text: `上级 · ${structure ? structureTitle(structure) : '未知结构'}`, tone: 'muted' }])
}

function makeFailureCauseNode(row: FmeaRow): NetNode {
  const structure = structureOfRow(row)
  const prefix = structure?.workElementCategory ? `${structure.workElementCategory}:` : ''
  return createNode(`fc-${row.id}`, 'cause', failureCauseLabel(row),
    [{ text: `${prefix}${structure?.name ?? '未知结构'}`, tone: 'muted' }])
}

function buildFailureGraph() {
  const focus = current.value
  if (!focus) return layoutGraph([[createNode('empty', 'focus', '请选择结构', [])]], [])
  const groups = groupFailureModes(rowsMap.value.get(focus.id) ?? [])
  const anchors = new Set(groups.map((group) => group.anchor.id))
  const focusLinks = props.relations
    .filter((link) => link.linkKind === 'FAILURE')
    .filter((link) => anchors.has(link.sourceId) || anchors.has(link.targetId))

  const focusNode = makeFocusNode(focus)
  if (!focusLinks.length) {
    return layoutGraph([[focusNode]], [])
  }

  const effectRows = new Map<string, FmeaRow>()
  const causeRows = new Map<string, FmeaRow>()
  const fmNodes: NetNode[] = []
  const edgeDefs: { id: string; from: string; to: string; color: string }[] = []

  groups.forEach((group) => {
    const groupLinks = focusLinks.filter((link) =>
      link.sourceId === group.anchor.id || link.targetId === group.anchor.id)
    if (!groupLinks.length) return
    const fmNode = makeFailureModeNode(group, focus)
    fmNodes.push(fmNode)
    edgeDefs.push({ id: `e-focus-${fmNode.id}`, from: focusNode.id, to: fmNode.id, color: RED })
    groupLinks.forEach((link) => {
      const other = otherRelationEnd(link, group.anchor.id)
      const row = props.rows.find((item) => item.id === other)
      if (!row) return
      if (relationSide(link, group.anchor.id) === 'UP') {
        effectRows.set(row.id, row)
        edgeDefs.push({ id: `e-fe-${row.id}-${group.anchor.id}`, from: `fe-${row.id}`, to: focusNode.id, color: AMBER })
        return
      }
      if (row.structureId && hiddenStructures.value.has(row.structureId)) return
      causeRows.set(row.id, row)
      edgeDefs.push({ id: `e-fc-${row.id}-${group.anchor.id}`, from: fmNode.id, to: `fc-${row.id}`, color: RED })
    })
  })

  const effectNodes = [...effectRows.values()].map(makeFailureEffectNode)
  const causeNodes = [...causeRows.values()].map(makeFailureCauseNode)
  return layoutGraph(
    [effectNodes, [focusNode], fmNodes, causeNodes].filter((column) => column.length),
    edgeDefs,
  )
}

const graph = computed(() =>
  props.mode === 'function' ? buildFunctionGraph() : buildFailureGraph())

const hasAnyRelation = computed(() => {
  const focus = current.value
  if (!focus) return false
  if (props.mode === 'function') {
    return props.relations.some((link) => link.linkKind === 'FUNCTION'
      && (link.sourceId === focus.id || link.targetId === focus.id))
  }
  const anchors = new Set(groupFailureModes(rowsMap.value.get(focus.id) ?? [])
    .map((group) => group.anchor.id))
  return props.relations.some((link) => link.linkKind === 'FAILURE'
    && (anchors.has(link.sourceId) || anchors.has(link.targetId)))
})

/* ------------------------------------------------------------ 视图交互 */

const stageStyle = computed(() => ({
  width: `${graph.value.width}px`,
  height: `${graph.value.height}px`,
  transform: `translate(${view.x}px, ${view.y}px) scale(${view.scale})`,
}))

function styleFor(kind: NodeKind) {
  return NODE_STYLE[kind]
}

function toneColor(tone: LineTone): string {
  if (tone === 'function') return '#15803d'
  if (tone === 'characteristic') return '#2563eb'
  if (tone === 'failure') return '#b91c1c'
  return '#64748b'
}

function markerFor(color: string): string {
  if (color === GREEN) return 'url(#net-arrow-green)'
  if (color === RED) return 'url(#net-arrow-red)'
  return 'url(#net-arrow-amber)'
}

function fitView() {
  const element = viewportRef.value
  if (!element || !graph.value.width) return
  const scale = Math.min(1,
    (element.clientWidth - 32) / graph.value.width,
    (element.clientHeight - 32) / graph.value.height)
  view.scale = Math.max(0.2, scale)
  view.x = (element.clientWidth - graph.value.width * view.scale) / 2
  view.y = (element.clientHeight - graph.value.height * view.scale) / 2
}

function applyZoom(nextScale: number, focusX: number, focusY: number) {
  const next = Math.min(2.5, Math.max(0.2, nextScale))
  const ratio = next / view.scale
  view.x = focusX - (focusX - view.x) * ratio
  view.y = focusY - (focusY - view.y) * ratio
  view.scale = next
}

function zoomBy(factor: number) {
  const element = viewportRef.value
  if (!element) return
  applyZoom(view.scale * factor, element.clientWidth / 2, element.clientHeight / 2)
}

function onWheel(event: WheelEvent) {
  const element = viewportRef.value
  if (!element) return
  const rect = element.getBoundingClientRect()
  applyZoom(view.scale * (event.deltaY > 0 ? 0.9 : 1.1),
    event.clientX - rect.left, event.clientY - rect.top)
}

function startPan(event: PointerEvent) {
  if (event.button !== 0) return
  panning.value = true
  panStart = { x: event.clientX, y: event.clientY, vx: view.x, vy: view.y }
  window.addEventListener('pointermove', movePan)
  window.addEventListener('pointerup', endPan)
}

function movePan(event: PointerEvent) {
  if (!panning.value) return
  view.x = panStart.vx + event.clientX - panStart.x
  view.y = panStart.vy + event.clientY - panStart.y
}

function endPan() {
  panning.value = false
  window.removeEventListener('pointermove', movePan)
  window.removeEventListener('pointerup', endPan)
}

/* ------------------------------------------------------------ 导出 */

function download(url: string, filename: string) {
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
}

function exportImage() {
  const svg = svgRef.value
  if (!svg) return
  const clone = svg.cloneNode(true) as SVGSVGElement
  clone.setAttribute('xmlns', 'http://www.w3.org/2000/svg')
  clone.setAttribute('width', String(graph.value.width))
  clone.setAttribute('height', String(graph.value.height))
  clone.setAttribute('viewBox', `0 0 ${graph.value.width} ${graph.value.height}`)
  const xml = new XMLSerializer().serializeToString(clone)
  const url = URL.createObjectURL(new Blob([xml], { type: 'image/svg+xml;charset=utf-8' }))
  const image = new Image()
  image.onload = () => {
    const canvas = document.createElement('canvas')
    const ratio = 2
    canvas.width = graph.value.width * ratio
    canvas.height = graph.value.height * ratio
    const context = canvas.getContext('2d')
    if (!context) {
      URL.revokeObjectURL(url)
      return
    }
    context.scale(ratio, ratio)
    context.fillStyle = '#ffffff'
    context.fillRect(0, 0, graph.value.width, graph.value.height)
    context.drawImage(image, 0, 0, graph.value.width, graph.value.height)
    URL.revokeObjectURL(url)
    download(canvas.toDataURL('image/png'), `${title.value}.png`)
  }
  image.src = url
}

function exportJson() {
  const payload = {
    mode: props.mode,
    focus: current.value
      ? { id: current.value.id, name: current.value.name, nodeType: current.value.nodeType }
      : null,
    nodes: graph.value.nodes.map((node) => ({
      id: node.id,
      kind: node.kind,
      title: node.title,
      lines: node.lineLines.map((line) => line.text),
    })),
    edges: graph.value.edges.map((edge) => ({ from: edge.from, to: edge.to })),
  }
  const url = URL.createObjectURL(new Blob([JSON.stringify(payload, null, 2)], {
    type: 'application/json;charset=utf-8',
  }))
  download(url, `${title.value}.json`)
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
}

/* ------------------------------------------------------------ 生命周期 */

function close() {
  emit('update:modelValue', false)
}

function onOpened() {
  void nextTick(fitView)
}

watch(() => props.modelValue, (open) => {
  if (!open) return
  currentFocusId.value = props.focusId ?? structuresFlat.value[0]?.id ?? null
  showFunctionText.value = true
  hiddenStructures.value = new Set()
  void nextTick(fitView)
})

watch(() => props.focusId, (id) => {
  if (!props.modelValue) return
  currentFocusId.value = id ?? currentFocusId.value
  void nextTick(fitView)
})

watch(currentFocusId, () => void nextTick(fitView))
watch([showFunctionText, hiddenStructures], () => void nextTick(fitView))
</script>

<template>
  <el-dialog :model-value="modelValue" :title="title" width="min(1180px, 96vw)" top="4vh"
             append-to-body destroy-on-close class="fmea-network-dialog"
             @update:model-value="emit('update:modelValue', $event)" @opened="onOpened">
    <div class="net-toolbar">
      <span class="net-toolbar-label">聚焦结构</span>
      <el-select v-model="currentFocusId" size="small" filterable style="width: 260px">
        <el-option v-for="item in focusOptions" :key="item.value"
                   :label="item.label" :value="item.value" />
      </el-select>
      <template v-if="mode === 'failure'">
        <span class="toolbar-divider" />
        <span class="net-toolbar-label">功能/特性</span>
        <el-switch v-model="showFunctionText" size="small" active-text="显示" inactive-text="隐藏"
                   inline-prompt />
      </template>
      <span class="toolbar-spacer" />
      <el-button size="small" @click="fitView">适应画布</el-button>
      <el-button size="small" @click="zoomBy(1.15)">＋</el-button>
      <el-button size="small" @click="zoomBy(0.87)">－</el-button>
      <el-button size="small" type="primary" plain @click="exportImage">导出图片</el-button>
      <el-button size="small" @click="exportJson">导出数据</el-button>
    </div>

    <div class="net-body">
      <aside v-if="mode === 'failure'" class="net-filter">
        <div class="net-filter-title">下级工作要素</div>
        <el-checkbox v-for="structure in failureLowerStructures" :key="structure.id"
                     :model-value="!hiddenStructures.has(structure.id)"
                     @change="toggleStructureVisible(structure.id)">
          {{ structure.workElementCategory ? `${structure.workElementCategory}:` : '' }}{{ structure.name }}
        </el-checkbox>
        <div v-if="!failureLowerStructures.length" class="net-filter-empty">暂无已关联的下级</div>
      </aside>

      <div ref="viewportRef" class="net-viewport" :class="{ panning }"
           @wheel.prevent="onWheel" @pointerdown.self="startPan">
        <div class="net-stage" :style="stageStyle" @pointerdown.self="startPan">
        <svg ref="svgRef" class="net-svg" :width="Math.max(graph.width, 1)"
             :height="Math.max(graph.height, 1)"
             font-family="system-ui, -apple-system, 'Segoe UI', sans-serif"
             @pointerdown.self="startPan">
          <defs>
            <marker id="net-arrow-green" markerWidth="10" markerHeight="10"
                    refX="8" refY="3" orient="auto">
              <path d="M0,0 L0,6 L9,3 z" fill="#16a34a" />
            </marker>
            <marker id="net-arrow-red" markerWidth="10" markerHeight="10"
                    refX="8" refY="3" orient="auto">
              <path d="M0,0 L0,6 L9,3 z" fill="#dc2626" />
            </marker>
            <marker id="net-arrow-amber" markerWidth="10" markerHeight="10"
                    refX="8" refY="3" orient="auto">
              <path d="M0,0 L0,6 L9,3 z" fill="#d97706" />
            </marker>
          </defs>
          <g>
            <path v-for="edge in graph.edges" :key="edge.id" :d="edge.path"
                  fill="none" :stroke="edge.color" stroke-width="1.6"
                  :marker-end="markerFor(edge.color)" />
            <g v-for="node in graph.nodes" :key="node.id"
               :transform="`translate(${node.x} ${node.y})`">
              <rect :width="node.width" :height="node.height" rx="8" ry="8"
                    :fill="styleFor(node.kind).fill"
                    :stroke="styleFor(node.kind).stroke" stroke-width="1.5" />
              <text v-if="node.titleLines.length" :x="12" :y="20" :font-size="13"
                    :fill="styleFor(node.kind).text" font-weight="600">
                <tspan v-for="(line, index) in node.titleLines" :key="`t-${index}`"
                       :x="12" :dy="index === 0 ? 0 : 18">{{ line }}</tspan>
              </text>
              <text v-if="node.lineLines.length" :x="12"
                    :y="20 + node.titleLines.length * 18" :font-size="11.5" fill="#64748b">
                <tspan v-for="(line, index) in node.lineLines" :key="`l-${index}`"
                       :x="12" :dy="index === 0 ? 0 : 16"
                       :fill="toneColor(line.tone)"
                       :font-weight="line.tone === 'failure' ? 600 : 400">{{ line.text }}</tspan>
              </text>
            </g>
          </g>
        </svg>
        </div>
        <div v-if="!hasAnyRelation" class="net-empty-hint">
          尚未建立关联，请先在「关系树」勾选上级/下级后再查看网络。
        </div>
      </div>
    </div>

    <template #footer>
      <el-button @click="close">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped lang="scss">
.net-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}

.net-toolbar-label {
  color: var(--apqp-text-muted);
  font-size: 12px;
}

.toolbar-divider {
  width: 1px;
  height: 18px;
  background: var(--apqp-border);
}

.toolbar-spacer {
  flex: 1;
}

.net-body {
  display: flex;
  gap: 10px;
  height: min(64vh, 620px);
  min-height: 420px;
}

.net-filter {
  display: flex;
  flex: 0 0 190px;
  flex-direction: column;
  gap: 4px;
  overflow: auto;
  padding: 10px;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  background: #f8fafc;
}

.net-filter-title {
  margin-bottom: 4px;
  color: var(--apqp-text);
  font-size: 12px;
  font-weight: 600;
}

.net-filter-empty {
  color: var(--apqp-text-muted);
  font-size: 11px;
}

.net-viewport {
  position: relative;
  flex: 1;
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  background:
    radial-gradient(circle, #e2e8f0 1px, transparent 1px) 0 0 / 18px 18px,
    #fff;
  cursor: grab;
  user-select: none;

  &.panning {
    cursor: grabbing;
  }
}

.net-stage {
  position: absolute;
  top: 0;
  left: 0;
  transform-origin: 0 0;
}

.net-svg {
  display: block;
}

.net-empty-hint {
  position: absolute;
  top: 16px;
  left: 50%;
  padding: 8px 14px;
  border: 1px solid #fde68a;
  border-radius: 20px;
  color: #92400e;
  background: #fffbeb;
  font-size: 12px;
  transform: translateX(-50%);
  pointer-events: none;
}
</style>
