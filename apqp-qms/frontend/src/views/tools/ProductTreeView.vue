<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  productApi,
  type ProductNode,
  type ProductNodeType,
  type ProductStructureNodePayload,
} from '@/api/product'
import { aiApi, type AiStructureNode } from '@/api/quality'
import { compressImage } from '@/utils/image'
import { useImagePaste } from '@/composables/useImagePaste'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'
import type { UiTagType } from '@/types/ui'

/**
 * 产品结构树：左侧树 + 右侧节点详情卡片。
 *
 * 原来只有一棵树，节点信息挤在行内小字里，右侧整片留白；
 * 现在把「定位」（左）和「查看/编辑」（右）分开，树只负责导航。
 */
const projectStore = useProjectStore()
const userStore = useUserStore()
/** 结构树写操作在后端要求 bom.edit；无权限时只保留浏览 */
const canEdit = computed(() => userStore.hasPermission('bom.edit'))

const tree = ref<ProductNode[]>([])
const loading = ref(false)
/** 首次加载完成后才响应顶栏项目切换 */
const ready = ref(false)
const keyword = ref('')
const treeRef = ref()
const selectedId = ref<string | null>(null)
const structureImage = ref<string | null>(null)
const imageLoading = ref(false)
const aiConfigured = ref(false)
const aiBusy = ref(false)
const aiDialog = ref(false)
const aiModel = ref('')
const aiWarnings = ref<string[]>([])
const aiNodes = ref<AiStructureNode[]>([])

const NODE_TYPES: ProductNodeType[] = ['系统', '子系统', '零件', '特性']
const TYPE_TAG: Record<ProductNodeType, UiTagType> = {
  系统: 'danger',
  子系统: 'warning',
  零件: 'primary',
  特性: 'success',
}

const TYPE_HINT: Record<ProductNodeType, string> = {
  系统: '整机 / 总成，结构树的根',
  子系统: '总成下的功能模块',
  零件: '可采购或自制的最小单元',
  特性: '需要控制的尺寸、性能或材料特性',
}

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const form = reactive({
  parentId: null as string | null,
  nodeType: '零件' as ProductNodeType,
  code: '',
  name: '',
  spec: '',
  material: '',
  qty: null as number | null,
  isSpecial: 0,
  specialSymbol: '',
  remark: '',
})

const flat = computed(() => {
  const result: ProductNode[] = []
  const walk = (nodes: ProductNode[]) => {
    nodes.forEach((node) => {
      result.push(node)
      walk(node.children)
    })
  }
  walk(tree.value)
  return result
})

const stats = computed(() => ({
  total: flat.value.length,
  special: flat.value.filter((node) => node.isSpecial === 1).length,
  parts: flat.value.filter((node) => node.nodeType === '零件').length,
}))

const selected = computed(() => flat.value.find((node) => node.id === selectedId.value) ?? null)

const selectedChildren = computed(() => selected.value?.children ?? [])

const selectedPath = computed(() => {
  const path: ProductNode[] = []
  const find = (nodes: ProductNode[], target: string, trail: ProductNode[]): boolean => {
    for (const node of nodes) {
      const next = [...trail, node]
      if (node.id === target) {
        path.push(...next)
        return true
      }
      if (find(node.children ?? [], target, next)) {
        return true
      }
    }
    return false
  }
  find(tree.value, selectedId.value ?? '', [])
  return path
})

async function load() {
  if (!projectStore.currentId) {
    return
  }
  loading.value = true
  try {
    tree.value = await productApi.tree(projectStore.currentId)
    if (selectedId.value && !flat.value.some((node) => node.id === selectedId.value)) {
      selectedId.value = null
    }
    if (!selectedId.value && tree.value.length) {
      selectedId.value = tree.value[0].id
    }
  } finally {
    loading.value = false
  }
}

async function loadStructureImage() {
  if (!projectStore.currentId) {
    structureImage.value = null
    return
  }
  const image = await productApi.image(projectStore.currentId)
  structureImage.value = image?.imageData ?? null
}

async function loadAiStatus() {
  try {
    aiConfigured.value = (await aiApi.status()).configured
  } catch {
    aiConfigured.value = false
  }
}

async function applyStructureImage(file: File) {
  if (!canEdit.value || !projectStore.currentId) return
  imageLoading.value = true
  try {
    const payload = await compressImage(file)
    await productApi.saveImage(projectStore.currentId, {
      imageData: payload.dataUrl,
      width: payload.width,
      height: payload.height,
    })
    structureImage.value = payload.dataUrl
    ElMessage.success(`产品结构图已保存（${payload.width}×${payload.height}）`)
  } catch (error) {
    ElMessage.error((error as Error).message || '产品结构图保存失败')
  } finally {
    imageLoading.value = false
  }
}

