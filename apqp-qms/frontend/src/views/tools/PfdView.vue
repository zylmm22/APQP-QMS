<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { pfdApi, type PfdFlow, type PfdLink, type PfdMode, type PfdStep, type StepType } from '@/api/pfd'
import { aiApi, fmeaApi } from '@/api/quality'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import PfdDesigner, { type Direction } from '@/components/PfdDesigner.vue'
import { compressImage } from '@/utils/image'
import { useImagePaste } from '@/composables/useImagePaste'
import { choosePfdSyncMode } from '@/utils/pfdMapping'
import type { UiTagType } from '@/types/ui'

const projectStore = useProjectStore()
const userStore = useUserStore()
const canEdit = computed(() => userStore.hasPermission('pfd.edit'))

const mode = ref<PfdMode>('PROCESS')
const flows = ref<PfdFlow[]>([])
const flowId = ref<string | null>(null)
const steps = ref<PfdStep[]>([])
const links = ref<PfdLink[]>([])
const loading = ref(false)

const selectedStep = ref<PfdStep | null>(null)
const selectedLink = ref<PfdLink | null>(null)
const designer = ref<InstanceType<typeof PfdDesigner>>()

/** 截图底图（data URL）：有图时画布以它为背景，可描点建工序 */
const backgroundImage = ref<string | null>(null)

const currentFlow = computed(() => flows.value.find((item) => item.id === flowId.value) ?? null)
const published = computed(() => currentFlow.value?.status === '已发布')
/** 已发布锁定，或当前账号没有编辑权限，都按只读渲染 */
const readonly = computed(() => published.value || !canEdit.value)

const stepForm = reactive({
  stepNo: '',
  name: '',
  stepType: '加工' as StepType,
  materialName: '',
  equipment: '',
  measurementEquipment: '',
  fixture: '',
  inputDesc: '',
  outputDesc: '',
  productChar: '',
  processChar: '',
  specialSymbol: '',
  keyChar: '',
  controlMethod: '',
  status: '草稿',
  remark: '',
})

const STEP_OPTIONS: StepType[] = ['加工', '检验', '搬运', '暂存']
const TYPE_TAG: Record<string, UiTagType> = {
  加工: 'primary',
  制造: 'primary',
  检验: 'warning',
  搬运: 'success',
  暂存: 'info',
}

async function loadFlows() {
  if (!projectStore.currentId) {
    return
  }
  loading.value = true
  try {
    flows.value = await pfdApi.flows(projectStore.currentId, mode.value)
    if (!flows.value.some((flow) => flow.id === flowId.value)) {
      flowId.value = flows.value[0]?.id ?? null
    }
    await loadCanvas()
  } finally {
    loading.value = false
  }
}

async function loadCanvas() {
  if (flowId.value == null) {
    steps.value = []
    links.value = []
    selectedStep.value = null
    selectedLink.value = null
    backgroundImage.value = null
    return
  }
  const canvas = await pfdApi.canvas(flowId.value)
  steps.value = canvas.steps
  links.value = canvas.links
  // 底图单独取：几百 KB，画布响应不带着走
  const image = await pfdApi.image(flowId.value)
  backgroundImage.value = image.imageData ?? null
  backgroundWidth.value = image.imageWidth ?? null
  backgroundHeight.value = image.imageHeight ?? null
  selectedStep.value = null
  selectedLink.value = null
  // 切换流程图后重新适应画布
  await nextTick()
  designer.value?.reload()
}

function onSelectStep(step: PfdStep | null) {
  selectedStep.value = step
  if (step) {
    selectedLink.value = null
    Object.assign(stepForm, {
      stepNo: step.stepNo,
      name: step.name,
      stepType: step.stepType,
      materialName: step.materialName ?? '',
      equipment: step.equipment ?? '',
      measurementEquipment: step.measurementEquipment ?? '',
      fixture: step.fixture ?? '',
      inputDesc: step.inputDesc ?? '',
      outputDesc: step.outputDesc ?? '',
      productChar: step.productChar ?? '',
      processChar: step.processChar ?? '',
      specialSymbol: step.specialSymbol ?? '',
      keyChar: step.keyChar ?? '',
      controlMethod: step.controlMethod ?? '',
      status: step.status,
      remark: step.remark ?? '',
    })
  }
}

