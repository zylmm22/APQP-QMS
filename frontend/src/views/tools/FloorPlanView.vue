<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { floorApi, type FloorMarker, type FloorPlan, type FloorPlanView, type MarkerKind } from '@/api/floor'
import { deptApi, type DeptNode } from '@/api/system'
import { FLOOR_SYMBOLS, symbolOf } from '@/components/floorSymbols'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'

/**
 * 车间平面布置图（空白画布手工绘制）。
 *
 * 不依赖底图：矩形自己画，实线=实墙、虚线=无隔墙区域；连线上可以带箭头，
 * 表示产品在房间之间的流转方向。坐标一律百分比，换显示器或缩放都不用重画。
 */
const projectStore = useProjectStore()
const userStore = useUserStore()
/** 布置图绘制与保存在后端要求 floor.edit；无权限时画布只读 */
const canEdit = computed(() => userStore.hasPermission('floor.edit'))

const plans = ref<FloorPlan[]>([])
const planId = ref<string | null>(null)
const view = ref<FloorPlanView | null>(null)
const loading = ref(false)
/** 首次加载完成后才响应顶栏项目切换 */
const ready = ref(false)
const depts = ref<DeptNode[]>([])

/** 画布尺寸（px），用于把百分比换成连线端点 */
const canvasEl = ref<HTMLDivElement>()
const size = reactive({ w: 0, h: 0 })
let observer: ResizeObserver | null = null

type Tool = 'select' | 'rect' | 'line' | 'polyline' | 'text'
type LineStyle = 'solid' | 'dashed' | 'dotted'
type Shape = 'rect' | 'line' | 'polyline' | 'text'

const tool = ref<Tool>('select')
const defaultLineStyle = ref<LineStyle>('solid')
const selectedId = ref<string | null>(null)

/** 正在画 / 正在拖的临时状态 */
const draft = reactive({
  mode: null as null | 'rect' | 'line' | 'polyline' | 'move',
  x1: 0,
  y1: 0,
  x2: 0,
  y2: 0,
  /** 折线已落的顶点（百分比） */
  points: [] as number[][],
  /** 折线跟随鼠标的临时点 */
  cursor: null as number[] | null,
  markerId: null as string | null,
  offsetX: 0,
  offsetY: 0,
  moved: false,
})

/** 批量复制弹窗 */
const copyVisible = ref(false)
const copyForm = reactive({
  count: 3,
  direction: 'horizontal' as 'horizontal' | 'vertical' | 'grid',
  gap: 2,
})

const drawerVisible = ref(false)
const editingMarker = ref<FloorMarker | null>(null)
const form = reactive({
  shape: 'rect' as Shape,
  kind: '区域' as MarkerKind,
  name: '',
  code: '',
  posX: 0,
  posY: 0,
  width: 0,
  height: 0,
  x2: 0,
  y2: 0,
  points: [] as number[][],
  iconKey: '' as string,
  lineStyle: 'solid' as LineStyle,
  arrow: false,
  deptId: null as string | null,
  equipmentCode: '',
  owner: '',
  info: '',
})

const markers = computed(() => view.value?.markers ?? [])
/** 矩形与文本用 div 渲染；连线与折线走 SVG 层 */
const rects = computed(() => markers.value.filter(
  (item) => item.shape === 'rect' || item.shape === 'text'))
const lines = computed(() => markers.value.filter((item) => item.shape === 'line'))
const polylines = computed(() => markers.value.filter((item) => item.shape === 'polyline'))
const selected = computed(() => markers.value.find((item) => item.id === selectedId.value) ?? null)

const kpi = computed(() => ({
  dept: markers.value.filter((item) => item.kind === '部门').length,
  equipment: markers.value.filter((item) => item.kind === '设备').length,
  area: markers.value.filter((item) => item.kind === '区域').length,
}))

/** 百分比 → 画布像素，用于 SVG 连线 */
function pxX(percent: number) {
  return (percent / 100) * size.w
}

function pxY(percent: number) {
  return (percent / 100) * size.h
}

const draftRect = computed(() => {
  if (draft.mode !== 'rect') {
    return null
  }
  return {
    left: `${Math.min(draft.x1, draft.x2)}%`,
    top: `${Math.min(draft.y1, draft.y2)}%`,
    width: `${Math.abs(draft.x2 - draft.x1)}%`,
    height: `${Math.abs(draft.y2 - draft.y1)}%`,
  }
})

const draftLine = computed(() => {
  if (draft.mode !== 'line') {
    return null
  }
  return {
    x1: pxX(draft.x1), y1: pxY(draft.y1),
    x2: pxX(draft.x2), y2: pxY(draft.y2),
  }
})