const { isDragging, onDragEnter, onDragOver, onDragLeave, onDrop } = useImagePaste({
  enabled: () => canEdit.value && !!projectStore.currentId && !imageLoading.value,
  onImage: (file) => applyStructureImage(file),
  onReject: (message) => ElMessage.warning(message),
  rejectMessage: '请粘贴或拖入图片（png / jpg）',
})

async function clearStructureImage() {
  if (!canEdit.value || !projectStore.currentId) return
  await ElMessageBox.confirm('清除已保存的产品结构图？已识别并保存的结构树不会删除。', '提示', {
    type: 'warning',
  })
  await productApi.clearImage(projectStore.currentId)
  structureImage.value = null
  ElMessage.success('产品结构图已清除')
}

async function recognizeStructure() {
  if (!canEdit.value || !projectStore.currentId || !structureImage.value) return
  aiBusy.value = true
  try {
    const result = await aiApi.recognizeProductStructure(projectStore.currentId)
    aiNodes.value = result.nodes.map((node) => ({ ...node }))
    aiWarnings.value = result.warnings ?? []
    aiModel.value = result.model
    aiDialog.value = true
  } catch (error) {
    ElMessage.error((error as Error).message || '识别失败')
  } finally {
    aiBusy.value = false
  }
}

const aiParentOptions = computed(() => aiNodes.value.map((node, index) => ({
  index,
  label: `第 ${index + 1} 项 ${node.name}`,
})))

function addAiNode() {
  aiNodes.value.push({
    name: '',
    nodeType: '零件',
    parentIndex: aiNodes.value.length ? 0 : null,
    posX: null,
    posY: null,
  })
}

function removeAiNode(index: number) {
  aiNodes.value.splice(index, 1)
  aiNodes.value.forEach((node) => {
    if (node.parentIndex === index) node.parentIndex = null
    else if (node.parentIndex != null && node.parentIndex > index) node.parentIndex -= 1
  })
}

async function confirmAiNodes() {
  if (!projectStore.currentId) return
  if (tree.value.length) {
    try {
      await ElMessageBox.confirm(
        '确认后用 AI 结果替换现有产品结构树。若现有节点已被 DFMEA 引用，系统会拒绝替换。',
        '替换现有产品结构', { type: 'warning' },
      )
    } catch {
      return
    }
  }
  const remap = new Map<number, number>()
  let next = 0
  aiNodes.value.forEach((node, index) => {
    if (node.name.trim()) remap.set(index, next++)
  })
  const nodes: ProductStructureNodePayload[] = aiNodes.value
    .filter((node) => node.name.trim())
    .map((node) => ({
      name: node.name.trim(),
      nodeType: node.nodeType as ProductNodeType,
      parentIndex: node.parentIndex == null ? null : remap.get(node.parentIndex) ?? null,
    }))
  if (!nodes.length || nodes.filter((node) => node.parentIndex == null).length !== 1) {
    ElMessage.warning('产品结构树必须保留且只能有一个根节点')
    return
  }
  aiBusy.value = true
  try {
    const result = await productApi.createBulk(projectStore.currentId, nodes, tree.value.length > 0)
    aiDialog.value = false
    ElMessage.success(`已创建 ${result.created} 个产品结构节点`
      + (result.skipped ? `，跳过 ${result.skipped}` : ''))
    await load()
  } catch (error) {
    ElMessage.error((error as Error).message || '创建产品结构树失败')
  } finally {
    aiBusy.value = false
  }
}

function filterNode(value: string, data: ProductNode) {
  if (!value) {
    return true
  }
  const needle = value.toLowerCase()
  return [data.name, data.code, data.spec, data.material]
    .filter(Boolean)
    .some((field) => String(field).toLowerCase().includes(needle))
}

function onNodeClick(node: ProductNode) {
  selectedId.value = node.id
}

function openCreate(parent?: ProductNode) {
  if (!canEdit.value) return
  editingId.value = null
  Object.assign(form, {
    parentId: parent?.id ?? null,
    nodeType: parent ? nextType(parent.nodeType) : '系统',
    code: '',
    name: '',
    spec: '',
    material: '',
    qty: null,
    isSpecial: 0,
    specialSymbol: '',
    remark: '',
  })
  dialogVisible.value = true
}