function onSelectLink(link: PfdLink | null) {
  selectedLink.value = link
  if (link) {
    selectedStep.value = null
  }
}

async function createStep(payload: { stepType: StepType; posX: number; posY: number; name?: string }) {
  if (flowId.value == null) {
    ElMessage.warning('请先新建流程图')
    return
  }
  const name = payload.name ?? payload.stepType
  await pfdApi.createStep(flowId.value, {
    name,
    stepType: payload.stepType,
    posX: payload.posX,
    posY: payload.posY,
  })
  await loadCanvas()
  ElMessage.success(`已新增「${name}」工序，请在右侧补充属性`)
}

/* ------------------------------ 工序截图 ------------------------------ */
/**
 * 工序截图定位为「识别用图」：先存进流程图记录供 AI 识别读取，
 * 识别导入后默认自动废弃（识别弹窗里可勾选保留为底图，用于人工描点）。
 *
 * AI 未配置时退回旧行为：截图直接当底图，人工描点建工序。
 * 超过 1600px 宽的截图会等比压缩，避免把库撑大。
 */
/** 底图自然尺寸：落库给 X6 定背景图坐标系，也决定「适应窗口」的范围 */
const backgroundWidth = ref<number | null>(null)
const backgroundHeight = ref<number | null>(null)

/** 文件选择、粘贴、拖入三条路径共用 */
async function applyBackground(file: File) {
  if (!canEdit.value) return
  if (flowId.value == null) {
    return
  }
  try {
    const payload = await compressImage(file)
    await pfdApi.saveImage(flowId.value, {
      imageData: payload.dataUrl,
      width: payload.width,
      height: payload.height,
    })
    backgroundImage.value = payload.dataUrl
    backgroundWidth.value = payload.width
    backgroundHeight.value = payload.height
    await nextTick()
    designer.value?.fitToBackground()
    if (aiConfigured.value) {
      // 一次操作完成「上传 → 识别」：识别用图默认在导入后废弃
      ElMessage.success(`识别用图已上传（${payload.width}×${payload.height}），正在识别工序…`)
      await recognizeSteps()
    } else {
      ElMessage.success(`底图已保存（${payload.width}×${payload.height}），点工具条「描点建工序」开始摆工序`
        + '；管理员在「系统管理 → AI 配置」启用后可自动识别')
    }
  } catch (error) {
    ElMessage.error((error as Error).message || '底图保存失败')
  }
}

function pickImage() {
  const input = document.createElement('input')
  input.type = 'file'
  input.accept = 'image/*'
  input.onchange = () => {
    const file = input.files?.[0]
    if (file) {
      applyBackground(file)
    }
  }
  input.click()
}

/** 粘贴 / 拖入：画布区直接 Ctrl+V 或拖图片进来，省掉「截图 → 存盘 → 选文件」 */
const { isDragging, onDragEnter, onDragOver, onDragLeave, onDrop } = useImagePaste({
  enabled: () => !readonly.value,
  onImage: (file) => applyBackground(file),
  onReject: (message) => ElMessage.warning(message),
  rejectMessage: '请拖入图片文件（png / jpg）',
})

async function clearBackground() {
  if (!canEdit.value) return
  if (flowId.value == null) {
    return
  }
  try {
    await pfdApi.clearImage(flowId.value)
  } catch (error) {
    ElMessage.error((error as Error).message || '底图清除失败')
    return
  }
  backgroundImage.value = null
  backgroundWidth.value = null
  backgroundHeight.value = null
  await nextTick()
  designer.value?.fit()
  ElMessage.success('底图已清除')
}

/**
 * 导入识别结果后自动废弃识别用图（弹窗开关默认关闭时走这里）。
 * 与 clearBackground 分开：模板事件会带参调用，这里保持无参且失败只轻提示。
 */