/** 折线顶点：后端存 JSON 字符串，渲染时解析成像素点 */
function pointsOf(marker: FloorMarker): number[][] {
  if (!marker.pointsJson) {
    return []
  }
  try {
    const parsed = JSON.parse(marker.pointsJson)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

function polylinePoints(marker: FloorMarker): string {
  return pointsOf(marker).map(([x, y]) => `${pxX(x)},${pxY(y)}`).join(' ')
}

/** 正在画的折线：已落顶点 + 跟随鼠标的临时点 */
const draftPolyline = computed(() => {
  if (draft.mode !== 'polyline' || !draft.points.length) {
    return null
  }
  const all = draft.cursor ? [...draft.points, draft.cursor] : draft.points
  return all.map(([x, y]) => `${pxX(x)},${pxY(y)}`).join(' ')
})

async function loadPlans() {
  if (!projectStore.currentId) {
    return
  }
  loading.value = true
  try {
    plans.value = await floorApi.plans(projectStore.currentId)
    if (!plans.value.some((plan) => plan.id === planId.value)) {
      planId.value = plans.value[0]?.id ?? null
    }
    await loadDetail()
  } finally {
    loading.value = false
  }
}

async function loadDetail() {
  selectedId.value = null
  if (!planId.value) {
    view.value = null
    return
  }
  view.value = await floorApi.detail(planId.value)
}

async function createPlan() {
  if (!canEdit.value) return
  const { value } = await ElMessageBox.prompt('布置图名称', '新建平面布置图', {
    inputValue: '厂房平面图',
    inputPattern: /\S+/,
    inputErrorMessage: '名称不能为空',
  })
  planId.value = await floorApi.create(projectStore.currentId!, value)
  ElMessage.success('已创建空白画布，选「矩形」开始画房间')
  await loadPlans()
}

/* ------------------------------ 画布交互 ------------------------------ */
function percentOf(event: MouseEvent) {
  const rect = canvasEl.value!.getBoundingClientRect()
  return {
    x: Math.max(0, Math.min(100, ((event.clientX - rect.left) / rect.width) * 100)),
    y: Math.max(0, Math.min(100, ((event.clientY - rect.top) / rect.height) * 100)),
  }
}

function onCanvasDown(event: MouseEvent) {
  if (!canEdit.value || !planId.value) {
    return
  }
  const point = percentOf(event)
  if (tool.value === 'rect' || tool.value === 'line') {
    draft.mode = tool.value
    draft.x1 = point.x
    draft.y1 = point.y
    draft.x2 = point.x
    draft.y2 = point.y
    listen(true)
    return
  }
  if (tool.value === 'polyline') {
    // 逐点落顶点：每次点击追加一个，双击 / Enter 结束
    draft.mode = 'polyline'
    draft.points.push([point.x, point.y])
    draft.cursor = [point.x, point.y]
    listen(true)
    return
  }
  if (tool.value === 'text') {
    openCreate({ shape: 'text', kind: '区域', posX: point.x, posY: point.y })
    tool.value = 'select'
    return
  }
  // 选择工具点空白 = 取消选中
  selectedId.value = null
}

function onElementDown(event: MouseEvent, marker: FloorMarker) {
  if (tool.value !== 'select') {
    return
  }
  event.stopPropagation()
  selectedId.value = marker.id
  const point = percentOf(event)
  draft.mode = 'move'
  draft.markerId = marker.id
  draft.x1 = point.x
  draft.y1 = point.y
  draft.offsetX = marker.posX
  draft.offsetY = marker.posY
  draft.moved = false
  listen(true)
}

function onMove(event: MouseEvent) {
  const point = percentOf(event)
  if (draft.mode === 'polyline') {
    draft.cursor = [point.x, point.y]
    return
  }
  if (draft.mode === 'rect' || draft.mode === 'line') {
    draft.x2 = point.x
    draft.y2 = point.y
    return
  }
  if (draft.mode === 'move' && draft.markerId) {
    const marker = markers.value.find((item) => item.id === draft.markerId)
    if (!marker) {
      return
    }
    const dx = point.x - draft.x1
    const dy = point.y - draft.y1
    draft.moved = draft.moved || Math.abs(dx) > 0.2 || Math.abs(dy) > 0.2
    if (marker.shape === 'line') {
      // 连线整体平移：起终点一起动
      const nx = clamp(draft.offsetX + dx, 0, 100)
      const ny = clamp(draft.offsetY + dy, 0, 100)
      const dxClamped = nx - marker.posX
      const dyClamped = ny - marker.posY
      marker.posX = nx
      marker.posY = ny
      marker.x2 = clamp((marker.x2 ?? 0) + dxClamped, 0, 100)
      marker.y2 = clamp((marker.y2 ?? 0) + dyClamped, 0, 100)
      return
    }
    if (marker.shape === 'polyline') {
      // 折线：全部顶点一起平移，首个顶点回写到 posX/posY 便于排序与定位
      const nx = clamp(draft.offsetX + dx, 0, 100)
      const ny = clamp(draft.offsetY + dy, 0, 100)
      const dxClamped = nx - marker.posX
      const dyClamped = ny - marker.posY
      const moved = pointsOf(marker).map(([x, y]) => [
        clamp(x + dxClamped, 0, 100),
        clamp(y + dyClamped, 0, 100),
      ])
      marker.posX = moved[0]?.[0] ?? marker.posX
      marker.posY = moved[0]?.[1] ?? marker.posY
      marker.pointsJson = JSON.stringify(moved)
      return
    }
    marker.posX = clamp(draft.offsetX + dx, 0, 100 - marker.width)
    marker.posY = clamp(draft.offsetY + dy, 0, 100 - marker.height)
  }
}

function onUp() {
  // 折线靠逐次点击落点，鼠标抬起不结束，只有双击 / Enter 才收尾
  if (draft.mode === 'polyline') {
    return
  }
  listen(false)
  const mode = draft.mode
  draft.mode = null

  if (mode === 'rect') {
    const width = Math.abs(draft.x2 - draft.x1)
    const height = Math.abs(draft.y2 - draft.y1)
    if (width < 1 || height < 1) {
      return
    }
    openCreate({
      shape: 'rect',
      kind: '区域',
      posX: Math.min(draft.x1, draft.x2),
      posY: Math.min(draft.y1, draft.y2),
      width,
      height,
    })
    return
  }

  if (mode === 'line') {
    const length = Math.hypot(draft.x2 - draft.x1, draft.y2 - draft.y1)
    if (length < 2) {
      return
    }
    openCreate({
      shape: 'line',
      kind: '区域',
      name: '产品流转',
      posX: draft.x1,
      posY: draft.y1,
      x2: draft.x2,
      y2: draft.y2,
      arrow: true,
    })
    return
  }

  if (mode === 'move' && draft.markerId && draft.moved) {
    const marker = markers.value.find((item) => item.id === draft.markerId)
    if (marker) {
      persistMove(marker)
    }
  }
  draft.markerId = null
}

/** 结束折线：≥2 个顶点才建图元 */
function finishPolyline() {
  // 双击 = 两次 mousedown + dblclick，第二次点击会多落一个几乎重合的点；
  // 相邻距离小于 0.5% 的顶点直接合并，否则每条折线末尾都带一个小疙瘩。
  const points: number[][] = []
  for (const point of draft.points) {
    const previous = points[points.length - 1]
    if (previous && Math.hypot(point[0] - previous[0], point[1] - previous[1]) < 0.5) {
      continue
    }
    points.push(point)
  }
  draft.mode = null
  draft.points = []
  draft.cursor = null
  listen(false)
  tool.value = 'select'
  if (points.length < 2) {
    ElMessage.warning('折线至少需要两个点')
    return
  }
  openCreate({
    shape: 'polyline',
    kind: '区域',
    name: '产品流转',
    points,
    lineStyle: defaultLineStyle.value,
    arrow: true,
  })
}

/**
 * 画布双击：折线结束时收尾。
 * 用 @dblclick 而不是 mousedown 计数 —— 但旧图元（区域/设备框）的 dblclick.stop
 * 会把事件吃掉，所以绘制折线期间必须让它们 pointer-events:none（样式里已按工具类型关掉）。
 */
function onCanvasDblClick() {
  if (!canEdit.value) return
  if (draft.mode === 'polyline') {
    finishPolyline()
  }
}

function cancelPolyline() {
  draft.mode = null
  draft.points = []
  draft.cursor = null
  listen(false)
  tool.value = 'select'
}

function listen(on: boolean) {
  window.removeEventListener('mousemove', onMove)
  window.removeEventListener('mouseup', onUp)
  if (on) {
    window.addEventListener('mousemove', onMove)
    window.addEventListener('mouseup', onUp)
  }
}

function clamp(value: number, min: number, max: number) {
  return Math.max(min, Math.min(max, value))
}

/** 拖动结束后落库；失败时回滚。 */
async function persistMove(marker: FloorMarker) {
  const payload = payloadOf(marker)
  try {
    await floorApi.updateMarker(marker.id, payload)
  } catch {
    await loadDetail()
  }
}

function payloadOf(marker: FloorMarker) {
  return {
    shape: marker.shape,
    kind: marker.kind,
    name: marker.name,
    code: marker.code ?? undefined,
    posX: marker.posX,
    posY: marker.posY,
    width: marker.width,
    height: marker.height,
    x2: marker.x2,
    y2: marker.y2,
    points: marker.shape === 'polyline' ? pointsOf(marker) : undefined,
    iconKey: marker.iconKey ?? undefined,
    lineStyle: marker.lineStyle,
    arrow: marker.arrow === 1,
    deptId: marker.deptId,
    equipmentCode: marker.equipmentCode ?? undefined,
    owner: marker.owner ?? undefined,
    info: marker.info ?? undefined,
  }
}

/* ------------------------------ 复制 ------------------------------ */
const round1 = (value: number) => Math.round(clamp(value, 0, 100) * 10) / 10

/** 复制出来的图元要错开一点，否则叠在原位看不出复制成功 */
function offsetPayload(marker: FloorMarker, dx: number, dy: number) {
  const base = payloadOf(marker)
  if (marker.shape === 'polyline') {
    const points = pointsOf(marker).map(([x, y]) => [round1(x + dx), round1(y + dy)])
    return {
      ...base,
      points,
      posX: points[0]?.[0] ?? marker.posX,
      posY: points[0]?.[1] ?? marker.posY,
    }
  }
  if (marker.shape === 'line') {
    return {
      ...base,
      posX: round1(marker.posX + dx),
      posY: round1(marker.posY + dy),
      x2: round1((marker.x2 ?? 0) + dx),
      y2: round1((marker.y2 ?? 0) + dy),
    }
  }
  return { ...base, posX: round1(marker.posX + dx), posY: round1(marker.posY + dy) }
}

/** 单个复制：偏移 +2%，Ctrl+D 与浮动条都走这里 */
async function duplicate(marker: FloorMarker) {
  if (!canEdit.value) return
  if (!planId.value) {
    return
  }
  await floorApi.createMarker(planId.value, offsetPayload(marker, 2, 2))
  selectedId.value = null
  ElMessage.success('已复制')
  await loadDetail()
}

const copyTarget = ref<FloorMarker | null>(null)

/** 批量复制：方向 + 数量 + 间距，一次请求落库 */
async function batchCopy() {
  if (!canEdit.value) return
  const marker = copyTarget.value
  if (!planId.value || !marker) {
    return
  }
  const count = Math.min(20, Math.max(1, copyForm.count))
  const gap = Math.max(0.5, copyForm.gap)
  const bodies = []
  for (let i = 1; i <= count; i++) {
    let dx = 0
    let dy = 0
    if (copyForm.direction === 'horizontal') {
      dx = gap * i
    } else if (copyForm.direction === 'vertical') {
      dy = gap * i
    } else {
      // 网格：按 3 列铺开
      dx = gap * (i % 3)
      dy = gap * Math.floor(i / 3)
    }
    bodies.push(offsetPayload(marker, dx, dy))
  }
  await floorApi.createMarkers(planId.value, bodies)
  copyVisible.value = false
  ElMessage.success(`已复制 ${count} 个`)
  await loadDetail()
}

function openCopyDialog(marker: FloorMarker) {
  copyTarget.value = marker
  copyForm.count = 3
  copyForm.direction = 'horizontal'
  copyForm.gap = 2
  copyVisible.value = true
}

/* ------------------------------ 双击编辑 ------------------------------ */
/** 单击只选中（便于拖动），双击才进抽屉改信息 */
function onElementDblClick(marker: FloorMarker) {
  openEdit(marker)
}

/* ------------------------------ 抽屉 ------------------------------ */
function openCreate(values: Partial<typeof form> & { shape: Shape }) {
  editingMarker.value = null
  Object.assign(form, {
    shape: values.shape,
    kind: values.kind ?? '区域',
    name: values.name ?? (values.shape === 'text' ? '标注' : values.shape === 'rect' ? '新区域' : '产品流转'),
    code: '',
    posX: values.posX ?? 0,
    posY: values.posY ?? 0,
    width: values.width ?? 0,
    height: values.height ?? 0,
    x2: values.x2 ?? 0,
    y2: values.y2 ?? 0,
    points: values.points ?? [],
    iconKey: '',
    lineStyle: values.lineStyle ?? defaultLineStyle.value,
    arrow: values.arrow ?? (values.shape !== 'rect' && values.shape !== 'text'),
    deptId: null,
    equipmentCode: '',
    owner: '',
    info: '',
  })
  drawerVisible.value = true
}

function openEdit(marker: FloorMarker) {
  editingMarker.value = marker
  Object.assign(form, {
    shape: marker.shape,
    kind: marker.kind,
    name: marker.name,
    code: marker.code ?? '',
    posX: marker.posX,
    posY: marker.posY,
    width: marker.width,
    height: marker.height,
    x2: marker.x2 ?? 0,
    y2: marker.y2 ?? 0,
    points: pointsOf(marker),
    iconKey: marker.iconKey ?? '',
    lineStyle: marker.lineStyle,
    arrow: marker.arrow === 1,
    deptId: marker.deptId,
    equipmentCode: marker.equipmentCode ?? '',
    owner: marker.owner ?? '',
    info: marker.info ?? '',
  })
  drawerVisible.value = true
}

async function saveMarker() {
  if (!canEdit.value) return
  if (!planId.value) {
    return
  }
  if (!form.name.trim()) {
    ElMessage.warning('名称不能为空')
    return
  }
  if (form.shape === 'rect' && (form.width <= 0 || form.height <= 0)) {
    ElMessage.warning('矩形的宽高必须大于 0')
    return
  }
  const payload = {
    shape: form.shape,
    kind: form.kind,
    name: form.name.trim(),
    code: form.code || undefined,
    posX: form.posX,
    posY: form.posY,
    width: form.width,
    height: form.height,
    x2: form.shape === 'line' ? form.x2 : undefined,
    y2: form.shape === 'line' ? form.y2 : undefined,
    points: form.shape === 'polyline' ? form.points : undefined,
    iconKey: form.shape === 'rect' && form.iconKey ? form.iconKey : undefined,
    lineStyle: form.lineStyle,
    arrow: form.arrow,
    deptId: form.deptId,
    equipmentCode: form.equipmentCode || undefined,
    owner: form.owner || undefined,
    info: form.info || undefined,
  }
  if (editingMarker.value) {
    await floorApi.updateMarker(editingMarker.value.id, payload)
  } else {
    await floorApi.createMarker(planId.value, payload)
  }
  drawerVisible.value = false
  ElMessage.success('已保存')
  await loadDetail()
  selectedId.value = null
}

async function removeMarker() {
  if (!canEdit.value) return
  if (!editingMarker.value) {
    return
  }
  await ElMessageBox.confirm(`删除「${editingMarker.value.name}」？`, '提示', { type: 'warning' })
  await floorApi.removeMarker(editingMarker.value.id)
  drawerVisible.value = false
  ElMessage.success('已删除')
  await loadDetail()
}

/** 快捷键：Delete 删除选中、Ctrl+D 复制选中、Enter 结束折线、Esc 取消 */
function onKeyDown(event: KeyboardEvent) {
  const target = event.target as HTMLElement | null
  if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) {
    return
  }
  if (draft.mode === 'polyline') {
    if (event.key === 'Enter') {
      event.preventDefault()
      finishPolyline()
    } else if (event.key === 'Escape') {
      event.preventDefault()
      cancelPolyline()
    }
    return
  }
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'd' && selected.value) {
    event.preventDefault()
    duplicate(selected.value)
    return
  }
  if ((event.key === 'Delete' || event.key === 'Backspace') && selected.value) {
    event.preventDefault()
    ElMessageBox.confirm(`删除「${selected.value.name}」？`, '提示', { type: 'warning' })
      .then(async () => {
        await floorApi.removeMarker(selected.value!.id)
        selectedId.value = null
        await loadDetail()
      })
      .catch(() => undefined)
  }
  if (event.key === 'Escape') {
    selectedId.value = null
  }
}

