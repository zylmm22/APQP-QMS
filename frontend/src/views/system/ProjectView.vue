<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import {
  demoDataApi,
  projectApi,
  type DemoDataCleanResult,
  type DemoDataInspect,
  type ProjectCreateRequest,
  type ProjectForceDeletePreview,
  type ProjectItem,
} from '@/api/project'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'

const projectStore = useProjectStore()
const userStore = useUserStore()
const router = useRouter()
const isAdmin = computed(() => userStore.isAdmin)
const canCreate = computed(() => userStore.hasPermission('project.manage'))
// 管理页的筛选结果独立保存，不能覆盖顶栏的默认可见项目列表。
const rows = ref<ProjectItem[]>([])
const keyword = ref('')
const includeHidden = ref(false)
const loading = ref(false)
const busyId = ref<string | null>(null)
let loadVersion = 0

const dialogVisible = ref(false)
const saving = ref(false)
const createdId = ref<string | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({ code: '', name: '', customer: '', partNo: '', productName: '', owner: '', startDate: '' })
const rules: FormRules = {
  code: [
    { required: true, whitespace: true, message: '项目编号必填', trigger: 'blur' },
    { max: 64, message: '项目编号最多 64 个字符', trigger: 'blur' },
  ],
  name: [
    { required: true, whitespace: true, message: '项目名称必填', trigger: 'blur' },
    { max: 200, message: '项目名称最多 200 个字符', trigger: 'blur' },
  ],
  customer: [{ max: 200, message: '客户最多 200 个字符', trigger: 'blur' }],
  partNo: [{ max: 100, message: '零件号最多 100 个字符', trigger: 'blur' }],
  productName: [{ max: 200, message: '产品名称最多 200 个字符', trigger: 'blur' }],
  owner: [{ max: 64, message: '负责人最多 64 个字符', trigger: 'blur' }],
}

