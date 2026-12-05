<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Graph, type Edge } from '@antv/x6'
import dagre from '@dagrejs/dagre'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { PfdStep, PfdLink, PfdMode, StepType } from '@/api/pfd'
import { adaptivePfdLayout } from '@/utils/pfdLayout'
import { token } from '@/utils/cssVar'

/**
 * 工艺流程图编辑器（AntV X6）。
 *
 * 交互约定（2026-11 修订）：
 *  - 节点可以自由拖动，松手即回写坐标；
 *  - 「自动排列」是按连线关系用 Dagre 重排一次，排完仍可手调——两者不再互斥；
 *  - 四种排布方向：横向 / 纵向 / 反向横向 / 反向纵向；
 *  - 连线走正交路由，出线口随方向换边，避免线条从块图背后穿过被挡住；
 *  - 四类标准工序图标：加工 / 检验 / 搬运 / 暂存。
 */
export type CanvasStep = PfdStep
export type CanvasLink = PfdLink
export type Direction = 'LR' | 'TB' | 'RL' | 'BT'

const props = withDefaults(defineProps<{
  steps: CanvasStep[]
  links: CanvasLink[]
  mode?: PfdMode
  readonly?: boolean
  height?: number
  direction?: Direction
  /** 截图底图（data URL）：作为 X6 背景图，随缩放平移一起变换，可「描点建工序」 */
  backgroundImage?: string | null
  /** 底图自然像素宽高：决定背景图在「图坐标」里的尺寸 */
  backgroundWidth?: number | null
  backgroundHeight?: number | null
}>(), {
  mode: 'PROCESS',
  readonly: false,
  height: 560,
  direction: 'LR',
  backgroundImage: null,
  backgroundWidth: null,
  backgroundHeight: null,
})

const emit = defineEmits<{
  'create-step': [payload: { stepType: StepType; posX: number; posY: number; name?: string }]
  'create-link': [payload: { sourceStepId: string; targetStepId: string }]
  'delete-link': [id: string]
  'move-step': [payload: { stepId: string; posX: number; posY: number }]
  /** 自动排列结果：父组件负责批量落库 */
  'layout-steps': [payload: { stepId: string; posX: number; posY: number }[]]
  'select-step': [step: CanvasStep | null]
  'select-link': [link: CanvasLink | null]
  /** 清除截图底图 */
  'clear-background': []
}>()

interface StepStyle {
  fill: string
  stroke: string
  /** SVG path，24×24 视框 */
  icon: string
}

/** 四类标准工序图标（ISA / ASME 符号的简化画法）。颜色走语义令牌，不写死。 */
const STEP_ICONS: Record<string, string> = {
  加工: 'M4 4h16v16H4z',
  检验: 'M12 4l8 14H4z',
  搬运: 'M12 3l5 6h-3v6h4l-6 7-6-7h4V9H7z',
  暂存: 'M5 7h14l-2 12H7z M8 3h8v3H8z',
}

/** 工序类型的填充 / 描边取自语义令牌：加工=主色，检验=警示，搬运=成功，暂存=中性 */
function stepStyle(type: string): StepStyle {
  const icon = STEP_ICONS[type] ?? STEP_ICONS['加工']
  switch (type) {
    case '检验':
      return { fill: token('--color-status-warning-soft'), stroke: token('--color-status-warning'), icon }
    case '搬运':
      return { fill: token('--color-status-success-soft'), stroke: token('--color-status-success'), icon }
    case '暂存':
      return { fill: token('--color-bg-muted'), stroke: token('--color-status-info'), icon }
    case '加工':
    default:
      return { fill: token('--color-action-primary-soft'), stroke: token('--color-action-primary'), icon }
  }
}

const STEP_TYPES: StepType[] = ['加工', '检验', '搬运', '暂存']

const container = ref<HTMLDivElement>()
const selectedId = ref<string | null>(null)
const selectedLinkId = ref<string | null>(null)
/** 连线模式：点中一次源工序后，再点目标工序即建立流向 */
const linking = ref(false)
const linkSource = ref<string | null>(null)
/** 描点建工序：点画布任意位置，按提示输入工序名，直接落一道工序 */
const tracing = ref(false)
const traceType = ref<StepType>('加工')

let graph: Graph | null = null
let lastSignature = ''