function deptNameOf(id: string | null) {
  return depts.value.find((dept) => dept.id === id)?.deptName ?? ''
}

function dashArray(style: string) {
  return style === 'dashed' ? '8 6' : style === 'dotted' ? '2 5' : undefined
}

const SHAPE_LABEL: Record<Shape, string> = {
  rect: '矩形',
  line: '连线',
  polyline: '折线',
  text: '文本',
}

onMounted(async () => {
  if (!projectStore.projects.length) {
    await projectStore.load()
  }
  depts.value = await deptApi.tree()
  await loadPlans()
  if (canvasEl.value) {
    observer = new ResizeObserver((entries) => {
      const rect = entries[0].contentRect
      size.w = rect.width
      size.h = rect.height
    })
    observer.observe(canvasEl.value)
  }
  window.addEventListener('keydown', onKeyDown)
  ready.value = true
})

/** 顶栏切换项目后重新加载 */
watch(() => projectStore.currentId, (id) => {
  if (ready.value && id) {
    loadPlans()
  }
})

onBeforeUnmount(() => {
  observer?.disconnect()
  window.removeEventListener('keydown', onKeyDown)
  listen(false)
})
</script>

<template>
  <div class="page print-landscape">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">平面布置图</h1>
        <p class="page-desc">
          空白画布手绘：矩形画房间（实线实墙 / 虚线无隔墙），折线或连线表示产品流转；
          图元可拖动、可复制多个，双击编辑信息。
        </p>
      </div>
      <div class="page-actions">
        <el-select v-model="planId" placeholder="选择布置图" class="toolbar-select" @change="loadDetail">
          <el-option v-for="plan in plans" :key="plan.id" :label="plan.name" :value="plan.id" />
        </el-select>
        <el-button v-if="canEdit" type="primary" @click="createPlan">新建布置图</el-button>
      </div>
    </div>

    <div class="toolbar">
      <el-radio-group v-model="tool">
        <el-radio-button value="select">选择/拖动</el-radio-button>
        <el-radio-button value="rect">矩形</el-radio-button>
        <el-radio-button value="line">连线</el-radio-button>
        <el-radio-button value="polyline">折线</el-radio-button>
        <el-radio-button value="text">文本</el-radio-button>
      </el-radio-group>

      <el-radio-group v-model="defaultLineStyle" size="small">
        <el-radio-button value="solid">实线</el-radio-button>
        <el-radio-button value="dashed">虚线</el-radio-button>
        <el-radio-button value="dotted">点线</el-radio-button>
      </el-radio-group>

      <el-button v-if="canEdit && selected" size="small" @click="duplicate(selected)">复制</el-button>
      <el-button v-if="canEdit && selected" size="small" @click="openCopyDialog(selected)">复制多个…</el-button>

      <span class="toolbar-spacer" />
      <el-tag type="primary" effect="plain">部门 {{ kpi.dept }}</el-tag>
      <el-tag type="success" effect="plain">设备 {{ kpi.equipment }}</el-tag>
      <el-tag type="info" effect="plain">区域 {{ kpi.area }}</el-tag>
    </div>

    <div v-if="!planId" class="card empty-block">
      <el-empty description="还没有平面布置图，点「新建布置图」开始" :image-size="96" />
    </div>

    <div v-else v-loading="loading" class="card plan-card">
      <div class="hint muted">
        {{ tool === 'rect' ? '按住鼠标拖出一个矩形即可画房间'
          : tool === 'line' ? '按住鼠标从起点拖到终点画连线，可开启箭头表示产品流转'
            : tool === 'polyline' ? '依次点击落顶点，双击或按 Enter 结束，Esc 取消'
              : tool === 'text' ? '在画布上点一下放一个文本标注'
                : '点选图元后可拖动摆位，双击编辑信息；连线与折线同样可点选拖动，Delete 删除，Ctrl+D 复制' }}
      </div>
      <div ref="canvasEl" class="floor-canvas" :class="`tool-${tool}`"
           @mousedown.prevent="onCanvasDown"
           @dblclick.prevent="onCanvasDblClick">
        <div class="grid-bg" />

        <!-- 连线 / 折线层：坐标换算成像素，stroke / marker 不会被画布比例拉变形 -->
        <svg class="line-layer" :width="size.w" :height="size.h">
          <defs>
            <marker id="flow-arrow" viewBox="0 0 10 10" refX="9" refY="5"
                    markerWidth="7" markerHeight="7" orient="auto-start-reverse">
              <path d="M 0 0 L 10 5 L 0 10 z" fill="#475569" />
            </marker>
            <marker id="flow-arrow-active" viewBox="0 0 10 10" refX="9" refY="5"
                    markerWidth="7" markerHeight="7" orient="auto-start-reverse">
              <path d="M 0 0 L 10 5 L 0 10 z" fill="#1d4ed8" />
            </marker>
          </defs>
          <g v-for="marker in lines" :key="marker.id" class="flow-group">
            <line :x1="pxX(marker.posX)" :y1="pxY(marker.posY)"
                  :x2="pxX(marker.x2 ?? 0)" :y2="pxY(marker.y2 ?? 0)"
                  :stroke="selectedId === marker.id ? '#1d4ed8' : '#475569'"
                  :stroke-width="selectedId === marker.id ? 3 : 2"
                  :stroke-dasharray="dashArray(marker.lineStyle)"
                  :marker-end="marker.arrow === 1
                    ? `url(#${selectedId === marker.id ? 'flow-arrow-active' : 'flow-arrow'})`
                    : undefined"
                  class="flow-line"
                  @mousedown.stop="onElementDown($event, marker)"
                  @dblclick.stop="onElementDblClick(marker)" />
          </g>
          <g v-for="marker in polylines" :key="marker.id" class="flow-group">
            <polyline :points="polylinePoints(marker)"
                      fill="none"
                      :stroke="selectedId === marker.id ? '#1d4ed8' : '#475569'"
                      :stroke-width="selectedId === marker.id ? 3 : 2"
                      :stroke-dasharray="dashArray(marker.lineStyle)"
                      stroke-linejoin="round"
                      :marker-end="marker.arrow === 1
                        ? `url(#${selectedId === marker.id ? 'flow-arrow-active' : 'flow-arrow'})`
                        : undefined"
                      class="flow-line"
                      @mousedown.stop="onElementDown($event, marker)"
                      @dblclick.stop="onElementDblClick(marker)" />
          </g>
          <line v-if="draftLine" v-bind="draftLine" stroke="#e6a23c" stroke-width="2"
                stroke-dasharray="6 4" />
          <polyline v-if="draftPolyline" :points="draftPolyline" fill="none"
                    stroke="#e6a23c" stroke-width="2" stroke-dasharray="6 4" />
        </svg>

        <!-- 矩形 / 文本层 -->
        <div v-for="marker in rects" :key="marker.id" class="marker"
             :class="[`marker-${marker.kind === '部门' ? 'dept' : marker.kind === '设备' ? 'equipment' : 'area'}`,
                      `style-${marker.lineStyle}`,
                      { selected: selectedId === marker.id, 'is-text': marker.shape === 'text' }]"
             :style="{
               left: `${marker.posX}%`, top: `${marker.posY}%`,
               width: marker.shape === 'text' ? 'auto' : `${marker.width}%`,
               height: marker.shape === 'text' ? 'auto' : `${marker.height}%`,
             }"
             @mousedown="onElementDown($event, marker)"
             @dblclick.stop="onElementDblClick(marker)">
          <span class="marker-label">
            <svg v-if="symbolOf(marker.iconKey)" class="marker-icon" viewBox="0 0 24 24"
                 aria-hidden="true">
              <path :d="symbolOf(marker.iconKey)!.path" fill="none" stroke="currentColor"
                    stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
            <span class="marker-name">{{ marker.name }}</span>
            <small v-if="marker.equipmentCode">{{ marker.equipmentCode }}</small>
            <small v-else-if="marker.deptId">{{ deptNameOf(marker.deptId) }}</small>
          </span>
        </div>

        <div v-if="draftRect" class="marker draft" :style="draftRect" />

        <div v-if="planId && !markers.length" class="placeholder">
          <p>空白画布</p>
          <p class="muted">选「矩形」画房间：实线表示实墙，虚线表示没有隔墙的开放区域</p>
        </div>
      </div>

      <div class="legend muted">
        <span><i class="legend-line solid" /> 实线 = 实墙</span>
        <span><i class="legend-line dashed" /> 虚线 = 无隔墙区域</span>
        <span><i class="legend-line dotted" /> 点线 = 参考线</span>
        <span><i class="legend-arrow" /> 箭头 = 产品流转方向</span>
        <span>折线用于不共线的流转路径</span>
      </div>
    </div>

    <el-drawer v-model="drawerVisible" :title="editingMarker ? '编辑图元' : '新建图元'" size="430px">
      <el-form :model="form" label-width="96px">
        <el-form-item label="图元">
          <el-tag>{{ SHAPE_LABEL[form.shape] }}</el-tag>
        </el-form-item>
        <el-form-item v-if="form.shape === 'rect'" label="图标">
          <div class="symbol-picker">
            <button v-for="symbol in FLOOR_SYMBOLS" :key="symbol.key" type="button"
                    class="symbol-btn" :class="{ active: form.iconKey === symbol.key }"
                    :title="symbol.label" @click="form.iconKey = form.iconKey === symbol.key ? '' : symbol.key">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path :d="symbol.path" fill="none" stroke="currentColor" stroke-width="1.6"
                      stroke-linecap="round" stroke-linejoin="round" />
              </svg>
              <span>{{ symbol.label }}</span>
            </button>
          </div>
        </el-form-item>
        <el-form-item label="分类">
          <el-radio-group v-model="form.kind">
            <el-radio value="区域">区域</el-radio>
            <el-radio value="部门">部门</el-radio>
            <el-radio value="设备">设备</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.name" placeholder="如 成膜车间 / 镀膜机 1# / 物流通道" />
        </el-form-item>
        <el-form-item label="编号">
          <el-input v-model="form.code" placeholder="可选，如 A-01" />
        </el-form-item>
        <el-form-item label="线型">
          <el-radio-group v-model="form.lineStyle">
            <el-radio value="solid">实线（实墙）</el-radio>
            <el-radio value="dashed">虚线（无隔墙）</el-radio>
            <el-radio value="dotted">点线</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.shape !== 'rect'" label="箭头">
          <el-switch v-model="form.arrow" active-text="表示产品流转方向" />
        </el-form-item>
        <el-form-item v-if="form.kind === '部门'" label="归属部门">
          <el-select v-model="form.deptId" clearable filterable style="width: 100%">
            <el-option v-for="dept in depts" :key="dept.id" :label="dept.deptName" :value="dept.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-else-if="form.kind === '设备'" label="设备编号">
          <el-input v-model="form.equipmentCode" placeholder="关联设备台账编号" />
        </el-form-item>
        <el-form-item label="责任人">
          <el-input v-model="form.owner" />
        </el-form-item>
        <el-form-item label="详情">
          <el-input v-model="form.info" type="textarea" :rows="4"
                    placeholder="职责、设备参数、环境要求等" />
        </el-form-item>

        <el-divider content-position="left">几何</el-divider>
        <el-form-item v-if="form.shape === 'rect'" label="位置">
          <el-input-number v-model="form.posX" :precision="1" :step="1" style="width: 46%" />
          <span class="muted" style="margin: 0 6px">X %</span>
          <el-input-number v-model="form.posY" :precision="1" :step="1" style="width: 46%" />
        </el-form-item>
        <el-form-item v-if="form.shape === 'rect'" label="宽高">
          <el-input-number v-model="form.width" :min="0.5" :precision="1" style="width: 46%" />
          <span class="muted" style="margin: 0 6px">W / H %</span>
          <el-input-number v-model="form.height" :min="0.5" :precision="1" style="width: 46%" />
        </el-form-item>
        <el-form-item v-if="form.shape === 'line'" label="起点">
          <el-input-number v-model="form.posX" :precision="1" style="width: 46%" />
          <span class="muted" style="margin: 0 6px">X / Y %</span>
          <el-input-number v-model="form.posY" :precision="1" style="width: 46%" />
        </el-form-item>
        <el-form-item v-if="form.shape === 'line'" label="终点">
          <el-input-number v-model="form.x2" :precision="1" style="width: 46%" />
          <span class="muted" style="margin: 0 6px">X / Y %</span>
          <el-input-number v-model="form.y2" :precision="1" style="width: 46%" />
        </el-form-item>
        <el-form-item v-if="form.shape === 'polyline'" label="顶点">
          <span class="muted">{{ form.points.length }} 个顶点 · 拖动图元即可整体移动</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button v-if="editingMarker" type="danger" plain @click="removeMarker">删除</el-button>
        <el-button v-if="editingMarker" @click="duplicate(editingMarker)">复制一份</el-button>
        <el-button v-if="editingMarker" @click="openCopyDialog(editingMarker)">复制多个…</el-button>
        <el-button @click="drawerVisible = false">取消</el-button>
        <el-button type="primary" @click="saveMarker">保存</el-button>
      </template>
    </el-drawer>

    <el-dialog v-model="copyVisible" title="复制多个" width="420px">
      <el-form label-width="88px">
        <el-form-item label="图元">
          <span>{{ copyTarget?.name }}</span>
        </el-form-item>
        <el-form-item label="数量">
          <el-input-number v-model="copyForm.count" :min="1" :max="20" />
        </el-form-item>
        <el-form-item label="排列">
          <el-radio-group v-model="copyForm.direction">
            <el-radio-button value="horizontal">横向</el-radio-button>
            <el-radio-button value="vertical">纵向</el-radio-button>
            <el-radio-button value="grid">网格</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="间距">
          <el-input-number v-model="copyForm.gap" :min="0.5" :max="40" :step="0.5" :precision="1" />
          <span class="muted" style="margin-left: 8px">% 画布宽/高</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="copyVisible = false">取消</el-button>
        <el-button type="primary" @click="batchCopy">复制</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