async function load() {
  const version = ++loadVersion
  const token = userStore.token
  loading.value = true
  try {
    const items = await projectApi.list({ keyword: keyword.value.trim() || undefined, includeHidden: includeHidden.value })
    if (version === loadVersion && token === userStore.token) rows.value = items
  } catch {
    // 请求工具已显示失败原因，保留现有列表以便重试。
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

function openCreate() {
  if (!canCreate.value) return
  Object.assign(form, { code: '', name: '', customer: '', partNo: '', productName: '', owner: '', startDate: '' })
  createdId.value = null
  dialogVisible.value = true
  formRef.value?.clearValidate()
}

async function submit() {
  if (!canCreate.value || saving.value) return
  if (!createdId.value) {
    const valid = await formRef.value?.validate().catch(() => false)
    if (!valid || saving.value) return
  }
  const token = userStore.token
  saving.value = true
  try {
    const body: ProjectCreateRequest = {
      code: form.code.trim(),
      name: form.name.trim(),
      customer: form.customer.trim() || undefined,
      partNo: form.partNo.trim() || undefined,
      productName: form.productName.trim() || undefined,
      owner: form.owner.trim() || undefined,
      startDate: form.startDate || undefined,
    }
    const id = createdId.value ?? await projectApi.create(body)
    if (token !== userStore.token) return
    // 创建成功但刷新失败时只重试刷新，不再重复创建项目。
    createdId.value = id
    await projectStore.load(id)
    if (token !== userStore.token) return
    dialogVisible.value = false
    ElMessage.success('项目已创建并选中')
    await load()
  } catch {
    // 失败不关闭表单；输入内容和已创建的 ID 都保留。
  } finally {
    saving.value = false
  }
}

async function remove(row: ProjectItem) {
  const admin = isAdmin.value
  const token = userStore.token
  const title = admin ? '删除项目（系统级）' : '从我的列表移除'
  const message = admin
    ? `确定从系统中删除项目「${row.code} ${row.name}」？这会影响所有用户，且无法恢复；已有业务数据的项目不能删除。这不是仅从个人列表移除。`
    : `确定将项目「${row.code} ${row.name}」从我的列表移除？仅对您隐藏，不删除项目或业务数据，也不影响其他成员；可打开“显示已隐藏”后恢复。`
  try {
    await ElMessageBox.confirm(message, title, { type: 'warning', confirmButtonText: title, cancelButtonText: '取消' })
  } catch {
    return
  }
  if (token !== userStore.token || admin !== isAdmin.value || busyId.value) return
  busyId.value = row.id
  try {
    if (admin) await projectApi.remove(row.id)
    else await projectApi.setVisibility(row.id, true)
    if (token !== userStore.token) return
    projectStore.removeFromList(row.id)
    ElMessage.success(admin ? '项目已从系统删除' : '已从我的列表移除，可显示已隐藏项目并恢复')
    await Promise.all([projectStore.load(), load()])
  } catch {
    // 包括已有业务数据的 409，失败原因由请求工具展示。
  } finally {
    busyId.value = null
  }
}

async function restore(row: ProjectItem) {
  const token = userStore.token
  try {
    await ElMessageBox.confirm(`将项目「${row.code} ${row.name}」恢复到我的列表？仅改变您本人的显示状态，不影响其他用户。`, '恢复项目', {
      type: 'info', confirmButtonText: '恢复到我的列表', cancelButtonText: '取消',
    })
  } catch {
    return
  }
  if (token !== userStore.token || busyId.value) return
  busyId.value = row.id
  try {
    await projectApi.setVisibility(row.id, false)
    if (token !== userStore.token) return
    ElMessage.success('已恢复到我的列表')
    await Promise.all([projectStore.load(), load()])
  } catch {
    // 请求工具已显示失败原因。
  } finally {
    busyId.value = null
  }
}

async function enter(row: ProjectItem) {
  const token = userStore.token
  busyId.value = row.id
  try {
    await projectStore.load(row.id)
    if (token === userStore.token && projectStore.currentId === row.id) {
      await router.push('/apqp/gate')
    }
  } catch {
    // 请求工具已提示失败，不使用未经校验的旧项目 ID。
  } finally {
    busyId.value = null
  }
}

/* ------------------------------ 管理员受控强删 ------------------------------ */
const forceDialogVisible = ref(false)
const forceTarget = ref<ProjectItem | null>(null)
const forcePreview = ref<ProjectForceDeletePreview | null>(null)
const forceConfirmCode = ref('')
const forceReason = ref('')
const forceAck = ref(false)
const forceBusy = ref(false)

const forceCountRows = computed(() => Object.entries(forcePreview.value?.counts ?? {})
  .map(([name, count]) => ({ name, count })))

async function openForceDelete(row: ProjectItem) {
  if (!isAdmin.value) return
  forceTarget.value = row
  forcePreview.value = null
  forceConfirmCode.value = ''
  forceReason.value = ''
  forceAck.value = false
  forceDialogVisible.value = true
  await loadForcePreview()
}

async function loadForcePreview() {
  if (!forceTarget.value) return
  forceBusy.value = true
  try {
    forcePreview.value = await projectApi.forceDeletePreview(forceTarget.value.id)
  } catch {
    // 请求工具已显示失败原因；保留弹窗以便重试
  } finally {
    forceBusy.value = false
  }
}

async function runForceDelete() {
  const target = forceTarget.value
  const preview = forcePreview.value
  if (!target || !preview || forceBusy.value) return
  if (!forceAck.value) {
    ElMessage.warning('请先勾选“我已备份并确认永久删除”')
    return
  }
  if (forceConfirmCode.value.trim() !== preview.code) {
    ElMessage.warning(`请输入项目编号 ${preview.code} 确认`)
    return
  }
  try {
    await ElMessageBox.confirm(
      `将永久删除项目「${preview.code} ${preview.name ?? ''}」及其全部 PFD、FMEA、控制计划、SPC、MSA、PPAP、平面图记录，共 ${preview.total} 条；不可恢复。请确认已完成数据备份。`,
      '永久删除项目',
      { type: 'error', confirmButtonText: '已备份，永久删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  forceBusy.value = true
  try {
    const result = await projectApi.forceDelete(target.id, preview.code, forceReason.value.trim() || undefined)
    ElMessage.success(`项目已永久删除，共清理 ${result.totalDeleted} 条记录`)
    forceDialogVisible.value = false
    await Promise.all([load(), projectStore.load()])
  } catch {
    // 请求工具已显示失败原因；失败时保留弹窗
  } finally {
    forceBusy.value = false
  }
}

/* 二次确认的项目编号：显示在输入框下方并可一键复制，省去手工抄写 */
async function copyProjectCode(code: string | null | undefined) {
  if (!code) return
  try {
    if (navigator.clipboard?.writeText && window.isSecureContext) {
      await navigator.clipboard.writeText(code)
    } else {
      // 非 https/localhost 环境没有 Clipboard API，退回旧式复制
      const area = document.createElement('textarea')
      area.value = code
      area.style.position = 'fixed'
      area.style.opacity = '0'
      document.body.appendChild(area)
      area.select()
      document.execCommand('copy')
      document.body.removeChild(area)
    }
    ElMessage.success(`已复制项目编号 ${code}`)
  } catch {
    ElMessage.warning('复制失败，请手动选中编号复制')
  }
}

/* ------------------------------ 演示数据体检 ------------------------------ */
const demoInfo = ref<DemoDataInspect | null>(null)
const demoDialogVisible = ref(false)
const demoConfirmCode = ref('')
const demoForceAck = ref(false)
const demoBusy = ref(false)
const demoResult = ref<DemoDataCleanResult | null>(null)

const demoCountRows = computed(() => {
  const counts = demoResult.value?.deletedCounts ?? demoInfo.value?.counts ?? {}
  return Object.entries(counts).map(([name, count]) => ({ name, count }))
})

async function loadDemoInfo() {
  if (!isAdmin.value) {
    demoInfo.value = null
    return
  }
  try {
    demoInfo.value = await demoDataApi.inspect()
  } catch {
    // 非管理员或接口不可用时静默，不影响项目管理页。
    demoInfo.value = null
  }
}

function openDemoDialog() {
  demoConfirmCode.value = ''
  demoForceAck.value = false
  demoResult.value = null
  demoDialogVisible.value = true
  void runDemoDryRun()
}

async function runDemoDryRun() {
  demoBusy.value = true
  try {
    demoResult.value = await demoDataApi.clean(null, true)
  } finally {
    demoBusy.value = false
  }
}

async function runDemoClean(force = false) {
  if (!demoInfo.value) return
  if (demoInfo.value.used && !force) return
  if (force && !demoForceAck.value) {
    ElMessage.warning('请先勾选“我确认这是测试数据”')
    return
  }
  if (demoConfirmCode.value.trim() !== demoInfo.value.code) {
    ElMessage.warning(`请输入 ${demoInfo.value.code} 确认清理`)
    return
  }
  try {
    await ElMessageBox.confirm(
      force
        ? '强制清理会删除测试项目及其 PFD、FMEA、控制计划、SPC、MSA、PPAP、平面图记录，无法恢复。请先备份 %LOCALAPPDATA%\\APQP-QMS\\data 或服务器数据库。'
        : '清理会删除演示项目及其 PFD、FMEA、控制计划、PPAP、平面图和 MSA 演示记录，无法恢复。请先备份数据目录/数据库。',
      force ? '强制清理测试数据' : '清理演示数据',
      { type: 'warning', confirmButtonText: force ? '已备份，强制清理' : '已备份，清理', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  demoBusy.value = true
  try {
    demoResult.value = await demoDataApi.clean(demoInfo.value.code, false, force)
    ElMessage.success(`已清理${force ? '测试' : '演示'}数据，共 ${demoResult.value.totalDeleted} 条`)
    demoDialogVisible.value = false
    await Promise.all([load(), loadDemoInfo(), projectStore.load()])
  } finally {
    demoBusy.value = false
  }
}

onMounted(() => {
  void load()
  void loadDemoInfo()
})
onBeforeUnmount(() => { ++loadVersion })
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">项目管理</h1>
        <p class="page-desc">
          仅显示当前账号获授权的项目。
          {{ isAdmin ? '普通删除只接受空白项目；已有业务数据时请使用“强制删除”，需二次确认并写入审计。' : '从我的列表移除仅对本人隐藏，不删除数据；可显示已隐藏项目并恢复。' }}
        </p>
      </div>
      <div class="page-actions">
        <el-button v-if="canCreate" type="primary" @click="openCreate">新建项目</el-button>
      </div>
    </div>

    <el-alert v-if="demoInfo?.exists" type="warning" :closable="false" show-icon
              style="margin-bottom: 16px">
      <template #title>
        检测到演示项目 {{ demoInfo.code }} {{ demoInfo.name || '' }}
      </template>
      <div style="display: flex; align-items: center; gap: 12px; flex-wrap: wrap">
        <span v-if="demoInfo.used">
          已有业务记录：{{ demoInfo.reasons.join('；') }}。系统不会自动删除，请人工核查。
        </span>
        <span v-else>仅包含迁移种子数据，可在正式使用前清理。</span>
        <el-button link type="primary" @click="openDemoDialog">查看 / 清理</el-button>
      </div>
    </el-alert>

    <div class="toolbar">
      <el-input v-model="keyword" clearable placeholder="搜索项目编号或名称" aria-label="搜索项目编号或名称"
                style="width: 260px; max-width: 100%" @keyup.enter="load" @clear="load" />
      <el-button :loading="loading" @click="load">查询</el-button>
      <el-switch v-model="includeHidden" active-text="显示已隐藏" @change="load" />
    </div>

    <div class="card card-flush">
      <el-table v-loading="loading" :data="rows" row-key="id">
        <el-table-column prop="code" label="项目编号" min-width="160" show-overflow-tooltip />
        <el-table-column prop="name" label="项目名称" min-width="220" show-overflow-tooltip />
        <el-table-column prop="customer" label="客户" min-width="160" show-overflow-tooltip />
        <el-table-column prop="partNo" label="零件号" min-width="140" show-overflow-tooltip />
        <el-table-column prop="productName" label="产品名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="owner" label="负责人" width="120" />
        <el-table-column prop="startDate" label="开始日期" width="120" />
        <el-table-column label="列表状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.hidden ? 'info' : 'success'" size="small" effect="plain">{{ row.hidden ? '已隐藏' : '显示中' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="330" fixed="right">
          <template #default="{ row }">
            <el-button v-if="!row.hidden" link type="primary" :disabled="busyId != null" @click="enter(row)">进入项目</el-button>
            <el-button v-if="row.hidden" link type="primary" :disabled="busyId != null" @click="restore(row)">恢复到我的列表</el-button>
            <el-button v-if="isAdmin || !row.hidden" link type="danger" :disabled="busyId != null" @click="remove(row)">
              {{ isAdmin ? '删除项目' : '从我的列表移除' }}
            </el-button>
            <el-button v-if="isAdmin" link type="warning" :disabled="busyId != null" @click="openForceDelete(row)">
              强制删除
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <span class="muted">暂无符合条件的授权项目，可调整筛选、新建项目或联系管理员授权。</span>
        </template>
      </el-table>
    </div>

    <el-dialog v-model="dialogVisible" title="新建项目" width="min(520px, 94vw)" :close-on-click-modal="!saving"
               :close-on-press-escape="!saving" :show-close="!saving">
      <el-alert v-if="createdId" type="info" :closable="false" show-icon
                title="项目已创建；若列表刷新失败，点击“刷新并选中”重试，不会重复创建。" style="margin-bottom: 16px" />
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px" :disabled="saving || createdId != null">
        <el-form-item label="项目编号" prop="code">
          <el-input v-model.trim="form.code" maxlength="64" show-word-limit />
        </el-form-item>
        <el-form-item label="项目名称" prop="name">
          <el-input v-model.trim="form.name" maxlength="200" show-word-limit />
        </el-form-item>
        <el-form-item label="客户" prop="customer">
          <el-input v-model.trim="form.customer" maxlength="200" />
        </el-form-item>
        <el-form-item label="零件号" prop="partNo">
          <el-input v-model.trim="form.partNo" maxlength="100" />
        </el-form-item>
        <el-form-item label="产品名称" prop="productName">
          <el-input v-model.trim="form.productName" maxlength="200" />
        </el-form-item>
        <el-form-item label="负责人" prop="owner">
          <el-input v-model.trim="form.owner" maxlength="64" />
        </el-form-item>
        <el-form-item label="开始日期" prop="startDate">
          <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" format="YYYY-MM-DD"
                          placeholder="选择开始日期" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving" @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">{{ createdId ? '刷新并选中' : '创建项目' }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="demoDialogVisible" title="演示数据检查与清理" width="720px">
      <el-alert v-if="demoInfo?.used" type="error" :closable="false" show-icon
                title="演示项目已有业务记录，不能自动清理" style="margin-bottom: 12px">
        <div v-for="(reason, index) in demoInfo.reasons" :key="index">{{ reason }}</div>
        <div style="margin-top: 6px">
          如果已确认这些只是测试数据，可在下方勾选并强制清理；清理不可恢复。
        </div>
      </el-alert>
      <el-alert v-else type="warning" :closable="false" show-icon
                title="仅包含迁移种子数据，可以清理；清理前请备份数据目录/数据库，删除后无法恢复。"
                style="margin-bottom: 12px" />
      <el-table :data="demoCountRows" size="small" border max-height="280">
        <el-table-column prop="name" label="数据表" />
        <el-table-column prop="count" label="记录数" width="100" align="right" />
      </el-table>
      <p v-if="demoResult?.warnings?.length" class="card-hint" style="margin-top: 8px">
        {{ demoResult.warnings.join('；') }}
      </p>
      <el-form label-width="110px" style="margin-top: 16px">
        <el-form-item label="确认项目编号">
          <div class="confirm-code">
            <el-input v-model="demoConfirmCode" :placeholder="demoInfo?.code" />
            <div v-if="demoInfo?.code" class="confirm-code-hint">
              <span>应输入</span>
              <code>{{ demoInfo.code }}</code>
              <el-button link type="primary" size="small"
                         @click="copyProjectCode(demoInfo?.code)">复制</el-button>
            </div>
          </div>
        </el-form-item>
        <el-form-item v-if="demoInfo?.used" label="测试数据确认">
          <el-checkbox v-model="demoForceAck">
            我确认这是测试数据，清理后无法恢复
          </el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :loading="demoBusy" @click="runDemoDryRun">重新检查</el-button>
        <el-button @click="demoDialogVisible = false">关闭</el-button>
        <el-button v-if="!demoInfo?.used" type="danger" :loading="demoBusy"
                   :disabled="demoConfirmCode.trim() !== demoInfo?.code" @click="runDemoClean(false)">
          清理演示数据
        </el-button>
        <el-button v-else type="danger" :loading="demoBusy"
                   :disabled="!demoForceAck || demoConfirmCode.trim() !== demoInfo?.code"
                   @click="runDemoClean(true)">
          强制清理测试数据
        </el-button>
      </template>
    </el-dialog>

    <!-- 管理员受控强删：先预览逐表数量，再输入项目编号二次确认 -->
    <el-dialog v-model="forceDialogVisible" title="强制删除项目（永久，不可恢复）" width="760px"
               :close-on-click-modal="!forceBusy" :close-on-press-escape="!forceBusy"
               :show-close="!forceBusy">
      <el-alert type="error" :closable="false" show-icon style="margin-bottom: 12px">
        <template #title>
          将永久删除项目「{{ forcePreview?.code ?? forceTarget?.code }}
          {{ forcePreview?.name ?? forceTarget?.name ?? '' }}」的全部业务记录
        </template>
        <div>
          包括 PFD、产品结构、FMEA、控制计划、SPC、MSA、PPAP、平面布置图、交付物和阶段；
          系统角色、部门、权限、AP 矩阵和共享量具不会删除。请先备份数据目录或数据库。
        </div>
      </el-alert>
      <div v-if="forcePreview" class="force-summary">
        <span>共 <b>{{ forcePreview.total }}</b> 条项目级记录</span>
        <span v-if="forcePreview.businessStarted === 1" class="force-badge">项目已开始业务</span>
      </div>
      <el-table :data="forceCountRows" size="small" border max-height="260" v-loading="forceBusy">
        <el-table-column prop="name" label="数据表" />
        <el-table-column prop="count" label="记录数" width="100" align="right" />
        <el-table-column label="说明" min-width="260">
          <template #default="{ row }">
            <span v-if="row.count > 0" class="muted">将永久删除 {{ row.count }} 条</span>
            <span v-else class="muted">无记录</span>
          </template>
        </el-table-column>
      </el-table>
      <el-form label-width="110px" style="margin-top: 16px">
        <el-form-item label="项目编号">
          <div class="confirm-code">
            <el-input v-model="forceConfirmCode" :placeholder="forcePreview?.code ?? '请输入项目编号'" />
            <div v-if="forcePreview?.code" class="confirm-code-hint">
              <span>应输入</span>
              <code>{{ forcePreview.code }}</code>
              <el-button link type="primary" size="small"
                         @click="copyProjectCode(forcePreview?.code)">复制</el-button>
            </div>
          </div>
        </el-form-item>
        <el-form-item label="删除原因">
          <el-input v-model="forceReason" maxlength="500" show-word-limit
                    placeholder="例如：测试项目清理（会写入审计记录）" />
        </el-form-item>
        <el-form-item label="永久删除确认">
          <el-checkbox v-model="forceAck">
            我已备份数据，并确认这是要永久删除的项目
          </el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :loading="forceBusy" @click="loadForcePreview">重新预览</el-button>
        <el-button :disabled="forceBusy" @click="forceDialogVisible = false">取消</el-button>
        <el-button type="danger" :loading="forceBusy"
                   :disabled="!forceAck || !forcePreview || forceConfirmCode.trim() !== forcePreview?.code"
                   @click="runForceDelete">
          永久删除项目
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.confirm-code {
  width: 100%;
}

.confirm-code-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
  color: var(--apqp-text-muted);
  font-size: var(--apqp-font-sm);

  code {
    padding: 0 4px;
    border-radius: 4px;
    background: var(--el-fill-color-light);
    color: var(--el-text-color-primary);
    font-family: var(--el-font-family-mono, monospace);
    user-select: all;
  }
}

.force-summary {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
  color: var(--apqp-text-muted);
  font-size: var(--apqp-font-sm);
}

.force-badge {
  padding: 1px 8px;
  border-radius: 10px;
  background: #fef0f0;
  color: #c45656;
  font-size: var(--apqp-font-xs);
}
</style>