const palette = computed(() => STEP_TYPES.map((type) => ({ type, ...stepStyle(type) })))
const direction = computed(() => props.direction)

function nodeId(stepId: string) {
  return `step-${stepId}`
}

function stepIdOf(cellId: string) {
  return cellId.replace('step-', '')
}

function linkIdOf(cellId: string) {
  return cellId.replace('link-', '')
}

const NODE_WIDTH = 168
const NODE_HEIGHT = 60

/** 出线口随排布方向换边：纵向时从上往下出线，横向时从左往右出线。 */
function portsFor(dir: Direction): { source: string; target: string } {
  switch (dir) {
    case 'TB':
      return { source: 'bottom', target: 'top' }
    case 'BT':
      return { source: 'top', target: 'bottom' }
    case 'RL':
      return { source: 'left', target: 'right' }
    default:
      return { source: 'right', target: 'left' }
  }
}

/** 回形排列后，同一行会左右反向流动，端口必须按两端实际相对位置决定。 */
function portsForSteps(sourceId: string, targetId: string): { source: string; target: string } {
  const source = props.steps.find((step) => step.id === sourceId)
  const target = props.steps.find((step) => step.id === targetId)
  if (!source || !target) return portsFor(direction.value)
  const dx = (target.posX ?? 0) - (source.posX ?? 0)
  const dy = (target.posY ?? 0) - (source.posY ?? 0)
  if (Math.abs(dx) >= Math.abs(dy)) {
    return dx >= 0 ? { source: 'right', target: 'left' } : { source: 'left', target: 'right' }
  }
  return dy >= 0 ? { source: 'bottom', target: 'top' } : { source: 'top', target: 'bottom' }
}

/**
 * 结构签名：只有「增删工序 / 改名 / 改类型 / 增删连线 / 换方向」才重建画布。
 * 坐标不进签名——否则拖动松手的每一次回写都会触发整图重建。
 */
function structureSignature() {
  const steps = props.steps
    .map((s) => `${s.id}:${s.stepNo}:${s.name}:${s.stepType}`)
    .join('|')
  const links = props.links
    .map((l) => `${l.id}:${l.sourceStepId}>${l.targetStepId}`)
    .join('|')
  return `${direction.value}#${steps}#${links}`
}

/** Dagre 分层布局：只算坐标，不在渲染里隐式调用。 */
function layout(): Map<string, { x: number; y: number }> {
  const result = new Map<string, { x: number; y: number }>()
  if (props.steps.length === 0) {
    return result
  }
  const g = new dagre.graphlib.Graph()
  g.setGraph({
    rankdir: direction.value,
    nodesep: 40,
    ranksep: 80,
    marginx: 24,
    marginy: 24,
  })
  g.setDefaultEdgeLabel(() => ({}))
  props.steps.forEach((step) => {
    g.setNode(nodeId(step.id), { width: NODE_WIDTH, height: NODE_HEIGHT })
  })
  props.links.forEach((link) => {
    if (props.steps.some((s) => s.id === link.sourceStepId)
      && props.steps.some((s) => s.id === link.targetStepId)) {
      g.setEdge(nodeId(link.sourceStepId), nodeId(link.targetStepId))
    }
  })
  dagre.layout(g)
  g.nodes().forEach((id) => {
    const node = g.node(id)
    if (node) {
      // dagre 给的是中心点，X6 用左上角
      result.set(id, {
        x: Math.round(node.x - NODE_WIDTH / 2),
        y: Math.round(node.y - NODE_HEIGHT / 2),
      })
    }
  })
  return result
}

