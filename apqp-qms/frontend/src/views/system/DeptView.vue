<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { deptApi, userApi, type DeptNode, type SysUser } from '@/api/system'

/**
 * 部门维护（平级结构）。
 *
 * 组织关系不再用上下级树表达，而是每个部门直接挂一位「分管副总」，
 * 这样跨部门的审批链、交付物归属都可以按人聚合，而不是按层级回溯。
 */
const rows = ref<DeptNode[]>([])
const loading = ref(false)
const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const users = ref<SysUser[]>([])

const form = reactive({
  deptCode: '',
  deptName: '',
  leader: '',
  vpUserId: null as string | null,
  vpName: '',
  sortNo: 0,
  status: 1,
})

const vpOptions = computed(() =>
  users.value.map((user) => ({ value: user.id, label: `${user.displayName}（${user.username}）` })),
)

const stats = computed(() => ({
  total: rows.value.length,
  active: rows.value.filter((row) => row.status === 1).length,
  withVp: rows.value.filter((row) => row.vpUserId).length,
}))

async function load() {
  loading.value = true
  try {
    rows.value = await deptApi.tree()
  } finally {
    loading.value = false
  }
}

async function loadUsers() {
  // 分管副总从用户表里选，避免手输名字导致同名 / 错别字
  const page = await userApi.page({ page: 1, size: 200 })
  users.value = page.records
}

function openCreate() {
  editingId.value = null
  Object.assign(form, { deptCode: '', deptName: '', leader: '', vpUserId: null, vpName: '', sortNo: 0, status: 1 })
  dialogVisible.value = true
}

function openEdit(row: DeptNode) {
  editingId.value = row.id
  Object.assign(form, {
    deptCode: row.deptCode,
    deptName: row.deptName,
    leader: row.leader ?? '',
    vpUserId: row.vpUserId,
    vpName: row.vpName ?? '',
    sortNo: row.sortNo,
    status: row.status,
  })
  dialogVisible.value = true
}

function onVpChange(value: string | null) {
  form.vpName = users.value.find((user) => user.id === value)?.displayName ?? ''
}

async function submit() {
  if (!form.deptName) {
    ElMessage.warning('部门名称必填')
    return
  }
  const payload = { ...form }
  if (editingId.value == null) {
    await deptApi.create(payload)
  } else {
    await deptApi.update(editingId.value, payload)
  }
  ElMessage.success('已保存')
  dialogVisible.value = false
  await load()
}

async function remove(row: DeptNode) {
  await ElMessageBox.confirm(`确定删除部门 ${row.deptName}？`, '提示', { type: 'warning' })
  await deptApi.remove(row.id)
  ElMessage.success('已删除')
  await load()
}

onMounted(async () => {
  await Promise.all([load(), loadUsers()])
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">部门管理</h1>
        <p class="page-desc">部门为平级结构，不设上下级；组织关系通过「分管副总」关联。</p>
      </div>
      <div class="page-actions">
        <el-button type="primary" @click="openCreate">新建部门</el-button>
      </div>
    </div>

    <div class="toolbar">
      <el-tag type="info" effect="plain">部门 {{ stats.total }}</el-tag>
      <el-tag type="success" effect="plain">启用 {{ stats.active }}</el-tag>
      <el-tag type="warning" effect="plain">已指定分管副总 {{ stats.withVp }}</el-tag>
    </div>

    <div class="card card-flush">
      <el-table v-loading="loading" :data="rows" row-key="id">
      <el-table-column prop="sortNo" label="排序" width="70" align="center" />
      <el-table-column prop="deptName" label="部门名称" min-width="200" />
      <el-table-column prop="deptCode" label="编码" width="120" />
      <el-table-column prop="leader" label="部门负责人" width="130" />
      <el-table-column label="分管副总" width="150">
        <template #default="{ row }">
          <span v-if="row.vpName">{{ row.vpName }}</span>
          <el-tag v-else size="small" type="info" effect="plain">未指定</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
            {{ row.status === 1 ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId == null ? '新建部门' : '编辑部门'" width="520px">
      <el-form :model="form" label-width="96px">
        <el-form-item label="部门名称" required>
          <el-input v-model="form.deptName" />
        </el-form-item>
        <el-form-item label="编码">
          <el-input v-model="form.deptCode" placeholder="如 QA / PROD" />
        </el-form-item>
        <el-form-item label="部门负责人">
          <el-input v-model="form.leader" />
        </el-form-item>
        <el-form-item label="分管副总">
          <el-select v-model="form.vpUserId" clearable filterable placeholder="选择分管副总"
                     style="width: 100%" @change="onVpChange">
            <el-option v-for="item in vpOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortNo" :min="0" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
