<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  baseDataApi,
  type BaseDataItem,
  type BaseDataType,
  type BaseDataPayload,
} from '@/api/baseData'
import {
  fmeaApi,
  type FmeaCharacteristicLibraryItem,
  type FmeaCharacteristicLibraryPayload,
} from '@/api/quality'
import { useUserStore } from '@/stores/user'
import { formatTime } from '@/utils/format'

type ModuleKey = 'master' | 'knowledge' | 'dictionary' | 'tags'
type ViewDataType = BaseDataType | 'CHARACTERISTIC'

interface TableRow extends Omit<BaseDataItem, 'dataType'> {
  dataType: ViewDataType
  characteristic?: FmeaCharacteristicLibraryItem
}

interface LibraryCategory {
  key: string
  label: string
}

interface Column {
  prop: string
  label: string
  width?: number
  minWidth?: number
  kind?: 'text' | 'color' | 'scope'
}

const MODULE_META: Record<ModuleKey, {
  title: string
  description: string
  categories: LibraryCategory[]
}> = {
  master: {
    title: '主数据',
    description: '维护公司级产品、标准工序和工作要素，作为流程图与 FMEA 编制的统一数据源。',
    categories: [
      { key: 'PRODUCT', label: '产品库' },
      { key: 'PROCESS_STEP', label: '工序库' },
      { key: 'WORK_ELEMENT', label: '要素库' },
    ],
  },
  knowledge: {
    title: '知识库',
    description: '沉淀可复用的功能、特性、失效和措施；特性库直接供 FMEA《添加-特性》弹窗检索。',
    categories: [
      { key: 'FUNCTION', label: '功能库' },
      { key: 'CHARACTERISTIC', label: '特性库' },
      { key: 'FAILURE', label: '失效库' },
      { key: 'MEASURE', label: '措施库' },
    ],
  },
  dictionary: {
    title: '字典库',
    description: '维护分类枚举。带锁系统分类不可改名或删除，但可以在分类下补充字典项。',
    categories: [],
  },
  tags: {
    title: '标签库',
    description: '维护产品、措施、客户、平台等标签及显示颜色，便于知识条目分类检索。',
    categories: [],
  },
}

const route = useRoute()
const userStore = useUserStore()
const canEdit = computed(() => userStore.hasPermission('dict.edit'))

const moduleKey = computed<ModuleKey>(() => {
  if (route.path.includes('/knowledge')) return 'knowledge'
  if (route.path.includes('/dictionary')) return 'dictionary'
  if (route.path.includes('/tags')) return 'tags'
  return 'master'
})
const meta = computed(() => MODULE_META[moduleKey.value])
const isDictionary = computed(() => moduleKey.value === 'dictionary')
const isTags = computed(() => moduleKey.value === 'tags')
const isCharacteristic = computed(() => moduleKey.value === 'knowledge' && activeLibraryKey.value === 'CHARACTERISTIC')

const activeLibraryKey = ref('PRODUCT')
const activeCategoryId = ref<string | null>(null)
const categories = ref<BaseDataItem[]>([])
const rows = ref<TableRow[]>([])
const selectedRows = ref<TableRow[]>([])
const keyword = ref('')
const page = ref(1)
const pageSize = ref(20)
const total = ref(0)
const loading = ref(false)
const categoryLoading = ref(false)
const characteristicScope = ref<'PRODUCT' | 'PROCESS'>('PRODUCT')
const characteristicCategory = ref('')
const formOptions = ref<Record<string, string[]>>({})

const leftCategories = computed<LibraryCategory[]>(() => {
  if (isDictionary.value || isTags.value) {
    return categories.value.map((item) => ({ key: item.id, label: item.name }))
  }
  return meta.value.categories
})

const activeLibraryLabel = computed(() =>
  leftCategories.value.find((item) => item.key === librarySelectionKey.value)?.label ?? '')
const librarySelectionKey = computed(() =>
  isDictionary.value || isTags.value ? activeCategoryId.value ?? '' : activeLibraryKey.value)
const categoryDataType = computed<BaseDataType>(() =>
  isDictionary.value ? 'DICT_CATEGORY' : 'TAG_CATEGORY')
const itemDataType = computed<BaseDataType>(() =>
  isDictionary.value ? 'DICT_ITEM' : 'TAG_ITEM')
const currentDataType = computed<BaseDataType | null>(() => {
  if (isDictionary.value || isTags.value) return itemDataType.value
  if (isCharacteristic.value) return null
  return activeLibraryKey.value as BaseDataType
})