/** 自动排列：算一次坐标，立即作用到画布，并把结果交给父组件落库。 */
function autoLayout() {
  if (!graph || props.steps.length === 0) {
    return
  }
  const ranked = layout()
  const horizontal = direction.value === 'LR' || direction.value === 'RL'
  const reverse = direction.value === 'RL' || direction.value === 'BT' ? -1 : 1
  const ordered = [...props.steps].sort((left, right) => {
    const leftPos = ranked.get(nodeId(left.id)) ?? { x: left.posX ?? 0, y: left.posY ?? 0 }
    const rightPos = ranked.get(nodeId(right.id)) ?? { x: right.posX ?? 0, y: right.posY ?? 0 }
    const primary = horizontal ? reverse * (leftPos.x - rightPos.x) : reverse * (leftPos.y - rightPos.y)
    if (primary !== 0) return primary
    const secondary = horizontal ? leftPos.y - rightPos.y : leftPos.x - rightPos.x
    return secondary || (left.seq - right.seq)
  })
  const viewport = container.value?.getBoundingClientRect()
  const grid = adaptivePfdLayout({
    count: ordered.length,
    viewportWidth: Math.max(320, viewport?.width ?? 1200),
    viewportHeight: Math.max(320, viewport?.height ?? props.height),
    direction: direction.value,
    nodeWidth: NODE_WIDTH,
    nodeHeight: NODE_HEIGHT,
  })
  const updates: { stepId: string; posX: number; posY: number }[] = []
  graph.batchUpdate(() => {
    ordered.forEach((step, index) => {
      const pos = grid[index]
      const cell = graph!.getCellById(nodeId(step.id))
      if (!pos || !cell || !cell.isNode()) {
        return
      }
      cell.position(pos.x, pos.y)
      updates.push({ stepId: step.id, posX: pos.x, posY: pos.y })
    })
  })
  refreshEdgePorts()
  emit('layout-steps', updates)
  fitSoon()
  ElMessage.success(`已按${directionLabel(direction.value)}排列 ${updates.length} 道工序`)
}

function directionLabel(dir: Direction) {
  return { LR: '横向', TB: '纵向', RL: '反向横向', BT: '反向纵向' }[dir]
}

/**
 * 节点属性：图标在左、文字在右，二者按百分比取位，改类型时整套 attrs 一起更新。
 * 图标 24×24 视框 → 节点内 14.3% 宽、40% 高（168×60 时正好 24×24）。
 */
function nodeAttrs(style: StepStyle) {
  return {
    body: { fill: style.fill, stroke: style.stroke, strokeWidth: 1.5, rx: 6, ry: 6 },
    // 一律用百分比 ref：X6 对「数字型 refX」的解释（按比例还是按像素）在不同图形上不一致，
    // 之前混用数字 ref 正是图标压住工序名的原因。168×60 时 7%/14.3% 正好是 12px/24px。
    icon: {
      d: style.icon,
      fill: 'none',
      stroke: style.stroke,
      strokeWidth: 1.8,
      refX: '7%',
      refY: '30%',
      refWidth: '14.3%',
      refHeight: '40%',
    },
    label: {
      refX: '25%',
      refY: '50%',
      textAnchor: 'start',
      textVerticalAnchor: 'middle',
      fontSize: 12,
      fill: token('--color-text-primary'),
    },
  }
}

