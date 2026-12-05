<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { deptApi, roleApi, userApi, type DeptNode, type RoleView, type SysUser } from '@/api/system'

/** 与后端 SysUserService.MIN_PASSWORD_LENGTH 保持一致 */
const MIN_PASSWORD_LENGTH = 8

const loading = ref(false)
const rows = ref<SysUser[]>([])
const total = ref(0)
const query = reactive({ page: 1, size: 20, keyword: '', deptId: null as string | null, status: null as number | null })

const depts = ref<DeptNode[]>([])
const roles = ref<RoleView[]>([])

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const form = reactive({
  username: '',
  password: '',
  displayName: '',
  deptId: null as string | null,
  email: '',
  phone: '',
  status: 1,
  roleIds: [] as string[],
})

async function load() {
  loading.value = true
  try {
    const page = await userApi.page(query)
    rows.value = page.records
    // 后端把 Long 统一序列化成字符串，分页组件只认 number
    total.value = Number(page.total)
  } finally {
    loading.value = false
  }
}

async function loadOptions() {
  const [deptTree, roleList] = await Promise.all([deptApi.tree(), roleApi.list()])
  depts.value = deptTree
  roles.value = roleList
}

function openCreate() {
  editingId.value = null
  Object.assign(form, {
    username: '', password: '', displayName: '', deptId: null,
    email: '', phone: '', status: 1, roleIds: [],
  })
  dialogVisible.value = true
}

async function openEdit(row: SysUser) {
  editingId.value = row.id
  const roleIds = await userApi.roleIds(row.id)
  Object.assign(form, {
    username: row.username,
    password: '',
    displayName: row.displayName,
    deptId: row.deptId,
    email: row.email ?? '',
    phone: row.phone ?? '',
    status: row.status,
    roleIds,
  })
  dialogVisible.value = true
}

async function submit() {
  if (!form.username || !form.displayName) {
    ElMessage.warning('用户名与姓名必填')
    return
  }
  if (editingId.value == null && form.password.length < MIN_PASSWORD_LENGTH) {
    ElMessage.warning(`新建用户密码至少 ${MIN_PASSWORD_LENGTH} 位`)
    return
  }
  const payload = { ...form, id: editingId.value }
  if (editingId.value == null) {
    await userApi.create(payload)
  } else {
    await userApi.update(editingId.value, payload)
  }
  ElMessage.success('已保存')
  dialogVisible.value = false
  await load()
}

async function resetPassword(row: SysUser) {
  const { value } = await ElMessageBox.prompt(`为 ${row.displayName} 设置新密码`, '重置密码', {
    inputType: 'password',
    inputPattern: /^.{6,64}$/,
    inputErrorMessage: '密码长度需为 6-64 位',
  })
  await userApi.resetPassword(row.id, value)
  ElMessage.success('密码已重置')
}

async function remove(row: SysUser) {
  await ElMessageBox.confirm(`确定删除用户 ${row.displayName}？`, '提示', { type: 'warning' })
  await userApi.remove(row.id)
  ElMessage.success('已删除')
  await load()
}

function onSearch() {
  query.page = 1
  load()
}

onMounted(async () => {
  await loadOptions()
  await load()
})
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">用户管理</h1>
        <p class="page-desc">账号、部门归属与角色分配；密码策略统一为至少 8 位。</p>
      </div>
      <div class="page-actions">
        <el-button type="primary" @click="openCreate">新建用户</el-button>
      </div>
    </div>

    <div class="toolbar">
      <el-input v-model="query.keyword" placeholder="用户名 / 姓名" clearable class="toolbar-select"
                @keyup.enter="onSearch" @clear="onSearch" />
      <el-button @click="onSearch">查询</el-button>
    </div>

    <div class="card card-flush">
      <el-table v-loading="loading" :data="rows">
        <el-table-column prop="username" label="用户名" width="140" />
        <el-table-column prop="displayName" label="姓名" width="120" />
        <el-table-column prop="deptId" label="部门 ID" width="100" />
        <el-table-column prop="email" label="邮箱" min-width="160" />
        <el-table-column prop="phone" label="电话" width="140" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small" effect="plain">
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="lastLoginAt" label="最近登录" width="170" />
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" @click="resetPassword(row)">重置密码</el-button>
            <el-button link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-pagination v-model:current-page="query.page" v-model:page-size="query.size"
                   :total="total" layout="total, sizes, prev, pager, next"
                   class="pager" @current-change="load" @size-change="load" />

    <el-dialog v-model="dialogVisible" :title="editingId == null ? '新建用户' : '编辑用户'" width="520px">
      <el-form :model="form" label-width="96px">
        <el-form-item label="用户名" required>
          <el-input v-model="form.username" :disabled="editingId != null && false" />
        </el-form-item>
        <el-form-item :label="editingId == null ? '初始密码' : '新密码'">
          <el-input v-model="form.password" type="password" show-password
                    :placeholder="editingId == null ? `至少 ${MIN_PASSWORD_LENGTH} 位` : '留空表示不修改'" />
        </el-form-item>
        <el-form-item label="姓名" required>
          <el-input v-model="form.displayName" />
        </el-form-item>
        <el-form-item label="部门">
          <el-tree-select v-model="form.deptId" :data="depts" check-strictly clearable
                          :props="{ label: 'deptName', value: 'id', children: 'children' }"
                          style="width: 100%" />
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="form.email" />
        </el-form-item>
        <el-form-item label="电话">
          <el-input v-model="form.phone" />
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="form.roleIds" multiple style="width: 100%">
            <el-option v-for="role in roles" :key="role.id" :label="role.roleName" :value="role.id" />
          </el-select>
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