async function dropRecognitionImage(): Promise<boolean> {
  if (flowId.value == null || !backgroundImage.value) return false
  try {
    await pfdApi.clearImage(flowId.value)
  } catch {
    ElMessage.warning('识别用图未能自动废弃，可在工具栏点「清除底图」')
    return false
  }
  backgroundImage.value = null
  backgroundWidth.value = null
  backgroundHeight.value = null
  await nextTick()
  designer.value?.fit()
  return true
}

/* ------------------------------ AI 识别工序 ------------------------------ */
/**
 * 识别只出草稿，用户在弹窗里改完名称与类型再导入。
 *
 * 模型给的是截图百分比坐标，这里换算成 X6 图坐标（与底图同一坐标系）：
 * 底图逻辑宽固定 1200，高按原图比例推；节点按中心点摆放。
 */
const AI_LOGICAL_WIDTH = 1200
const AI_NODE_WIDTH = 168
const AI_NODE_HEIGHT = 60

const aiConfigured = ref(false)
const aiProvider = ref<'OPENAI_COMPATIBLE' | 'OLLAMA'>('OPENAI_COMPATIBLE')
const aiBusy = ref(false)
const aiDialog = ref(false)
/** 导入后是否把识别用图留作底图（默认废弃，只有人工描点时才需要保留） */
const aiKeepImage = ref(false)
const aiModel = ref('')
const aiWarnings = ref<string[]>([])
const aiResult = ref<{ steps: Array<{ name: string; stepType: StepType; x: number | null; y: number | null }>; links: Array<[number, number]> }>({ steps: [], links: [] })

async function loadAiStatus() {
  try {
    const status = await aiApi.status()
    aiConfigured.value = status.configured
    aiProvider.value = status.provider
  } catch {
    aiConfigured.value = false
  }
}

async function recognizeSteps() {
  if (flowId.value == null || !backgroundImage.value) {
    ElMessage.warning('请先上传或粘贴流程图截图')
    return
  }
  aiBusy.value = true
  try {
    const result = await aiApi.recognizePfd(flowId.value)
    aiResult.value = {
      steps: result.steps.map((step) => ({
        name: step.name,
        stepType: STEP_OPTIONS.includes(step.stepType as StepType)
          ? step.stepType as StepType : '加工',
        x: step.x,
        y: step.y,
      })),
      links: result.links,
    }
    aiWarnings.value = result.warnings ?? []
    aiModel.value = result.model
    aiKeepImage.value = false
    aiDialog.value = true
  } catch (error) {
    ElMessage.error((error as Error).message || '识别失败')
  } finally {
    aiBusy.value = false
  }
}

function removeAiStep(index: number) {
  aiResult.value.steps.splice(index, 1)
  aiResult.value.links = aiResult.value.links
    .filter(([source, target]) => source !== index && target !== index)
    .map(([source, target]) => [
      source > index ? source - 1 : source,
      target > index ? target - 1 : target,
    ] as [number, number])
}

/** 百分比 → 画布坐标；没有坐标的按序号排一行，导入后再拖动 */
function aiStepPosition(index: number, step: { x: number | null; y: number | null }) {
  const ratio = backgroundWidth.value && backgroundHeight.value
    ? backgroundHeight.value / backgroundWidth.value : 0.56
  const logicalHeight = Math.round(AI_LOGICAL_WIDTH * ratio)
  const x = step.x == null ? 40 + index * (AI_NODE_WIDTH + 60) : (step.x / 100) * AI_LOGICAL_WIDTH
  const y = step.y == null ? logicalHeight / 2 : (step.y / 100) * logicalHeight
  return {
    posX: Math.round(x - AI_NODE_WIDTH / 2),
    posY: Math.round(y - AI_NODE_HEIGHT / 2),
  }
}