/** 全量同步：仅在结构变化时重建。 */
function render(force = false) {
  if (!graph) {
    return
  }
  const signature = structureSignature()
  if (!force && signature === lastSignature) {
    // 旧版本渲染过的节点可能还留着错误的图标位置；每次同步都重置一次 attrs，成本很低
    props.steps.forEach((step) => {
      const cell = graph!.getCellById(nodeId(step.id))
      if (cell && cell.isNode()) {
        cell.setAttrs(nodeAttrs(stepStyle(step.stepType)))
      }
    })
    highlight()
    return
  }
  const wasEmpty = lastSignature === ''
  graph.batchUpdate(() => {
    const wantedNodes = new Set(props.steps.map((step) => nodeId(step.id)))
    graph!.getNodes().forEach((node) => {
      if (!wantedNodes.has(node.id)) {
        graph!.removeCell(node)
      }
    })

    props.steps.forEach((step) => {
      const style = stepStyle(step.stepType)
      const label = `${step.stepNo}  ${step.name}`
      const attrs = nodeAttrs(style)
      const existing = graph!.getCellById(nodeId(step.id))
      if (existing && existing.isNode()) {
        existing.setData(step, { overwrite: true })
        // 坐标以 props 为准：拖动松手后父组件会回写，这里保持幂等
        existing.position(step.posX ?? 40, step.posY ?? 80)
        // 类型可改：图标路径与描边色必须跟着换，否则会一直停在旧图形上
        existing.setAttrs(attrs)
        existing.setAttrByPath('label/text', label)
        return
      }
      graph!.addNode({
        id: nodeId(step.id),
        x: step.posX ?? 40,
        y: step.posY ?? 80,
        width: NODE_WIDTH,
        height: NODE_HEIGHT,
        zIndex: 2,
        label,
        // 默认 markup 只有 body / label；图标要自己声明一个 path 选择器
        markup: [
          { tagName: 'rect', selector: 'body' },
          { tagName: 'path', selector: 'icon' },
          { tagName: 'text', selector: 'label' },
        ],
        attrs,
        ports: {
          groups: {
            left: portGroup('left'),
            right: portGroup('right'),
            top: portGroup('top'),
            bottom: portGroup('bottom'),
          },
          items: [
            { id: 'left', group: 'left' },
            { id: 'right', group: 'right' },
            { id: 'top', group: 'top' },
            { id: 'bottom', group: 'bottom' },
          ],
        },
        data: step,
      })
    })

    const wantedEdges = new Set(props.links.map((link) => `link-${link.id}`))
    graph!.getEdges().forEach((edge) => {
      if (!wantedEdges.has(edge.id)) {
        graph!.removeCell(edge)
      }
    })

    props.links.forEach((link) => {
      const ports = portsForSteps(link.sourceStepId, link.targetStepId)
      const edge = graph!.getCellById(`link-${link.id}`)
      if (edge && edge.isEdge()) {
        // 方向切换后出线口要跟着换边
        const cell = edge as Edge
        cell.setSource({ cell: nodeId(link.sourceStepId), port: ports.source })
        cell.setTarget({ cell: nodeId(link.targetStepId), port: ports.target })
        return
      }
      graph!.addEdge({
        id: `link-${link.id}`,
        source: { cell: nodeId(link.sourceStepId), port: ports.source },
        target: { cell: nodeId(link.targetStepId), port: ports.target },
        zIndex: 1,
        // 正交路由：线沿端口法向引出再折向目标，不再斜穿块图被压在下面
        router: { name: 'orth', args: { padding: 16 } },
        connector: { name: 'rounded', args: { radius: 8 } },
        attrs: {
          line: {
            stroke: token('--color-border-strong'),
            strokeWidth: 1.8,
            targetMarker: { name: 'block', size: 8 },
          },
        },
        data: link,
      })
    })
  })
  refreshEdgePorts()
  lastSignature = signature
  highlight()
  if (wasEmpty && props.steps.length > 0) {
    fitSoon()
  }
}

/** 拖动或回形排列后，按画布上的实际位置更新连线端口。 */
function refreshEdgePorts() {
  if (!graph) return
  props.links.forEach((link) => {
    const edge = graph!.getCellById(`link-${link.id}`)
    const source = graph!.getCellById(nodeId(link.sourceStepId))
    const target = graph!.getCellById(nodeId(link.targetStepId))
    if (!edge || !edge.isEdge() || !source || !source.isNode() || !target || !target.isNode()) {
      return
    }
    const sourcePos = source.position()
    const targetPos = target.position()
    const dx = targetPos.x - sourcePos.x
    const dy = targetPos.y - sourcePos.y
    const ports = Math.abs(dx) >= Math.abs(dy)
      ? (dx >= 0 ? { source: 'right', target: 'left' } : { source: 'left', target: 'right' })
      : (dy >= 0 ? { source: 'bottom', target: 'top' } : { source: 'top', target: 'bottom' })
    edge.setSource({ cell: source.id, port: ports.source })
    edge.setTarget({ cell: target.id, port: ports.target })
  })
}

function portGroup(position: 'left' | 'right' | 'top' | 'bottom') {
  return {
    position,
    attrs: {
      circle: {
        r: 4.5,
        magnet: true,
        stroke: token('--color-border-strong'),
        strokeWidth: 1.4,
        fill: token('--color-bg-surface'),
      },
    },
  }
}

let fitTimer: number | null = null
let resizeObserver: ResizeObserver | null = null
let lastWidth = 0

function fitSoon() {
  if (fitTimer != null) {
    window.clearTimeout(fitTimer)
  }
  fitTimer = window.setTimeout(() => {
    fitTimer = null
    fitAll()
  }, 50)
}

/** 底图在图坐标里的尺寸：宽固定 1200，高按原图比例推 */
const LOGICAL_WIDTH = 1200

const backgroundRect = computed(() => {
  if (!props.backgroundImage) {
    return null
  }
  const ratio = props.backgroundWidth && props.backgroundHeight
    ? props.backgroundHeight / props.backgroundWidth
    : 0.56
  return { width: LOGICAL_WIDTH, height: Math.round(LOGICAL_WIDTH * ratio) }
})