function openEdit(node: ProductNode) {
  if (!canEdit.value) return
  editingId.value = node.id
  Object.assign(form, {
    parentId: node.parentId,
    nodeType: node.nodeType,
    code: node.code ?? '',
    name: node.name,
    spec: node.spec ?? '',
    material: node.material ?? '',
    qty: node.qty == null || node.qty === undefined ? null : Number(node.qty),
    isSpecial: node.isSpecial ?? 0,
    specialSymbol: node.specialSymbol ?? '',
    remark: node.remark ?? '',
  })
  dialogVisible.value = true
}

function nextType(parentType: ProductNodeType): ProductNodeType {
  if (parentType === '系统') {
    return '子系统'
  }
  if (parentType === '子系统') {
    return '零件'
  }
  return '特性'
}

async function submit() {
  if (!canEdit.value || !projectStore.currentId) {
    ElMessage.warning('请先选择项目')
    return
  }
  if (!form.name.trim()) {
    ElMessage.warning('名称不能为空')
    return
  }
  const payload = {
    projectId: projectStore.currentId,
    parentId: form.parentId,
    nodeType: form.nodeType,
    code: form.code || undefined,
    name: form.name.trim(),
    spec: form.spec || undefined,
    material: form.material || undefined,
    qty: form.qty,
    isSpecial: form.isSpecial,
    specialSymbol: form.specialSymbol || undefined,
    remark: form.remark || undefined,
  }
  if (editingId.value == null) {
    const id = await productApi.create(payload)
    selectedId.value = id
  } else {
    await productApi.update(editingId.value, payload)
    selectedId.value = editingId.value
  }
  dialogVisible.value = false
  ElMessage.success('已保存')
  await load()
}

async function remove(node: ProductNode) {
  if (!canEdit.value) return
  await ElMessageBox.confirm(`确定删除「${node.name}」？其下级节点会一并删除。`, '提示', { type: 'warning' })
  await productApi.remove(node.id)
  if (selectedId.value === node.id) {
    selectedId.value = null
  }
  ElMessage.success('已删除')
  await load()
}

watch(keyword, (value) => {
  treeRef.value?.filter(value)
})

onMounted(async () => {
  if (!projectStore.projects.length) {
    await projectStore.load()
  }
  await load()
  await loadStructureImage()
  await loadAiStatus()
  ready.value = true
})