async function importAiSteps() {
  if (flowId.value == null) {
    return
  }
  const valid = aiResult.value.steps.filter((step) => step.name.trim())
  if (!valid.length) {
    ElMessage.warning('至少保留一道工序')
    return
  }
  const remap = new Map<number, number>()
  let next = 0
  aiResult.value.steps.forEach((step, index) => {
    if (step.name.trim()) {
      remap.set(index, next++)
    }
  })
  const steps = aiResult.value.steps
    .filter((step) => step.name.trim())
    .map((step, index) => ({
      name: step.name.trim(),
      stepType: step.stepType,
      ...aiStepPosition(index, step),
    }))
  const links = aiResult.value.links
    .map(([source, target]) => [remap.get(source), remap.get(target)] as [number | undefined, number | undefined])
    .filter(([source, target]) => source != null && target != null)
    .map(([source, target]) => [source as number, target as number] as [number, number])
  aiBusy.value = true
  try {
    const result = await pfdApi.createStepsBulk(flowId.value, { steps, links })
    aiDialog.value = false
    await loadCanvas()
    // 识别用图只是临时输入：导入后默认废弃，避免它一直充当底图
    const discarded = aiKeepImage.value ? false : await dropRecognitionImage()
    ElMessage.success(`已导入 ${result.steps} 道工序、${result.links} 条连线`
      + (discarded ? '；识别用图已废弃' : '')
      + (result.messages.length ? `；${result.messages.length} 条提示` : ''))
  } catch (error) {
    ElMessage.error((error as Error).message || '导入失败')
  } finally {
    aiBusy.value = false
  }
}

/* ------------------------------ PFMEA 映射 ------------------------------ */
async function mapToPfmea() {
  if (!projectStore.currentId || flowId.value == null) {
    return
  }
  if (mode.value !== 'PROCESS') {
    ElMessage.warning('请切到「过程流程图」再映射')
    return
  }
  const preview = await fmeaApi.previewStructureFromPfd(projectStore.currentId, flowId.value)
  const syncMode = await choosePfdSyncMode(preview)
  if (!syncMode) return
  const result = await fmeaApi.structureFromPfd(projectStore.currentId, flowId.value, syncMode)
  ElMessage.success(
    `映射完成：同步 ${result.updated} 道、新增 ${result.inserted} 道、移除旧工序 ${result.removed} 道`
      + (result.keptObsolete ? `，保留含分析的旧工序 ${result.keptObsolete} 道` : ''),
  )
}

/** 拖动工序：先更新本地（画布不跳回），再落库；失败时重新拉取恢复。 */
async function moveStep(payload: { stepId: string; posX: number; posY: number }) {
  const step = steps.value.find((item) => item.id === payload.stepId)
  if (!step || readonly.value) {
    return
  }
  if (step.posX === payload.posX && step.posY === payload.posY) {
    return
  }
  step.posX = payload.posX
  step.posY = payload.posY
  try {
    await pfdApi.moveStep(payload.stepId, payload.posX, payload.posY)
  } catch {
    await loadCanvas()
  }
}

/** 自动排列：设计器已把坐标应用到画布，这里只负责批量落库。 */
async function layoutSteps(updates: { stepId: string; posX: number; posY: number }[]) {
  if (readonly.value) {
    return
  }
  await Promise.all(updates.map(async (item) => {
    const step = steps.value.find((row) => row.id === item.stepId)
    if (step) {
      step.posX = item.posX
      step.posY = item.posY
    }
    await pfdApi.moveStep(item.stepId, item.posX, item.posY)
  }))
}

async function createLink(payload: { sourceStepId: string; targetStepId: string }) {
  if (!canEdit.value) return
  if (flowId.value == null) {
    return
  }
  try {
    await pfdApi.createLink(flowId.value, payload.sourceStepId, payload.targetStepId)
    await loadCanvas()
  } catch {
    await loadCanvas()
  }
}

async function deleteLink(id: string) {
  if (!canEdit.value) return
  await pfdApi.deleteLink(id)
  selectedLink.value = null
  await loadCanvas()
  ElMessage.success('连线已删除')
}

async function saveStep() {
  if (!canEdit.value) return
  if (!selectedStep.value) {
    return
  }
  if (!stepForm.name.trim()) {
    ElMessage.warning('工序名称不能为空')
    return
  }
  const step = selectedStep.value
  await pfdApi.updateStep(step.id, { ...stepForm, posX: step.posX, posY: step.posY })
  await loadCanvas()
  const updated = steps.value.find((item) => item.id === step.id)
  if (updated) {
    onSelectStep(updated)
  }
  ElMessage.success('已保存')
}