/**
 * 把底图与全部工序（含连线）一起装进视口。
 *
 * 工序多（回形/长链）时无底图路径此前被 minScale 0.72 挡住，超出视口的工序
 * 永远看不到；这里改成并集底图矩形与所有 Cell 的包围盒，最低缩到 0.2，
 * 保证先看全图，需要细节时再用 Ctrl+滚轮放大。
 */
function contentBounds() {
  let minX = Number.POSITIVE_INFINITY
  let minY = Number.POSITIVE_INFINITY
  let maxX = Number.NEGATIVE_INFINITY
  let maxY = Number.NEGATIVE_INFINITY
  const include = (box: { x: number; y: number; width: number; height: number }) => {
    minX = Math.min(minX, box.x)
    minY = Math.min(minY, box.y)
    maxX = Math.max(maxX, box.x + box.width)
    maxY = Math.max(maxY, box.y + box.height)
  }
  graph?.getNodes().forEach((node) => include(node.getBBox()))
  graph?.getEdges().forEach((edge) => include(edge.getBBox()))
  const bg = backgroundRect.value
  if (bg) {
    minX = Math.min(minX, 0)
    minY = Math.min(minY, 0)
    maxX = Math.max(maxX, bg.width)
    maxY = Math.max(maxY, bg.height)
  }
  if (!Number.isFinite(minX) || !Number.isFinite(minY)) {
    return null
  }
  return { x: minX, y: minY, width: Math.max(1, maxX - minX), height: Math.max(1, maxY - minY) }
}

function fitAll() {
  const rect = container.value?.getBoundingClientRect()
  if (!graph || !rect || rect.width < 40 || rect.height < 40) {
    return
  }
  const bounds = contentBounds()
  if (!bounds) {
    return
  }
  graph.zoomToRect(bounds, { padding: 40, minScale: 0.2, maxScale: 1 })
}

/** 底图作为 X6 背景：BackgroundManager 会在 scale / translate 时重算尺寸与位置。 */
function drawBackgroundImage() {
  if (!graph) {
    return
  }
  const bg = backgroundRect.value
  if (!props.backgroundImage || !bg) {
    graph.drawBackground({ color: token('--color-bg-surface', '#ffffff') })
    return
  }
  graph.drawBackground({
    color: token('--color-bg-surface', '#ffffff'),
    image: props.backgroundImage,
    position: { x: 0, y: 0 },
    // 必须给具体尺寸：写 'contain' 只在初始化铺一次，缩放后底图不会跟着变
    size: { width: bg.width, height: bg.height },
    repeat: 'no-repeat',
    opacity: 0.85,
  })
}

function highlight() {
  if (!graph) {
    return
  }
  graph.getNodes().forEach((node) => {
    const step = node.getData() as CanvasStep
    const style = stepStyle(step.stepType)
    const active = step.id === selectedId.value
    const isSource = step.id === linkSource.value
    const accent = token('--color-action-primary')
    const stroke = isSource ? token('--color-status-warning') : active ? accent : style.stroke
    node.setAttrs({
      body: { fill: style.fill, stroke, strokeWidth: isSource || active ? 3 : 1.5 },
    })
  })
  graph.getEdges().forEach((edge) => {
    const active = linkIdOf(edge.id) === selectedLinkId.value
    edge.setAttrs({
      line: {
        stroke: active ? token('--color-action-primary') : token('--color-border-strong'),
        strokeWidth: active ? 3 : 1.8,
      },
    })
  })
}

function selectStep(id: string | null) {
  selectedId.value = id
  selectedLinkId.value = null
  highlight()
  emit('select-step', props.steps.find((item) => item.id === id) ?? null)
  emit('select-link', null)
}

function selectLink(id: string | null) {
  selectedLinkId.value = id
  selectedId.value = null
  highlight()
  emit('select-link', props.links.find((item) => item.id === id) ?? null)
  emit('select-step', null)
}

/** 进入 / 退出连线模式。连线模式下点节点即建立流向。 */
function toggleLinking() {
  if (props.readonly) {
    return
  }
  linking.value = !linking.value
  linkSource.value = null
  highlight()
  if (linking.value) {
    ElMessage.info('连线模式：先点源工序，再点目标工序')
  }
}