/*
 * 单屏布局：页头 / 工具栏固定，画布卡片吃掉剩余高度。
 * 外层 .main 本身是滚动容器，这里把 .page 撑满它的内容盒，
 * 画布不再用 16:9 比例乘出 900px 的固定高度，避免整页上下滚动。
 */
.page {
  display: flex;
  flex-direction: column;
  /* .main 的可视高度 = 视口 - 顶栏 - 上下内边距；不依赖百分比高度在 flex 父级里的解析 */
  height: calc(100vh - var(--header-height) - var(--space-6) - var(--space-8));
  min-height: 420px;
}

.plan-card {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}

.hint {
  margin-bottom: 8px;
  font-size: 12px;
}

.floor-canvas {
  position: relative;
  flex: 1;
  width: 100%;
  min-height: 360px;
  background: #fdfefe;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
  overflow: hidden;
  user-select: none;
}

.floor-canvas.tool-rect,
.floor-canvas.tool-line,
.floor-canvas.tool-polyline,
.floor-canvas.tool-text {
  cursor: crosshair;
}

/* 淡网格：画图时便于对齐，打印时不需要 */
.grid-bg {
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(to right, rgba(148, 163, 184, 0.16) 1px, transparent 1px),
    linear-gradient(to bottom, rgba(148, 163, 184, 0.16) 1px, transparent 1px);
  background-size: 2% 3.55%;
  pointer-events: none;
}