const codeLabel = computed(() => ({
  PRODUCT: '产品编号',
  PROCESS_STEP: '工序编号',
  FUNCTION: '功能编号',
  FAILURE: '失效编号',
  MEASURE: '措施编号',
}[activeLibraryKey.value] ?? '编号'))
const nameLabel = computed(() => {
  if (isDictionary.value) return '字典名称'
  if (isTags.value) return '标签名称'
  return {
    PRODUCT: '产品名称',
    PROCESS_STEP: '工序名称',
    WORK_ELEMENT: '要素名称',
    FUNCTION: '功能描述',
    FAILURE: '失效描述',
    MEASURE: '措施描述',
  }[activeLibraryKey.value] ?? '名称'
})
const descriptionLabel = computed(() => {
  if (isDictionary.value || isTags.value) return '补充描述'
  return {
    PRODUCT: '产品说明',
    PROCESS_STEP: '默认描述',
    WORK_ELEMENT: '补充说明',
    FUNCTION: '功能说明',
    FAILURE: '参考 S/O 提示',
    MEASURE: '措施说明',
  }[activeLibraryKey.value] ?? '补充描述'
})
const showCode = computed(() =>
  ['PRODUCT', 'PROCESS_STEP', 'FUNCTION', 'FAILURE', 'MEASURE'].includes(activeLibraryKey.value)
  && !isDictionary.value && !isTags.value)
const longName = computed(() =>
  ['FUNCTION', 'FAILURE', 'MEASURE'].includes(activeLibraryKey.value)
  || isDictionary.value || isTags.value)

const columns = computed<Column[]>(() => {
  if (isCharacteristic.value) {
    return [
      { prop: 'code', label: '特性编号', width: 120 },
      { prop: 'name', label: '特性描述', minWidth: 240 },
      { prop: 'subCategory', label: '特性类别', width: 110, kind: 'scope' },
      { prop: 'category', label: '特性分类', width: 120 },
      { prop: 'description', label: '技术要求 / 公差', minWidth: 220 },
      { prop: 'tags', label: '特殊符号', width: 100 },
    ]
  }
  const common: Column[] = []
  if (showCode.value) common.push({ prop: 'code', label: codeLabel.value, width: 122 })
  common.push({ prop: 'name', label: nameLabel.value, minWidth: 190 })
  if (isDictionary.value || isTags.value) {
    if (isTags.value) common.push({ prop: 'color', label: '颜色', width: 100, kind: 'color' })
    common.push({ prop: 'description', label: '补充描述', minWidth: 190 })
    common.push({ prop: 'sortOrder', label: '排序', width: 76 })
    return common
  }
  if (['PROCESS_STEP', 'WORK_ELEMENT'].includes(activeLibraryKey.value)) {
    common.push({
      prop: 'subCategory',
      label: activeLibraryKey.value === 'PROCESS_STEP' ? '工序类型' : '要素分类',
      width: 110,
    })
  }
  if (['FUNCTION', 'FAILURE', 'MEASURE'].includes(activeLibraryKey.value)) {
    common.push({
      prop: 'subCategory',
      label: activeLibraryKey.value === 'FUNCTION' ? '功能类别'
        : activeLibraryKey.value === 'FAILURE' ? '失效类别' : '措施类别',
      width: 110,
    })
    if (activeLibraryKey.value !== 'MEASURE') {
      common.push({
        prop: 'category',
        label: activeLibraryKey.value === 'FUNCTION' ? '功能分类' : '失效分类',
        width: 120,
      })
    }
  }
  if (activeLibraryKey.value !== 'PRODUCT') {
    common.push({ prop: 'description', label: descriptionLabel.value, minWidth: 200 })
  }
  if (['PRODUCT', 'FUNCTION'].includes(activeLibraryKey.value)) {
    common.push({ prop: 'tags', label: '标签', minWidth: 130 })
  }
  return common
})

function toCharacteristicRow(item: FmeaCharacteristicLibraryItem): TableRow {
  return {
    id: item.id,
    dataType: 'CHARACTERISTIC',
    parentId: null,
    code: item.code ?? null,
    name: item.description,
    description: item.technicalRequirement ?? null,
    category: item.category ?? null,
    subCategory: item.scopeType,
    tags: item.specialSymbol ?? null,
    color: null,
    sortOrder: 0,
    systemLocked: 0,
    enabled: item.enabled,
    createdBy: item.createdBy ?? null,
    createdAt: item.createdAt ?? null,
    updatedAt: item.updatedAt ?? null,
    characteristic: item,
  }
}