async function removeStep() {
  if (!canEdit.value) return
  if (!selectedStep.value) {
    return
  }
  await ElMessageBox.confirm(`确定删除工序「${selectedStep.value.name}」？关联连线会一并删除。`, '提示', {
    type: 'warning',
  })
  await pfdApi.deleteStep(selectedStep.value.id)
  selectedStep.value = null
  await loadCanvas()
  ElMessage.success('工序已删除')
}

async function publish() {
  if (!canEdit.value) return
  if (!flowId.value) {
    return
  }
  await ElMessageBox.confirm('发布后流程图将锁定，需撤回才能继续编辑。确定发布？', '发布流程图', {
    type: 'warning',
  })
  await pfdApi.publishFlow(flowId.value)
  await loadFlows()
  ElMessage.success('流程图已发布')
}

async function withdraw() {
  if (!canEdit.value) return
  if (!flowId.value) {
    return
  }
  await pfdApi.withdrawFlow(flowId.value)
  await loadFlows()
  ElMessage.success('已撤回为草稿')
}

const createFlowVisible = ref(false)
const newFlow = reactive({ name: '', code: '', description: '' })
const projectProductName = computed(() =>
  projectStore.current?.productName?.trim() || projectStore.current?.name?.trim() || '产品')

function defaultFlowName(targetMode: PfdMode): string {
  return `${projectProductName.value}${targetMode === 'INITIAL' ? '初始过程图' : '过程流程图'}`
}

function openCreateFlow() {
  if (!canEdit.value) return
  newFlow.name = defaultFlowName(mode.value)
  newFlow.code = ''
  newFlow.description = ''
  createFlowVisible.value = true
}

async function submitCreateFlow() {
  if (!projectStore.currentId) {
    ElMessage.warning('请先选择项目')
    return
  }
  if (!newFlow.name.trim()) {
    ElMessage.warning('流程图名称不能为空')
    return
  }
  const id = await pfdApi.createFlow({
    projectId: projectStore.currentId,
    name: newFlow.name.trim(),
    code: newFlow.code.trim() || undefined,
    pfdMode: mode.value,
    description: newFlow.description,
  })
  createFlowVisible.value = false
  flowId.value = id
  await loadFlows()
  ElMessage.success('流程图已创建')
}

/* 工序清单表格（画布之外的清单视图，便于按工序号核对） */
const showList = ref(false)

/** 自动排列方向：横向看流程主干，纵向适合工序多的长流程，反向用于回炉/返修支线 */
const direction = ref<Direction>('LR')

watch(mode, () => {
  if (createFlowVisible.value) newFlow.name = defaultFlowName(mode.value)
  void loadFlows()
})
watch(() => projectStore.currentId, loadFlows)

/** 换排布方向后自动重排一次：只换出线口不换位置会得到横向节点配纵向连线的怪图 */
watch(direction, async () => {
  await nextTick()
  if (!readonly.value && steps.value.length) {
    designer.value?.autoLayout()
  }
})