/*
 * 容器本身不接事件（空白处仍由画布容器处理按下拖框），
 * 但线元素单独打开命中：之前整层 pointer-events:none，导致连线根本点不中、拖不动、删不掉。
 */
.line-layer {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.flow-line {
  pointer-events: stroke;
  cursor: move;
  transition: stroke 0.12s;
}

/* 绘制其它图元时，线也不要抢事件 */
.tool-rect .flow-line,
.tool-line .flow-line,
.tool-polyline .flow-line,
.tool-text .flow-line {
  pointer-events: none;
}

.marker-icon {
  width: 18px;
  height: 18px;
  flex: none;
}

.marker.is-text {
  border: none !important;
  background: transparent !important;
  padding: 2px 6px;
  border-radius: 4px;
  color: var(--apqp-text-secondary);
}

.marker.is-text .marker-label {
  flex-direction: row;
  gap: 4px;
}

.marker.is-text.selected {
  box-shadow: 0 0 0 2px rgba(29, 78, 216, 0.35);
}

.symbol-picker {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
  width: 100%;
}

.symbol-btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  padding: 6px 2px;
  background: var(--apqp-bg-subtle);
  border: 1px solid var(--apqp-border);
  border-radius: 6px;
  color: var(--apqp-text-secondary);
  font-size: 11px;
  line-height: 1.2;
  cursor: pointer;
  transition: border-color 150ms ease, color 150ms ease, background-color 150ms ease;
}