function cellText(row: TableRow, prop: string): string {
  if (prop === 'createdAt') return formatTime(row.createdAt) || '—'
  const value = (row as unknown as Record<string, unknown>)[prop]
  return value == null || value === undefined || value === '' ? '—' : String(value)
}

async function loadCategories() {
  if (!isDictionary.value && !isTags.value) {
    categories.value = []
    return
  }
  categoryLoading.value = true
  try {
    const result = await baseDataApi.list({
      dataType: categoryDataType.value,
      page: 1,
      size: 100,
    })
    categories.value = result.records
    if (!categories.value.some((item) => item.id === activeCategoryId.value)) {
      activeCategoryId.value = categories.value[0]?.id ?? null
    }
  } finally {
    categoryLoading.value = false
  }
}

async function loadRows() {
  loading.value = true
  selectedRows.value = []
  try {
    if (isCharacteristic.value) {
      const result = await fmeaApi.characteristicLibrary({
        scopeType: characteristicScope.value,
        category: characteristicCategory.value || undefined,
        keyword: keyword.value.trim() || undefined,
        page: page.value,
        size: pageSize.value,
        allSources: true,
      })
      rows.value = result.records.map(toCharacteristicRow)
      total.value = result.total
      return
    }
    if ((isDictionary.value || isTags.value) && !activeCategoryId.value) {
      rows.value = []
      total.value = 0
      return
    }
    if (!currentDataType.value) {
      rows.value = []
      total.value = 0
      return
    }
    const result = await baseDataApi.list({
      dataType: currentDataType.value,
      parentId: isDictionary.value || isTags.value ? activeCategoryId.value ?? undefined : undefined,
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: pageSize.value,
    })
    rows.value = result.records
    total.value = result.total
  } finally {
    loading.value = false
  }
}

const OPTION_CATEGORIES: Record<string, string[]> = {
  WORK_ELEMENT: ['要素分类'],
  FUNCTION: ['功能类别', '功能分类'],
  FAILURE: ['失效类别', '失效分类', '失效类型'],
  MEASURE: ['措施类别'],
  CHARACTERISTIC: ['特性类别'],
}

async function loadFormOptions() {
  const names = OPTION_CATEGORIES[activeLibraryKey.value] ?? []
  const entries = await Promise.all(names.map(async (name) => {
    try {
      const items = await baseDataApi.options(name)
      return [name, items.map((item) => item.name)] as const
    } catch {
      return [name, []] as const
    }
  }))
  formOptions.value = Object.fromEntries(entries)
}

function optionsWithFallback(category: string, fallback: string[]): string[] {
  const configured = formOptions.value[category] ?? []
  return configured.length ? configured : fallback
}

async function selectLibrary(key: string) {
  if (isDictionary.value || isTags.value) {
    if (activeCategoryId.value === key) return
    activeCategoryId.value = key
  } else {
    if (activeLibraryKey.value === key) return
    activeLibraryKey.value = key
  }
  page.value = 1
  keyword.value = ''
  characteristicCategory.value = ''
  await Promise.all([loadRows(), loadFormOptions()])
}

function search() {
  page.value = 1
  void loadRows()
}

function changeCharacteristicScope() {
  characteristicCategory.value = ''
  search()
}

const formVisible = ref(false)
const formSaving = ref(false)
const editingId = ref<string | null>(null)
const form = reactive({
  code: '',
  name: '',
  description: '',
  category: '',
  subCategory: '',
  tags: '',
  color: '#409EFF',
  sortOrder: 0,
})

const formTitle = computed(() => `${editingId.value ? '编辑' : '新增'}${activeLibraryLabel.value || '基础数据'}`)

function resetForm() {
  Object.assign(form, {
    code: '',
    name: '',
    description: '',
    category: '',
    subCategory: '',
    tags: '',
    color: isTags.value ? categories.value.find((item) => item.id === activeCategoryId.value)?.color ?? '#409EFF' : '#409EFF',
    sortOrder: 0,
  })
}

function openCreate() {
  if (!canEdit.value) return
  if ((isDictionary.value || isTags.value) && !activeCategoryId.value) {
    ElMessage.warning('请先新建或选择一个分类')
    return
  }
  editingId.value = null
  resetForm()
  formVisible.value = true
}