/** 顶栏切换项目后重新加载 */
watch(() => projectStore.currentId, (id) => {
  if (ready.value && id) {
    selectedId.value = null
    void load()
    void loadStructureImage()
  }
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">产品结构树</h1>
        <p class="page-desc">
          系统 / 子系统 / 零件 / 特性的统一层级结构；AI 识别确认后落库，DFMEA 直接引用这里的产品结构。
        </p>
      </div>
      <div class="page-actions">
        <el-button v-if="canEdit && structureImage" type="primary" plain
                   :loading="aiBusy" :disabled="!aiConfigured"
                   @click="recognizeStructure">
          AI 识别产品结构树
        </el-button>
        <el-button v-if="canEdit && structureImage" @click="clearStructureImage">清除图</el-button>
        <el-button v-if="canEdit" type="primary" @click="openCreate()" :disabled="tree.length > 0">
          新建根节点（系统）
        </el-button>
      </div>
    </div>

    <div class="toolbar">
      <el-input v-model="keyword" placeholder="搜索名称 / 编号 / 规格" clearable class="toolbar-select" />
      <span class="toolbar-spacer" />
      <el-tag type="info" effect="plain">节点 {{ stats.total }}</el-tag>
      <el-tag type="primary" effect="plain">零件 {{ stats.parts }}</el-tag>
      <el-tag type="warning" effect="plain">特殊特性 {{ stats.special }}</el-tag>
    </div>

    <div class="card source-card">
      <div class="card-head">
        <span class="card-title">产品结构图</span>
        <span class="card-hint">
          {{ canEdit ? '复制产品装配图、结构图或截面图，在本页按 Ctrl+V 直接粘贴；确认后的节点进入下方产品树' : '只读查看产品结构图' }}
        </span>
      </div>
      <div
        v-loading="imageLoading"
        class="source-preview"
        :class="{ 'is-dragging': isDragging }"
        @dragenter="onDragEnter"
        @dragover="onDragOver"
        @dragleave="onDragLeave"
        @drop="onDrop"
      >
        <img v-if="structureImage" :src="structureImage" alt="产品结构图" />
        <el-empty
          v-else
          :description="canEdit ? '复制结构图后按 Ctrl+V 直接粘贴' : '暂无产品结构图'"
          :image-size="56"
        />
        <div v-if="isDragging" class="paste-overlay">松开鼠标保存产品结构图</div>
      </div>
      <div class="source-tip">
        <span v-if="!aiConfigured" class="muted">AI 未配置，请管理员到「系统管理 → AI 配置」设置</span>
        <span v-else-if="tree.length" class="muted">已有产品结构树；AI 确认时会询问是否替换，DFMEA 已引用的树不可直接替换</span>
        <span v-else class="muted">AI 只生成待确认草稿，不会直接覆盖现有数据</span>
      </div>
    </div>

    <div class="workspace" v-loading="loading">
      <!-- 左：树 -->
      <div class="card tree-pane">
        <div class="card-head">
          <span class="card-title">结构树</span>
        </div>
        <el-tree
          ref="treeRef"
          :data="tree"
          node-key="id"
          :props="{ label: 'name', children: 'children' }"
          :filter-node-method="filterNode"
          default-expand-all
          :expand-on-click-node="false"
          highlight-current
          :current-node-key="selectedId ?? undefined"
          empty-text="该项目还没有产品结构树"
          @node-click="onNodeClick"
        >
          <template #default="{ data }">
            <div class="node-row">
              <el-tag size="small" :type="TYPE_TAG[data.nodeType as ProductNodeType]" effect="plain">
                {{ data.nodeType }}
              </el-tag>
              <span class="node-name">{{ data.name }}</span>
              <el-tag v-if="data.isSpecial === 1" size="small" type="danger" effect="dark">
                {{ data.specialSymbol || '特殊' }}
              </el-tag>
              <span v-if="data.qty != null && data.qty !== undefined" class="node-meta">×{{ data.qty }}</span>
            </div>
          </template>
        </el-tree>
      </div>

      <!-- 右：详情 -->
      <div class="card detail-pane">
        <template v-if="selected">
          <div class="detail-head">
            <div>
              <div class="detail-title">
                <el-tag :type="TYPE_TAG[selected.nodeType]" effect="dark" size="small">
                  {{ selected.nodeType }}
                </el-tag>
                <span>{{ selected.name }}</span>
              </div>
              <div class="path muted">
                {{ selectedPath.map((item) => item.name).join(' / ') }}
              </div>
            </div>
            <div v-if="canEdit" class="detail-actions">
              <el-button size="small" @click="openCreate(selected)">新增下级</el-button>
              <el-button size="small" type="primary" @click="openEdit(selected)">编辑</el-button>
              <el-button size="small" type="danger" plain @click="remove(selected)">删除</el-button>
            </div>
          </div>

          <el-descriptions :column="2" border size="small" class="detail-grid">
            <el-descriptions-item label="编号">{{ selected.code || '—' }}</el-descriptions-item>
            <el-descriptions-item label="数量">
              {{ selected.qty ?? '—' }}
            </el-descriptions-item>
            <el-descriptions-item label="规格">{{ selected.spec || '—' }}</el-descriptions-item>
            <el-descriptions-item label="材料">{{ selected.material || '—' }}</el-descriptions-item>
            <el-descriptions-item label="特殊特性">
              <el-tag v-if="selected.isSpecial === 1" type="danger" size="small">
                {{ selected.specialSymbol || '特殊特性' }}
              </el-tag>
              <span v-else class="muted">否</span>
            </el-descriptions-item>
            <el-descriptions-item label="节点类型说明">
              {{ TYPE_HINT[selected.nodeType] }}
            </el-descriptions-item>
            <el-descriptions-item label="备注" :span="2">{{ selected.remark || '—' }}</el-descriptions-item>
          </el-descriptions>

          <div class="sub-title">下级节点（{{ selectedChildren.length }}）</div>
          <el-table :data="selectedChildren" size="small" border empty-text="没有下级节点">
            <el-table-column label="类型" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="TYPE_TAG[row.nodeType as ProductNodeType]" effect="plain">
                  {{ row.nodeType }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="name" label="名称" min-width="160" />
            <el-table-column prop="code" label="编号" width="120" />
            <el-table-column prop="spec" label="规格" min-width="140" show-overflow-tooltip />
            <el-table-column label="特殊" width="80" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.isSpecial === 1" type="danger" size="small">{{ row.specialSymbol || '是' }}</el-tag>
                <span v-else class="muted">—</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="100">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="onNodeClick(row)">查看</el-button>
              </template>
            </el-table-column>
          </el-table>
        </template>
        <el-empty v-else description="从左侧选择一个节点查看详情" />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId == null ? '新增结构节点' : '编辑结构节点'" width="560px">
      <el-form label-width="96px">
        <el-form-item label="上级节点">
          <el-tree-select v-model="form.parentId" :data="tree" check-strictly clearable
                          :props="{ label: 'name', value: 'id', children: 'children' }"
                          style="width: 100%" />
        </el-form-item>
        <el-form-item label="节点类型" required>
          <el-radio-group v-model="form.nodeType">
            <el-radio v-for="type in NODE_TYPES" :key="type" :value="type">{{ type }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.name" />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="编号">
              <el-input v-model="form.code" placeholder="如 PT-FILM" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="数量">
              <el-input-number v-model="form.qty" :min="0" :precision="2" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="规格">
          <el-input v-model="form.spec" />
        </el-form-item>
        <el-form-item label="材料">
          <el-input v-model="form.material" />
        </el-form-item>
        <el-form-item label="特殊特性">
          <el-switch v-model="form.isSpecial" :active-value="1" :inactive-value="0" />
          <el-input v-model="form.specialSymbol" placeholder="符号，如 CC / SC" style="width: 160px; margin-left: 12px"
                    :disabled="form.isSpecial !== 1" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="aiDialog" title="AI 识别的产品结构树（确认后写入）" width="900px" top="6vh">
      <el-alert type="info" :closable="false" show-icon style="margin-bottom: 10px"
                :title="`识别模型：${aiModel || '—'}；共 ${aiNodes.length} 个节点。名称、类型、上级都可以修改，确认前不会写入。`" />
      <el-alert v-for="(warning, index) in aiWarnings" :key="index" type="warning" :closable="false"
                :title="warning" style="margin-bottom: 6px" />
      <el-table :data="aiNodes" border size="small" max-height="440">
        <el-table-column label="#" width="50">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column label="名称" min-width="220">
          <template #default="{ row }">
            <el-input v-model="row.name" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="类型" width="130">
          <template #default="{ row }">
            <el-select v-model="row.nodeType" size="small" style="width: 100%">
              <el-option v-for="option in NODE_TYPES" :key="option" :label="option" :value="option" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="上级节点" width="220">
          <template #default="{ row, $index }">
            <el-select v-model="row.parentIndex" size="small" clearable placeholder="根节点" style="width: 100%">
              <el-option v-for="option in aiParentOptions.filter((item) => item.index !== $index)"
                         :key="option.index" :label="option.label" :value="option.index" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="" width="70">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" @click="removeAiNode($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-button size="small" style="margin-top: 10px" @click="addAiNode">＋ 补一行</el-button>
      <template #footer>
        <el-button @click="aiDialog = false">取消</el-button>
        <el-button type="primary" :loading="aiBusy" @click="confirmAiNodes">
          确认并创建产品树（{{ aiNodes.filter((node) => node.name.trim()).length }} 个节点）
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.source-card {
  margin-bottom: 16px;
}

.source-preview {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 180px;
  max-height: 320px;
  overflow: auto;
  padding: 12px;
  border: 1px dashed var(--apqp-border-strong);
  border-radius: var(--apqp-radius);
  background: var(--apqp-bg-subtle);
  transition: border-color 0.15s, background 0.15s;
}

.source-preview.is-dragging {
  border-color: var(--apqp-primary);
  background: var(--apqp-primary-soft);
}

.source-preview img {
  display: block;
  max-width: 100%;
  max-height: 290px;
  object-fit: contain;
}

.paste-overlay {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  color: var(--apqp-primary);
  font-weight: 600;
  background: rgba(239, 244, 255, 0.9);
}

.source-tip {
  margin-top: 8px;
  font-size: 12px;
}

.workspace {
  display: grid;
  /* 左树固定宽、右详情自适应；两栏都撑满，右侧不再留白 */
  grid-template-columns: 380px minmax(0, 1fr);
  gap: 16px;
  align-items: stretch;
}

@media (max-width: 1100px) {
  .workspace {
    grid-template-columns: minmax(0, 1fr);
  }
}

.tree-pane {
  max-height: calc(100vh - 200px);
  overflow: auto;
}

.node-row {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  padding: 2px 0;
}

.node-name {
  font-size: 13px;
  font-weight: 500;
}

.node-meta {
  font-size: 12px;
  color: var(--apqp-text-muted);
}

.workspace > .detail-pane {
  min-height: 420px;
  min-width: 0;
  margin-top: 0;
}

.detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.detail-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
}

.path {
  margin-top: 4px;
  font-size: 12px;
}

.detail-actions {
  display: flex;
  gap: 8px;
}

.detail-grid {
  margin-bottom: 16px;
}

.sub-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--apqp-text-muted);
  margin: 4px 0 8px;
}
</style>