.symbol-btn svg {
  width: 20px;
  height: 20px;
}

.symbol-btn:hover {
  border-color: var(--apqp-primary-border);
  color: var(--apqp-primary);
}

.symbol-btn.active {
  border-color: var(--apqp-primary);
  background: var(--apqp-primary-soft);
  color: var(--apqp-primary);
}

.marker {
  position: absolute;
  box-sizing: border-box;
  border: 2px solid;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  cursor: move;
}

.model-select .marker {
  cursor: move;
}

/*
 * 绘制中的图元不能让画布上的旧图元抢事件：
 * 之前只盖了 rect / line，画折线时点在已有区域上，双击被区域的 @dblclick.stop 吃掉，
 * 折线就永远结束不了 —— 必须把 polyline 与 text 也关掉命中。
 */
.tool-rect .marker,
.tool-line .marker,
.tool-polyline .marker,
.tool-text .marker {
  pointer-events: none;
}

.marker.selected {
  box-shadow: 0 0 0 3px rgba(29, 78, 216, 0.25);
  border-color: #1d4ed8 !important;
}

.marker-dept {
  border-color: var(--apqp-primary);
  background: rgba(64, 158, 255, 0.12);
  color: #1d4ed8;
}

.marker-equipment {
  border-color: var(--apqp-success);
  background: rgba(103, 194, 58, 0.14);
  color: #2f7d1e;
}