function openEdit(row: TableRow) {
  if (!canEdit.value) return
  if (row.characteristic) {
    openCharacteristicEdit(row.characteristic)
    return
  }
  editingId.value = row.id
  Object.assign(form, {
    code: row.code ?? '',
    name: row.name,
    description: row.description ?? '',
    category: row.category ?? '',
    subCategory: row.subCategory ?? '',
    tags: row.tags ?? '',
    color: row.color ?? '#409EFF',
    sortOrder: row.sortOrder ?? 0,
  })
  formVisible.value = true
}

async function submitForm() {
  if (!canEdit.value || !currentDataType.value) return
  if (!form.name.trim()) {
    ElMessage.warning(`${nameLabel.value}不能为空`)
    return
  }
  formSaving.value = true
  try {
    const payload: BaseDataPayload = {
      dataType: currentDataType.value,
      parentId: isDictionary.value || isTags.value ? activeCategoryId.value : null,
      code: form.code.trim() || undefined,
      name: form.name.trim(),
      description: form.description.trim() || undefined,
      category: form.category.trim() || undefined,
      subCategory: form.subCategory.trim() || undefined,
      tags: form.tags.trim() || undefined,
      color: isTags.value ? form.color : undefined,
      sortOrder: form.sortOrder,
    }
    if (editingId.value) {
      await baseDataApi.update(editingId.value, payload)
    } else {
      await baseDataApi.create(payload)
    }
    formVisible.value = false
    ElMessage.success('已保存')
    await loadRows()
  } finally {
    formSaving.value = false
  }
}

async function removeRow(row: TableRow) {
  if (!canEdit.value) return
  await ElMessageBox.confirm(`删除「${row.name}」？删除后保留逻辑删除记录。`, '删除确认', {
    type: 'warning',
  })
  if (row.characteristic) {
    await fmeaApi.deleteCharacteristicLibrary(row.id)
  } else {
    await baseDataApi.remove(row.id)
  }
  ElMessage.success('已删除')
  await loadRows()
}

async function batchRemoveSelected() {
  if (!canEdit.value || !selectedRows.value.length) return
  const selected = [...selectedRows.value]
  await ElMessageBox.confirm(
    `删除选中的 ${selected.length} 条${activeLibraryLabel.value || '基础数据'}？删除后保留逻辑删除记录。`,
    '批量删除',
    {
      type: 'warning',
    },
  )
  if (isCharacteristic.value) {
    await Promise.all(selected.map((row) => fmeaApi.deleteCharacteristicLibrary(row.id)))
  } else {
    await baseDataApi.batchRemove(selected.map((row) => row.id))
  }
  ElMessage.success('已批量删除')
  await loadRows()
}

const categoryDialog = ref(false)
const categorySaving = ref(false)
const editingCategoryId = ref<string | null>(null)
const categoryForm = reactive({
  name: '',
  description: '',
  color: '#409EFF',
  sortOrder: 0,
})

function openCategoryCreate() {
  if (!canEdit.value) return
  editingCategoryId.value = null
  Object.assign(categoryForm, { name: '', description: '', color: '#409EFF', sortOrder: 0 })
  categoryDialog.value = true
}

function openCategoryEdit(item: BaseDataItem) {
  if (!canEdit.value || item.systemLocked === 1) return
  editingCategoryId.value = item.id
  Object.assign(categoryForm, {
    name: item.name,
    description: item.description ?? '',
    color: item.color ?? '#409EFF',
    sortOrder: item.sortOrder ?? 0,
  })
  categoryDialog.value = true
}

async function submitCategory() {
  if (!canEdit.value || !categoryForm.name.trim()) {
    ElMessage.warning('分类名称不能为空')
    return
  }
  categorySaving.value = true
  try {
    const payload: BaseDataPayload = {
      dataType: categoryDataType.value,
      name: categoryForm.name.trim(),
      description: categoryForm.description.trim() || undefined,
      color: isTags.value ? categoryForm.color : undefined,
      sortOrder: categoryForm.sortOrder,
    }
    if (editingCategoryId.value) {
      await baseDataApi.update(editingCategoryId.value, payload)
    } else {
      const id = await baseDataApi.create(payload)
      activeCategoryId.value = id
    }
    categoryDialog.value = false
    ElMessage.success('分类已保存')
    await loadCategories()
    await loadRows()
  } finally {
    categorySaving.value = false
  }
}

