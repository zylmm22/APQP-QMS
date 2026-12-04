<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { permissionApi, roleApi, userApi, type PermissionGroup, type RoleView, type SysUser } from '@/api/system'

/**
 * 角色与权限。
 *
 * 权限点全部中文化，并按阶段细化到「单份交付物 × 查 / 编 / 审」。
 * 角色编辑用复选框；「用户-角色-权限」关系用只读穿透树展示，
 * 不再画连线——连线在几百个权限点时会糊成一团，也读不出继承关系。
 */
const rows = ref<RoleView[]>([])
const groups = ref<PermissionGroup[]>([])
const labels = ref<Record<string, string>>({})
const users = ref<SysUser[]>([])
const loading = ref(false)

const dialogVisible = ref(false)
const editingId = ref<string | null>(null)
const keyword = ref('')
const openedGroups = ref<string[]>(['项目与门径', '质量工具'])
const form = reactive({
  roleCode: '',
  roleName: '',
  dataScope: 'MEMBER',
  sortNo: 0,
  status: 1,
  permissions: [] as string[],
})

/** 权限码 → 中文；未登记的码原样显示，便于发现历史遗留权限。 */
const labelOf = (code: string) => labels.value[code] ?? code

const filteredGroups = computed(() => {
  const needle = keyword.value.trim()
  if (!needle) {
    return groups.value
  }
  return groups.value
    .map((group) => ({
      ...group,
      points: group.points.filter(
        (point) => point.label.includes(needle) || point.code.toLowerCase().includes(needle.toLowerCase()),
      ),
    }))
    .filter((group) => group.points.length > 0)
})

const selectedCount = computed(() => form.permissions.length)

async function load() {
  loading.value = true
  try {
    const [roles, catalog, labelMap, page] = await Promise.all([
      roleApi.list(),
      permissionApi.catalog(),
      permissionApi.labels(),
      userApi.page({ page: 1, size: 200 }),
    ])
    rows.value = roles
    groups.value = catalog
    labels.value = labelMap
    users.value = page.records
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, { roleCode: '', roleName: '', dataScope: 'MEMBER', sortNo: 0, status: 1, permissions: [] })
  keyword.value = ''
  dialogVisible.value = true
}

function openEdit(row: RoleView) {
  editingId.value = row.id
  Object.assign(form, {
    roleCode: row.roleCode,
    roleName: row.roleName,
    dataScope: row.dataScope,
    sortNo: row.sortNo,
    status: row.status,
    permissions: [...row.permissions],
  })
  keyword.value = ''
  dialogVisible.value = true
}

/** 整组勾选 / 取消，省去一一点几十个交付物权限。 */
function toggleGroup(group: PermissionGroup, checked: boolean) {
  const codes = group.points.map((point) => point.code)
  if (checked) {
    form.permissions = [...new Set([...form.permissions, ...codes])]
  } else {
    form.permissions = form.permissions.filter((code) => !codes.includes(code))
  }
}

function groupChecked(group: PermissionGroup) {
  return group.points.every((point) => form.permissions.includes(point.code))
}

async function submit() {
  if (!form.roleCode || !form.roleName) {
    ElMessage.warning('角色编码与名称必填')
    return
  }
  if (editingId.value == null) {
    await roleApi.create(form)
  } else {
    await roleApi.update(editingId.value, form)
  }
  ElMessage.success('已保存')
  dialogVisible.value = false
  await load()
}

async function remove(row: RoleView) {
  await ElMessageBox.confirm(`确定删除角色 ${row.roleName}？`, '提示', { type: 'warning' })
  await roleApi.remove(row.id)
  ElMessage.success('已删除')
  await load()
}

/* ------------------------------ 只读穿透树 ------------------------------ */
const drillVisible = ref(false)
const drillRole = ref<RoleView | null>(null)

/**
 * 穿透树里的用户：/system/users 分页结果不带角色信息，
 * 打开抽屉时按 roleIds 逐个查一次，避免为了展示拉全量授权关系。
 */
const roleUsers = ref<SysUser[]>([])

async function loadRoleUsers(role: RoleView) {
  const matched: SysUser[] = []
  for (const user of users.value) {
    const ids = await userApi.roleIds(user.id)
    if (ids.includes(role.id)) {
      matched.push(user)
    }
  }
  roleUsers.value = matched
}

/**
 * 穿透树：角色下面分两支——用户、权限。
 * 权限不挂在用户下面：角色没有任何用户时也要能看到它授了哪些权限。
 */
const drillTree = computed(() => {
  if (!drillRole.value) {
    return []
  }
  const role = drillRole.value
  const permissions = role.permissions.includes('*')
    ? [{ code: '*', label: '全部权限' }]
    : role.permissions.map((code) => ({ code, label: labelOf(code) }))
  return [
    {
      id: `role-${role.id}`,
      label: `角色：${role.roleName}（${role.roleCode}）`,
      kind: '角色',
      children: [
        {
          id: `users-${role.id}`,
          label: `已授权用户（${roleUsers.value.length}）`,
          kind: '分组',
          children: roleUsers.value.map((user) => ({
            id: `user-${user.id}`,
            label: `${user.displayName}（${user.username}）`,
            kind: '用户',
            children: [],
          })),
        },
        {
          id: `perms-${role.id}`,
          label: `权限（${permissions.length}）`,
          kind: '分组',
          children: permissions.map((point) => ({
            id: `perm-${role.id}-${point.code}`,
            label: point.label,
            kind: '权限',
            code: point.code,
            children: [],
          })),
        },
      ],
    },
  ]
})