function bindEvents() {
  if (!graph) {
    return
  }
  const g = graph

  g.on('node:click', ({ node }) => {
    const stepId = stepIdOf(node.id)
    if (linking.value && !props.readonly) {
      if (linkSource.value == null) {
        linkSource.value = stepId
        highlight()
        ElMessage.info('已选择源工序，再点目标工序完成连线')
        return
      }
      if (linkSource.value === stepId) {
        linkSource.value = null
        highlight()
        return
      }
      emit('create-link', { sourceStepId: linkSource.value, targetStepId: stepId })
      linkSource.value = null
      linking.value = false
      highlight()
      return
    }
    selectStep(stepId)
  })

  g.on('node:moved', ({ node }) => {
    if (props.readonly) {
      return
    }
    const position = node.position()
    emit('move-step', {
      stepId: stepIdOf(node.id),
      posX: Math.round(position.x),
      posY: Math.round(position.y),
    })
    refreshEdgePorts()
  })

  g.on('edge:click', ({ edge }) => {
    if (edge.id.startsWith('link-')) {
      selectLink(linkIdOf(edge.id))
    }
  })

  g.on('blank:click', ({ e }) => {
    if (tracing.value && !props.readonly) {
      const point = g.clientToLocal(e.clientX, e.clientY)
      void createAt(point.x, point.y)
      return
    }
    linkSource.value = null
    selectStep(null)
  })

  window.addEventListener('keydown', onKeyDown)
}

function onKeyDown(event: KeyboardEvent) {
  if (props.readonly) {
    return
  }
  const target = event.target as HTMLElement | null
  if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) {
    return
  }
  if ((event.key === 'Delete' || event.key === 'Backspace') && selectedLinkId.value != null) {
    event.preventDefault()
    emit('delete-link', selectedLinkId.value)
  }
}

/** 清除底图由父组件落库，这里只发事件 */
function clearBackground() {
  emit('clear-background')
}

/** 描点建工序：在点击处落一道工序，名称当场输入 */
async function createAt(x: number, y: number) {
  const entered = await ElMessageBox.prompt(
    '新工序名称（步骤编号由系统按顺序生成）', '描点建工序',
    { inputPlaceholder: '如 成膜 / 检验膜厚', inputPattern: /\S+/, inputErrorMessage: '名称不能为空' },
  ).catch(() => null)
  if (!entered) {
    return
  }
  emit('create-step', {
    stepType: traceType.value,
    posX: Math.round(x - NODE_WIDTH / 2),
    posY: Math.round(y - NODE_HEIGHT / 2),
    name: entered.value.trim(),
  })
}

/** 新建工序：先摆在最后一个工序右侧，随后可拖或一键自动排列。 */
function addStep(type: StepType) {
  if (props.readonly) {
    return
  }
  const maxX = props.steps.reduce((max, step) => Math.max(max, step.posX ?? 0), 20)
  const baseY = props.steps.length ? props.steps[0].posY ?? 80 : 80
  emit('create-step', { stepType: type, posX: maxX + NODE_WIDTH + 40, posY: baseY })
}

onMounted(() => {
  if (!container.value) {
    return
  }
  graph = new Graph({
    container: container.value,
    autoResize: true,
    // 同步渲染：X6 3.x 默认把视图更新排到 requestAnimationFrame，
    // 标签页在后台时 rAF 不触发，画布会一直空白（模型有数据但没有任何视图）。
    async: false,
    // 画布本身不画底色：底图由 X6 background 绘制，它随 scale/translate 一起变换
    background: { color: token('--color-bg-surface', '#ffffff') },
    grid: {
      visible: !props.backgroundImage,
      size: 10,
      type: 'dot',
      args: { color: token('--color-border') },
    },
    panning: { enabled: true, eventTypes: ['leftMouseDown', 'mouseWheel'] },
    // 有底图时要能缩到看全整张图；没有底图时 0.3 已经够用
    mousewheel: { enabled: true, modifiers: ['ctrl', 'meta'], minScale: 0.2, maxScale: 2 },
    // 关闭 X6 自带的拖连接桩连线：本项目改用「点两次」的连线模式。
    connecting: { allowBlank: false, allowLoop: false, allowMulti: false },
    interacting: {
      // 节点可自由拖动；连线不参与拖动
      nodeMovable: !props.readonly,
      edgeMovable: false,
      edgeLabelMovable: false,
      arrowheadMovable: false,
      vertexMovable: false,
    },
  })
  bindEvents()
  drawBackgroundImage()
  render()
  fitSoon()
  // 画布从隐藏/零宽变成正常尺寸时补一次适应画布（比如侧边栏折叠、窗口拉宽）
  resizeObserver = new ResizeObserver(() => {
    const rect = container.value?.getBoundingClientRect()
    if (!rect || rect.width < 40) {
      return
    }
    if (Math.abs(rect.width - lastWidth) > 60) {
      lastWidth = rect.width
      if (props.steps.length > 0) {
        fitSoon()
      }
    }
  })
  resizeObserver.observe(container.value)
})