async function removeCategory(item: BaseDataItem) {
  if (!canEdit.value || item.systemLocked === 1) return
  await ElMessageBox.confirm(`删除分类「${item.name}」？分类下必须没有条目。`, '删除确认', {
    type: 'warning',
  })
  await baseDataApi.remove(item.id)
  ElMessage.success('分类已删除')
  await loadCategories()
  await loadRows()
}

const characteristicDialog = ref(false)
const characteristicSaving = ref(false)
const editingCharacteristicId = ref<string | null>(null)
const characteristicForm = reactive({
  scopeType: 'PRODUCT' as 'PRODUCT' | 'PROCESS',
  code: '',
  description: '',
  category: '',
  technicalRequirement: '',
  specialSymbol: '',
})

function openCharacteristicCreate() {
  if (!canEdit.value) return
  editingCharacteristicId.value = null
  Object.assign(characteristicForm, {
    scopeType: characteristicScope.value,
    code: '',
    description: '',
    category: '',
    technicalRequirement: '',
    specialSymbol: '',
  })
  characteristicDialog.value = true
}

function openCharacteristicEdit(item: FmeaCharacteristicLibraryItem) {
  if (!canEdit.value) return
  editingCharacteristicId.value = item.id
  Object.assign(characteristicForm, {
    scopeType: item.scopeType,
    code: item.code ?? '',
    description: item.description,
    category: item.category ?? '',
    technicalRequirement: item.technicalRequirement ?? '',
    specialSymbol: item.specialSymbol ?? '',
  })
  characteristicDialog.value = true
}

async function submitCharacteristic() {
  if (!canEdit.value || !characteristicForm.description.trim()) {
    ElMessage.warning('特性描述不能为空')
    return
  }
  characteristicSaving.value = true
  try {
    const payload: FmeaCharacteristicLibraryPayload = {
      scopeType: characteristicForm.scopeType,
      code: characteristicForm.code.trim() || undefined,
      description: characteristicForm.description.trim(),
      category: characteristicForm.category.trim() || undefined,
      technicalRequirement: characteristicForm.technicalRequirement.trim() || undefined,
      specialSymbol: characteristicForm.specialSymbol.trim() || undefined,
    }
    if (editingCharacteristicId.value) {
      await fmeaApi.updateCharacteristicLibrary(editingCharacteristicId.value, payload)
    } else {
      await fmeaApi.createCharacteristicLibrary(null, payload)
    }
    characteristicDialog.value = false
    ElMessage.success('特性已保存')
    await loadRows()
  } finally {
    characteristicSaving.value = false
  }
}

function changePage(value: number) {
  page.value = value
  void loadRows()
}

async function initializeModule() {
  const first = meta.value.categories[0]
  activeLibraryKey.value = first?.key ?? 'PRODUCT'
  activeCategoryId.value = null
  categories.value = []
  rows.value = []
  total.value = 0
  page.value = 1
  keyword.value = ''
  characteristicCategory.value = ''
  characteristicScope.value = 'PRODUCT'
  await loadCategories()
  await Promise.all([loadRows(), loadFormOptions()])
}

watch(moduleKey, () => {
  void initializeModule()
}, { immediate: true })
</script>