async function openDrill(row: RoleView) {
  drillRole.value = row
  drillVisible.value = true
  await loadRoleUsers(row)
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div class="page-head-main">
        <h1 class="page-title">角色权限</h1>
        <p class="page-desc">
          权限点已中文化并细化到「单份交付物 × 查看 / 编制 / 审批」。点「穿透」可查看该角色下的用户与权限。
        </p>
      </div>
      <div class="page-actions">
        <el-button type="primary" @click="openCreate">新建角色</el-button>
      </div>
    </div>

    <div class="card card-flush">
      <el-table v-loading="loading" :data="rows">
      <el-table-column prop="roleCode" label="编码" width="140" />
      <el-table-column prop="roleName" label="角色名称" min-width="180" />
      <el-table-column prop="dataScope" label="数据范围" width="120">
        <template #default="{ row }">
          {{ row.dataScope === 'ALL' ? '全部项目' : '参与项目' }}
        </template>
      </el-table-column>
      <el-table-column label="权限" min-width="260">
        <template #default="{ row }">
          <el-tag v-if="row.permissions.includes('*')" size="small" type="danger">全部权限</el-tag>
          <span v-else class="muted">{{ row.permissions.length }} 项</span>
        </template>
      </el-table-column>
      <el-table-column prop="sortNo" label="排序" width="80" />
      <el-table-column label="操作" width="200" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link type="info" @click="openDrill(row)">穿透</el-button>
          <el-button link type="danger" :disabled="row.roleCode === 'admin'" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId == null ? '新建角色' : '编辑角色'" width="860px">
      <el-form :model="form" label-width="96px">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="角色编码" required>
              <el-input v-model="form.roleCode" :disabled="editingId != null" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="角色名称" required>
              <el-input v-model="form.roleName" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="数据范围">
              <el-radio-group v-model="form.dataScope">
                <el-radio value="ALL">全部项目</el-radio>
                <el-radio value="MEMBER">参与项目</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :span="6">
            <el-form-item label="排序">
              <el-input-number v-model="form.sortNo" :min="0" />
            </el-form-item>
          </el-col>
          <el-col :span="6">
            <el-form-item label="状态">
              <el-switch v-model="form.status" :active-value="1" :inactive-value="0" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="权限点">
          <div class="perm-panel">
            <div class="perm-head">
              <el-input v-model="keyword" placeholder="搜索权限名称 / 权限码" clearable size="small"
                        style="width: 240px" />
              <span class="muted">已选 {{ selectedCount }} 项</span>
            </div>
            <el-collapse v-model="openedGroups">
              <el-collapse-item v-for="group in filteredGroups" :key="group.name" :name="group.name">
                <template #title>
                  <div class="group-title">
                    <el-checkbox :model-value="groupChecked(group)" size="small"
                                 @click.stop
                                 @change="(value: boolean) => toggleGroup(group, value)">
                      全选
                    </el-checkbox>
                    <span>{{ group.name }}</span>
                    <span class="muted">（{{ group.points.length }}）</span>
                  </div>
                </template>
                <el-checkbox-group v-model="form.permissions" size="small">
                  <el-checkbox v-for="point in group.points" :key="point.code" :value="point.code">
                    {{ point.label }}
                  </el-checkbox>
                </el-checkbox-group>
              </el-collapse-item>
            </el-collapse>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 只读穿透：用户 → 角色 → 权限 -->
    <el-dialog v-model="drillVisible" title="权限穿透（只读）" width="680px">
      <p class="muted" style="margin-top: 0">
        用户经角色获得权限。此处只读展示，修改请回到「编辑」调整该角色的权限点。
      </p>
      <el-tree :data="drillTree" node-key="id" default-expand-all :expand-on-click-node="false">
        <template #default="{ data }">
          <span class="tree-line">
            <el-tag size="small" effect="plain"
                    :type="data.kind === '角色' ? 'danger'
                      : data.kind === '用户' ? 'primary'
                      : data.kind === '权限' ? 'success' : 'info'">
              {{ data.kind }}
            </el-tag>
            <span>{{ data.label }}</span>
            <span v-if="data.code" class="muted mono">{{ data.code }}</span>
          </span>
        </template>
      </el-tree>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.perm-panel {
  width: 100%;
  max-height: 380px;
  overflow: auto;
  padding: 8px 12px;
  border: 1px solid var(--apqp-border);
  border-radius: var(--apqp-radius);
}

.perm-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.group-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 600;
}

:deep(.el-checkbox) {
  width: 260px;
  margin-right: 8px;
}

.tree-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}

.mono {
  font-family: Consolas, 'Courier New', monospace;
  font-size: 12px;
}
</style>