.marker-area {
  border-color: #94a3b8;
  background: rgba(148, 163, 184, 0.1);
  color: #475569;
}

.marker.style-dashed {
  border-style: dashed;
}

.marker.style-dotted {
  border-style: dotted;
}

.marker.draft {
  border-color: var(--apqp-warning);
  background: rgba(230, 162, 60, 0.16);
  border-style: dashed;
  pointer-events: none;
}

.marker-label {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  text-align: center;
  padding: 0 4px;
  line-height: 1.3;
  pointer-events: none;
}

.marker-name {
  white-space: nowrap;
}

.marker-label small {
  font-size: 11px;
  opacity: 0.8;
}

.placeholder {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  pointer-events: none;
  color: var(--apqp-text-muted);
}

.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 18px;
  margin-top: 8px;
  font-size: 12px;
}

.legend-line {
  display: inline-block;
  width: 28px;
  height: 0;
  margin-right: 6px;
  vertical-align: middle;
  border-top: 2px solid #475569;
}

.legend-line.dashed {
  border-top-style: dashed;
}

.legend-line.dotted {
  border-top-style: dotted;
}

.legend-arrow {
  display: inline-block;
  width: 0;
  height: 0;
  margin-right: 6px;
  vertical-align: middle;
  border-left: 10px solid #475569;
  border-top: 5px solid transparent;
  border-bottom: 5px solid transparent;
}

@media print {
  /* 打印回到内容高度 + 固定比例，不跟着屏幕的单屏弹性布局被压缩 */
  .page {
    display: block;
    height: auto;
  }

  .plan-card {
    display: block;
  }

  .floor-canvas {
    flex: none;
    aspect-ratio: 16 / 9;
    min-height: 460px;
  }

  .grid-bg {
    display: none;
  }
}
</style>