onMounted(async () => {
  if (!projectStore.projects.length) {
    await projectStore.load()
  }
  await loadFlows()
  await loadAiStatus()
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">工艺流程图 PFD</h1>
        <p class="page-desc">
          工序顺序以连线为准；AI 导入保留截图位置，点「自动排列」会按当前画布大小回形重排。
        </p>
      </div>
      <div class="page-actions">
        <el-button v-if="canEdit" @click="openCreateFlow">新建流程图</el-button>
        <el-button v-if="currentFlow && !published && canEdit" type="primary" @click="publish">发布</el-button>
        <el-button v-if="currentFlow && published && canEdit" @click="withdraw">撤回发布</el-button>
        <el-tag v-if="currentFlow" :type="published ? 'success' : 'info'" effect="plain">
          {{ currentFlow.status }} · {{ currentFlow.version }}
        </el-tag>
      </div>
    </div>

    <div class="toolbar">
      <el-radio-group v-model="mode">
        <el-radio-button value="INITIAL">初始流程图</el-radio-button>
        <el-radio-button value="PROCESS">过程流程图</el-radio-button>
      </el-radio-group>

      <el-select v-model="flowId" placeholder="选择流程图" class="toolbar-select-wide" @change="loadCanvas">
        <el-option v-for="flow in flows" :key="flow.id" :label="`${flow.name}（${flow.version}）`"
                   :value="flow.id" />
      </el-select>

      <span class="toolbar-spacer" />

      <span class="muted">布局</span>
      <el-radio-group v-model="direction" size="small">
        <el-radio-button value="LR">横向</el-radio-button>
        <el-radio-button value="TB">纵向</el-radio-button>
        <el-radio-button value="RL">反向横</el-radio-button>
        <el-radio-button value="BT">反向纵</el-radio-button>
      </el-radio-group>
      <el-button @click="designer?.fit()">适应画布</el-button>
      <el-button @click="showList = !showList">{{ showList ? '隐藏清单' : '工序清单' }}</el-button>
    </div>

    <div v-if="flowId" class="toolbar">
      <el-button :disabled="readonly" @click="pickImage">
        {{ backgroundImage ? '更换工序截图' : '上传工序截图' }}
      </el-button>
      <el-button v-if="backgroundImage" :disabled="readonly" @click="clearBackground">
        清除底图
      </el-button>
      <el-button v-if="backgroundImage" type="primary" plain
                 :loading="aiBusy" :disabled="readonly || !aiConfigured" @click="recognizeSteps">
        AI 识别工序
      </el-button>
      <span class="muted">
        上传工序截图即可让 AI 识别工序（识别用图导入后默认自动废弃）；
        也可 Ctrl+V 粘贴或拖进画布，用「描点建工序」逐道摆。
      </span>
      <span v-if="!aiConfigured" class="muted">AI 未配置，请管理员到「系统管理 → AI 配置」设置</span>
      <span v-else-if="aiProvider === 'OLLAMA'" class="muted">Ollama 图片识别需使用视觉模型</span>
      <span class="toolbar-spacer" />
      <el-button type="primary" plain :disabled="mode !== 'PROCESS'" @click="mapToPfmea">
        映射到 PFMEA 结构
      </el-button>
    </div>

    <div v-if="!flowId" class="card empty-block">
      <el-empty description="该项目下还没有流程图，点「新建流程图」开始" :image-size="96" />
    </div>

    <div v-else v-loading="loading" class="workspace">
      <div class="canvas-drop" :class="{ 'is-dragging': isDragging }"
           @dragenter="onDragEnter" @dragover="onDragOver"
           @dragleave="onDragLeave" @drop="onDrop">
        <PfdDesigner ref="designer" :steps="steps" :links="links" :mode="mode" :readonly="readonly"
                     :height="560" :direction="direction" :background-image="backgroundImage"
                     :background-width="backgroundWidth" :background-height="backgroundHeight"
                     @create-step="createStep" @create-link="createLink"
                     @move-step="moveStep" @layout-steps="layoutSteps"
                     @delete-link="deleteLink" @select-step="onSelectStep" @select-link="onSelectLink"
                     @clear-background="clearBackground" />
      </div>

      <div class="side">
        <div v-if="selectedStep" class="card side-card">
          <div class="side-title">
            工序属性
            <el-tag size="small" :type="TYPE_TAG[selectedStep.stepType]">
              {{ selectedStep.stepType }}
            </el-tag>
          </div>
          <el-form label-width="96px" size="small" :disabled="readonly">
            <el-form-item label="工序号">
              <el-input v-model="stepForm.stepNo" />
            </el-form-item>
            <el-form-item label="名称" required>
              <el-input v-model="stepForm.name" />
            </el-form-item>
            <el-form-item label="类型">
              <el-select v-model="stepForm.stepType" style="width: 100%">
                <el-option v-for="type in STEP_OPTIONS" :key="type" :label="type" :value="type" />
              </el-select>
            </el-form-item>
            <el-divider content-position="left">投入与设备</el-divider>
            <el-form-item label="原材料">
              <el-input v-model="stepForm.materialName" placeholder="如 合金带 / 隔离层浆料" />
            </el-form-item>
            <el-form-item label="生产设备">
              <el-input v-model="stepForm.equipment" />
            </el-form-item>
            <el-form-item label="测量设备">
              <el-input v-model="stepForm.measurementEquipment"
                        placeholder="如 游标卡尺 / 显微镜 / DELTA 系统" />
            </el-form-item>
            <el-form-item label="工装">
              <el-input v-model="stepForm.fixture" />
            </el-form-item>
            <el-divider content-position="left">特性与控制</el-divider>
            <el-form-item label="产品特性">
              <el-input v-model="stepForm.productChar" type="textarea" :rows="2"
                        placeholder="如 阻值 / 外观 / 尺寸" />
            </el-form-item>
            <el-form-item label="过程特性">
              <el-input v-model="stepForm.processChar" type="textarea" :rows="2"
                        placeholder="如 材料选择 / 切割参数 / 网版目数" />
            </el-form-item>
            <el-form-item label="特殊特性">
              <el-input v-model="stepForm.specialSymbol" placeholder="如 Z / CC / SC" />
            </el-form-item>
            <el-form-item label="控制方法">
              <el-input v-model="stepForm.controlMethod" />
            </el-form-item>
            <el-divider content-position="left">过程说明</el-divider>
            <el-form-item label="输入">
              <el-input v-model="stepForm.inputDesc" type="textarea" :rows="2" />
            </el-form-item>
            <el-form-item label="输出">
              <el-input v-model="stepForm.outputDesc" type="textarea" :rows="2" />
            </el-form-item>
            <el-form-item label="关键特性">
              <el-input v-model="stepForm.keyChar" placeholder="兼容旧数据；建议优先填写产品/过程特性" />
            </el-form-item>
            <el-form-item label="备注">
              <el-input v-model="stepForm.remark" type="textarea" :rows="2" />
            </el-form-item>
          </el-form>
          <div class="side-actions">
            <el-button v-if="!readonly" type="primary" size="small" @click="saveStep">保存</el-button>
            <el-button v-if="!readonly" type="danger" size="small" plain @click="removeStep">删除工序</el-button>
          </div>
        </div>

        <div v-else-if="selectedLink" class="card side-card">
          <div class="side-title">连线</div>
          <p class="muted">
            {{ steps.find((s) => s.id === selectedLink!.sourceStepId)?.name }} →
            {{ steps.find((s) => s.id === selectedLink!.targetStepId)?.name }}
          </p>
          <el-button v-if="!readonly" type="danger" size="small" plain @click="deleteLink(selectedLink.id)">
            删除连线
          </el-button>
        </div>

        <div v-else class="card side-card">
          <div class="side-title">操作说明</div>
          <ol class="tips">
            <li>点上方「加工 / 检验 / 搬运 / 暂存」新增工序。</li>
            <li>节点可以直接拖动摆位，松手即保存坐标。</li>
            <li>「自动排列」按连线关系和当前画布范围回形重排，排完仍可手调。</li>
            <li>连线：点「连线」→ 源工序 → 目标工序。</li>
            <li>选中连线按 Delete 键删除。</li>
            <li>发布后流程图锁定，下游 PFMEA 与 CP 以发布版为准。</li>
          </ol>
        </div>
      </div>
    </div>

    <div v-if="showList" class="card" style="margin-top: 16px">
      <div class="side-title">工序清单（{{ steps.length }} 道）</div>
      <el-table :data="steps" border size="small" @row-click="onSelectStep">
        <el-table-column prop="stepNo" label="工序号" width="90" />
        <el-table-column prop="name" label="工序名称" min-width="140" />
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="TYPE_TAG[row.stepType]">{{ row.stepType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="materialName" label="原材料" min-width="120" show-overflow-tooltip />
        <el-table-column prop="equipment" label="生产设备" min-width="140" show-overflow-tooltip />
        <el-table-column prop="measurementEquipment" label="测量设备" min-width="150" show-overflow-tooltip />
        <el-table-column prop="productChar" label="产品特性" min-width="130" show-overflow-tooltip />
        <el-table-column prop="processChar" label="过程特性" min-width="130" show-overflow-tooltip />
        <el-table-column prop="specialSymbol" label="特殊特性" width="90" />
        <el-table-column prop="controlMethod" label="控制方法" min-width="160" />
        <el-table-column prop="status" label="状态" width="80" />
      </el-table>
    </div>

    <!-- AI 识别结果：确认后才导入 -->
    <el-dialog v-model="aiDialog" title="AI 识别的工序（可修改后导入）" width="820px" top="6vh">
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 10px"
                :title="`识别模型：${aiModel || '—'}；共 ${aiResult.steps.length} 道工序、${aiResult.links.length} 条连线。导入后仍可在画布上拖动、改名、增删。`" />
      <el-alert v-for="(warning, index) in aiWarnings" :key="index" type="warning" :closable="false"
                :title="warning" style="margin-bottom: 6px" />
      <el-table :data="aiResult.steps" border size="small" max-height="420">
        <el-table-column label="#" width="50">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column label="工序名称" min-width="220">
          <template #default="{ row }">
            <el-input v-model="row.name" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="类型" width="120">
          <template #default="{ row }">
            <el-select v-model="row.stepType" size="small" style="width: 100%">
              <el-option v-for="option in STEP_OPTIONS" :key="option" :label="option" :value="option" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="图中位置" width="110">
          <template #default="{ row }">
            <span v-if="row.x != null" class="muted">{{ row.x }}%, {{ row.y }}%</span>
            <span v-else class="muted">未标注</span>
          </template>
        </el-table-column>
        <el-table-column label="下游" min-width="120">
          <template #default="{ $index }">
            <span class="muted">
              {{ aiResult.links.filter(([source]) => source === $index)
                .map(([, target]) => aiResult.steps[target]?.name ?? target).join('、') || '—' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="" width="70">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" @click="removeAiStep($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="keep-image">
        <el-switch v-model="aiKeepImage" size="small" />
        <span>导入后保留为底图（用于描点建工序）</span>
        <span class="muted">关闭时导入完成后自动废弃识别用图</span>
      </div>
      <template #footer>
        <el-button @click="aiDialog = false">取消</el-button>
        <el-button type="primary" :loading="aiBusy" @click="importAiSteps">
          导入到画布（{{ aiResult.steps.filter((step) => step.name.trim()).length }} 道）
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="createFlowVisible" title="新建流程图" width="480px">
      <el-form label-width="96px">
        <el-form-item label="名称" required>
          <el-input v-model="newFlow.name" />
        </el-form-item>
        <div class="card-hint" style="margin: -8px 0 12px 96px">
          名称会自动带当前产品前缀；不同版本在版本号中区分。
        </div>
        <el-form-item label="编号">
          <el-input v-model="newFlow.code" placeholder="留空自动生成" />
        </el-form-item>
        <el-form-item label="模式">
          <el-radio-group v-model="mode">
            <el-radio value="INITIAL">初始流程图</el-radio>
            <el-radio value="PROCESS">过程流程图</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="newFlow.description" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createFlowVisible = false">取消</el-button>
        <el-button type="primary" @click="submitCreateFlow">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.workspace {
  display: flex;
  gap: var(--apqp-space-3);
  align-items: flex-start;
}

.workspace > :first-child {
  flex: 1;
  min-width: 0;
}

.side {
  width: clamp(400px, 24vw, 480px);
  flex: 0 0 clamp(400px, 24vw, 480px);
}

/* 窄屏（如 1024 宽）时属性面板下移，避免画布被压缩到不可用 */
@media (max-width: 1400px) {
  .workspace {
    flex-direction: column;
  }

  .side {
    width: 100%;
    flex: 1 1 auto;
  }
}

.side-card {
  padding: 12px;
}

.side-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  font-size: 13px;
  font-weight: 600;
}

.side-actions {
  display: flex;
  gap: 8px;
  margin-top: 4px;
}

.tips {
  margin: 0;
  padding-left: 18px;
  font-size: 13px;
  line-height: 1.9;
  color: var(--apqp-text-secondary);
}

.keep-image {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 12px;
  font-size: 13px;
}

/* 拖入截图的落区：只加一圈高亮，不改变画布布局 */
.canvas-drop {
  min-width: 0;
  border-radius: var(--apqp-radius);
  transition: box-shadow 0.15s ease;

  &.is-dragging {
    box-shadow: inset 0 0 0 2px var(--apqp-primary);
  }
}
</style>