watch(() => [props.steps, props.links, props.direction], () => render(), { deep: true })

// 底图或它的尺寸变化：重画 X6 背景图并重新适应视口
watch(() => [props.backgroundImage, props.backgroundWidth, props.backgroundHeight], () => {
  drawBackgroundImage()
  if (props.backgroundImage) {
    fitSoon()
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeyDown)
  resizeObserver?.disconnect()
  resizeObserver = null
  graph?.dispose()
  graph = null
})

defineExpose({
  fit() {
    fitSoon()
  },
  /** 换底图后调用：按底图与全部工序范围重新适应视口 */
  fitToBackground() {
    fitAll()
  },
  autoLayout,
  /** 切换流程图时调用：强制重建并重新适应画布 */
  reload() {
    lastSignature = ''
    render(true)
  },
})
</script>

<template>
  <div class="pfd-designer">
    <div class="palette">
      <span class="palette-title">新建工序</span>
      <el-button v-for="item in palette" :key="item.type" size="small"
                 :disabled="readonly"
                 :style="{ borderColor: item.stroke, background: item.fill, color: 'var(--color-text-primary)' }"
                 @click="addStep(item.type)">
        <svg class="pfd-icon" viewBox="0 0 24 24" aria-hidden="true">
          <path :d="item.icon" fill="none" :stroke="item.stroke" stroke-width="1.8"
                stroke-linejoin="round" stroke-linecap="round" />
        </svg>
        {{ item.type }}
      </el-button>

      <el-divider direction="vertical" />

      <el-button size="small" :type="linking ? 'warning' : 'default'" :disabled="readonly"
                 @click="toggleLinking">
        {{ linking ? '连线模式（点两次）' : '连线' }}
      </el-button>
      <el-button size="small" :disabled="readonly || !steps.length" @click="autoLayout">
        自动排列
      </el-button>

      <template v-if="backgroundImage">
        <el-divider direction="vertical" />
        <el-select v-model="traceType" size="small" style="width: 96px">
          <el-option v-for="type in STEP_TYPES" :key="type" :label="type" :value="type" />
        </el-select>
        <el-button size="small" :type="tracing ? 'warning' : 'default'" :disabled="readonly"
                   @click="tracing = !tracing">
          {{ tracing ? '描点中（点画布）' : '描点建工序' }}
        </el-button>
        <el-button size="small" :disabled="readonly" @click="clearBackground">清除底图</el-button>
      </template>

      <span class="muted palette-tip">
        拖节点可自由摆位；连线：点「连线」→ 源工序 → 目标工序；Delete 删连线
      </span>
    </div>
    <div class="canvas-wrap" :style="{ height: `${height}px` }">
      <!--
        截图底图交给 X6 的 background 绘制：它会随 scale/translate 重算尺寸与位置，
        底图与工序因此共用同一个图坐标系 —— 缩放、平移都不会错位。
        上一版把底图做成独立的 <img>，不跟画布变换，一缩放就对不上。
      -->
      <div ref="container" class="canvas"></div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.pfd-designer {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}

.palette {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  background: var(--color-bg-subtle);
}

.palette-title {
  font-size: var(--font-size-xs);
  font-weight: var(--font-weight-semibold);
  color: var(--color-text-secondary);
}

.palette-tip {
  margin-left: auto;
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
}

.pfd-icon {
  width: 14px;
  height: 14px;
  margin-right: 4px;
  vertical-align: -2px;
}

.canvas-wrap {
  position: relative;
  width: 100%;
  border: 1px solid var(--color-border);
  border-radius: var(--radius-md);
  overflow: hidden;
}



.canvas {
  position: relative;
  width: 100%;
  height: 100%;
}
</style>