<template>
  <div class="page base-data-page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">基础数据 · {{ meta.title }}</h1>
        <p class="page-desc">{{ meta.description }}</p>
      </div>
      <div class="page-actions">
        <el-tag v-if="!canEdit" type="warning" effect="plain">只读</el-tag>
        <el-button v-if="canEdit && (isDictionary || isTags)" @click="openCategoryCreate">新增分类</el-button>
        <el-button
          v-if="canEdit && !isDictionary && !isTags"
          type="primary"
          @click="isCharacteristic ? openCharacteristicCreate() : openCreate()"
        >
          新增{{ activeLibraryLabel.replace('库', '') }}
        </el-button>
      </div>
    </div>

    <div class="base-layout">
      <aside v-loading="categoryLoading" class="card base-nav">
        <div class="base-nav-head">
          <span>数据分类</span>
          <el-tag size="small" effect="plain">{{ leftCategories.length }}</el-tag>
        </div>
        <button
          v-for="item in leftCategories"
          :key="item.key"
          type="button"
          class="base-nav-item"
          :class="{ active: librarySelectionKey === item.key }"
          @click="selectLibrary(item.key)"
        >
          <span class="base-nav-name">{{ item.label }}</span>
          <el-tag
            v-if="(isDictionary || isTags) && categories.find((entry) => entry.id === item.key)?.systemLocked === 1"
            size="small"
            type="info"
          >
            🔒
          </el-tag>
        </button>
        <el-empty
          v-if="!leftCategories.length && !categoryLoading"
          :image-size="64"
          description="尚未建立分类"
        />

        <div v-if="isDictionary || isTags" class="base-category-actions">
          <template v-for="item in categories" :key="`action-${item.id}`">
            <div v-if="activeCategoryId === item.id" class="base-category-actions-row">
              <el-button
                size="small"
                :disabled="!canEdit || item.systemLocked === 1"
                @click="openCategoryEdit(item)"
              >
                编辑分类
              </el-button>
              <el-button
                size="small"
                type="danger"
                plain
                :disabled="!canEdit || item.systemLocked === 1"
                @click="removeCategory(item)"
              >
                删除
              </el-button>
            </div>
          </template>
          <div class="base-category-note">
            <template v-if="categories.find((item) => item.id === activeCategoryId)?.systemLocked === 1">
              系统分类锁定；可补充、编辑和删除分类下的字典项。
            </template>
            <template v-else>自由分类可改名、排序和删除。</template>
          </div>
        </div>
      </aside>

      <section class="base-main">
        <div class="toolbar base-toolbar">
          <el-input
            v-model="keyword"
            class="base-search"
            clearable
            placeholder="搜索编号、名称、描述、标签"
            @keyup.enter="search"
            @clear="search"
          />
          <template v-if="isCharacteristic">
            <el-radio-group v-model="characteristicScope" @change="changeCharacteristicScope">
              <el-radio-button value="PRODUCT">产品特性</el-radio-button>
              <el-radio-button value="PROCESS">过程特性</el-radio-button>
            </el-radio-group>
            <el-select
              v-model="characteristicCategory"
              clearable
              placeholder="特性分类"
              style="width: 150px"
              @change="search"
            >
              <el-option
                v-for="option in optionsWithFallback('特性类别', ['产品特性', '过程特性', '特殊特性', 'KPC', 'KCC'])"
                :key="option"
                :label="option"
                :value="option"
              />
            </el-select>
          </template>
          <el-button @click="search">搜索</el-button>
          <span class="toolbar-spacer" />
          <el-tag type="info" effect="plain">共 {{ total }} 条</el-tag>
          <el-button
            v-if="canEdit && !isDictionary && !isTags"
            type="primary"
            @click="isCharacteristic ? openCharacteristicCreate() : openCreate()"
          >
            新增
          </el-button>
          <el-button
            v-if="canEdit && selectedRows.length"
            type="danger"
            plain
            @click="batchRemoveSelected"
          >
            批量删除（{{ selectedRows.length }}）
          </el-button>
          <el-button
            v-if="canEdit && (isDictionary || isTags) && activeCategoryId"
            type="primary"
            @click="openCreate"
          >
            新增{{ isDictionary ? '字典项' : '标签' }}
          </el-button>
        </div>

        <div class="card card-flush base-table-card">
          <div class="card-head">
            <span class="card-title">{{ activeLibraryLabel || '请选择分类' }}</span>
            <span class="card-hint">
              {{ isCharacteristic ? '此数据与 FMEA 添加特性弹窗实时共用' : '公司级共享数据，逻辑删除可追溯' }}
            </span>
          </div>
          <el-table
            v-loading="loading"
            :data="rows"
            row-key="id"
            size="small"
            border
            @selection-change="(selection: TableRow[]) => selectedRows = selection"
          >
            <el-table-column type="selection" width="42" />
            <el-table-column
              v-for="column in columns"
              :key="column.prop"
              :prop="column.prop"
              :label="column.label"
              :width="column.width"
              :min-width="column.minWidth"
              show-overflow-tooltip
            >
              <template #default="{ row }">
                <el-tag v-if="column.kind === 'scope'" size="small" effect="plain">
                  {{ row.subCategory === 'PRODUCT' ? '产品特性' : row.subCategory === 'PROCESS' ? '过程特性' : cellText(row, column.prop) }}
                </el-tag>
                <span v-else-if="column.kind === 'color'" class="color-cell">
                  <span class="color-dot" :style="{ background: row.color || '#cbd5e1' }" />
                  {{ row.color || '—' }}
                </span>
                <span v-else>{{ cellText(row, column.prop) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="createdBy" label="创建人" width="100">
              <template #default="{ row }">{{ cellText(row, 'createdBy') }}</template>
            </el-table-column>
            <el-table-column prop="createdAt" label="创建时间" width="140">
              <template #default="{ row }">{{ cellText(row, 'createdAt') }}</template>
            </el-table-column>
            <el-table-column v-if="canEdit" label="操作" width="116" fixed="right" align="center">
              <template #default="{ row }">
                <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
                <el-button link type="danger" @click="removeRow(row)">删除</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <el-empty :image-size="76" description="当前分类还没有数据" />
            </template>
          </el-table>
          <div v-if="total > pageSize" class="base-pager">
            <el-pagination
              :current-page="page"
              :page-size="pageSize"
              :total="total"
              layout="total, prev, pager, next"
              @current-change="changePage"
            />
          </div>
        </div>
      </section>
    </div>

    <el-dialog v-model="formVisible" :title="formTitle" width="min(620px, 94vw)">
      <el-form label-width="124px" @keydown.ctrl.enter.stop.prevent="submitForm">
        <el-form-item v-if="showCode" :label="codeLabel">
          <el-input
            v-model="form.code"
            :placeholder="activeLibraryKey === 'PRODUCT' ? '留空自动生成 PT…' : '可留空'"
          />
        </el-form-item>
        <el-form-item :label="nameLabel" required>
          <el-input
            v-model="form.name"
            :type="longName ? 'textarea' : 'text'"
            :autosize="longName ? { minRows: 2, maxRows: 4 } : undefined"
          />
        </el-form-item>

        <el-form-item v-if="activeLibraryKey === 'PROCESS_STEP'" label="工序类型">
          <el-select v-model="form.subCategory" clearable style="width: 100%">
            <el-option v-for="item in ['加工', '检验', '搬运', '暂存']" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="activeLibraryKey === 'WORK_ELEMENT'" label="要素分类">
          <el-select v-model="form.subCategory" filterable allow-create clearable style="width: 100%">
            <el-option
              v-for="item in optionsWithFallback('要素分类', ['人', '机', '料', '法', '环'])"
              :key="item"
              :label="item"
              :value="item"
            />
          </el-select>
        </el-form-item>
        <template v-if="activeLibraryKey === 'FUNCTION'">
          <el-form-item label="功能类别">
            <el-select v-model="form.subCategory" filterable allow-create clearable style="width: 100%">
              <el-option
                v-for="item in optionsWithFallback('功能类别', ['产品功能', '界面功能', '过程功能', '主要功能', '辅助功能', '安全功能'])"
                :key="item"
                :label="item"
                :value="item"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="功能分类">
            <el-select v-model="form.category" filterable allow-create clearable style="width: 100%">
              <el-option v-for="item in optionsWithFallback('功能分类', [])" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
        </template>
        <template v-if="activeLibraryKey === 'FAILURE'">
          <el-form-item label="失效类别">
            <el-select v-model="form.subCategory" clearable style="width: 100%">
              <el-option
                v-for="item in optionsWithFallback('失效类别', ['FM', 'FE', 'FC'])"
                :key="item"
                :label="item"
                :value="item"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="失效分类">
            <el-select v-model="form.category" filterable allow-create clearable style="width: 100%">
              <el-option v-for="item in optionsWithFallback('失效分类', [])" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
        </template>
        <el-form-item v-if="activeLibraryKey === 'MEASURE'" label="措施类别">
          <el-select v-model="form.subCategory" clearable style="width: 100%">
            <el-option
              v-for="item in optionsWithFallback('措施类别', ['PC', 'DC'])"
              :key="item"
              :label="item"
              :value="item"
            />
          </el-select>
        </el-form-item>

        <el-form-item :label="descriptionLabel">
          <el-input
            v-model="form.description"
            type="textarea"
            resize="none"
            :autosize="{ minRows: 3, maxRows: 6 }"
          />
        </el-form-item>
        <el-form-item v-if="['PRODUCT', 'FUNCTION'].includes(activeLibraryKey)" label="标签">
          <el-input v-model="form.tags" placeholder="多个标签用逗号分隔" />
        </el-form-item>
        <el-form-item v-if="isTags" label="标签颜色">
          <el-color-picker v-model="form.color" />
        </el-form-item>
        <el-form-item v-if="isDictionary || isTags" label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" :max="99999" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="formSaving" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="categoryDialog"
      :title="`${editingCategoryId ? '编辑' : '新增'}${isDictionary ? '字典' : '标签'}分类`"
      width="520px"
    >
      <el-form label-width="96px">
        <el-form-item label="分类名称" required>
          <el-input v-model="categoryForm.name" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="categoryForm.description" type="textarea" :autosize="{ minRows: 2, maxRows: 4 }" />
        </el-form-item>
        <el-form-item v-if="isTags" label="默认颜色">
          <el-color-picker v-model="categoryForm.color" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="categoryForm.sortOrder" :min="0" :max="99999" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="categoryDialog = false">取消</el-button>
        <el-button type="primary" :loading="categorySaving" @click="submitCategory">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="characteristicDialog"
      :title="editingCharacteristicId ? '编辑特性库条目' : '新增特性库条目'"
      width="min(640px, 94vw)"
    >
      <el-form label-width="124px" @keydown.ctrl.enter.stop.prevent="submitCharacteristic">
        <el-form-item label="特性范围" required>
          <el-radio-group v-model="characteristicForm.scopeType">
            <el-radio-button value="PRODUCT">产品特性库</el-radio-button>
            <el-radio-button value="PROCESS">过程特性库</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="特性编号">
          <el-input v-model="characteristicForm.code" placeholder="可留空" />
        </el-form-item>
        <el-form-item label="特性描述" required>
          <el-input
            v-model="characteristicForm.description"
            type="textarea"
            resize="none"
            :autosize="{ minRows: 2, maxRows: 4 }"
          />
        </el-form-item>
        <el-form-item label="特性分类">
          <el-select
            v-model="characteristicForm.category"
            filterable
            allow-create
            clearable
            default-first-option
            style="width: 100%"
          >
            <el-option
              v-for="option in optionsWithFallback('特性类别', ['产品特性', '过程特性', '特殊特性', 'KPC', 'KCC'])"
              :key="option"
              :label="option"
              :value="option"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="技术要求 / 公差">
          <el-input
            v-model="characteristicForm.technicalRequirement"
            type="textarea"
            resize="none"
            :autosize="{ minRows: 3, maxRows: 6 }"
          />
        </el-form-item>
        <el-form-item label="特殊符号">
          <el-input v-model="characteristicForm.specialSymbol" placeholder="如 CC / SC" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="characteristicDialog = false">取消</el-button>
        <el-button type="primary" :loading="characteristicSaving" @click="submitCharacteristic">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.base-data-page {
  min-height: calc(100vh - 56px);
}

.base-layout {
  display: grid;
  grid-template-columns: 220px minmax(0, 1fr);
  gap: 14px;
  min-height: 520px;
}

.base-nav {
  align-self: start;
  padding: 8px;
}

.base-nav-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px 10px;
  color: var(--apqp-text-secondary);
  font-size: 12px;
  font-weight: 600;
}

.base-nav-item {
  display: flex;
  width: 100%;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  border: 0;
  border-radius: 7px;
  color: var(--apqp-text-secondary);
  background: transparent;
  font-family: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;

  &:hover {
    color: var(--apqp-primary);
    background: var(--apqp-primary-soft);
  }

  &.active {
    color: var(--apqp-primary);
    background: var(--apqp-primary-soft);
    font-weight: 650;
  }
}

.base-nav-name {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.base-category-actions {
  margin-top: 10px;
  padding: 10px;
  border-top: 1px solid var(--apqp-border);
}

.base-category-actions-row {
  display: flex;
  gap: 6px;
}

.base-category-note {
  margin-top: 9px;
  color: var(--apqp-text-muted);
  font-size: 11px;
  line-height: 1.55;
}

.base-main {
  min-width: 0;
}

.base-toolbar {
  flex-wrap: wrap;
}

.base-search {
  width: min(330px, 100%);
}

.base-table-card {
  min-width: 0;
}

.base-pager {
  display: flex;
  justify-content: flex-end;
  padding: 12px;
  border-top: 1px solid var(--apqp-border);
}

.color-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-family: var(--apqp-font-number);
  font-size: 11px;
}

.color-dot {
  width: 13px;
  height: 13px;
  border: 1px solid rgba(15, 23, 42, 0.15);
  border-radius: 3px;
}

@media (max-width: 900px) {
  .base-layout {
    grid-template-columns: 1fr;
  }

  .base-nav {
    display: flex;
    overflow-x: auto;
    align-items: center;
  }

  .base-nav-head,
  .base-category-actions,
  .base-nav :deep(.el-empty) {
    display: none;
  }

  .base-nav-item {
    width: auto;
    flex: none;
    white-space: nowrap;
  }
}
</style>
