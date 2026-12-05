<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { MEMBER_ROLES, projectApi, type ProjectMemberItem, type UserCandidate } from '@/api/project'
import { useProjectStore } from '@/stores/project'
import { useUserStore } from '@/stores/user'

/**
 * 项目成员维护。
 *
 * 「成员」是数据隔离的依据：角色的 data_scope 为 MEMBER 的账号只能看到
 * 自己参与的项目，所以这里的增删直接决定谁能看到该项目的工序、FMEA、交付物。
 * 只有项目经理或管理员能改，普通成员只能看。
 */
const projectStore = useProjectStore()
const userStore = useUserStore()
const rows = ref<ProjectMemberItem[]>([])
const users = ref<UserCandidate[]>([])
const loading = ref(false)
const candidateLoadFailed = ref(false)
const dialogVisible = ref(false)
const saving = ref(false)

const form = reactive({
  userId: null as string | null,
  memberRole: '成员' as string,
})

const projectId = computed(() => projectStore.currentId)
const currentProject = computed(() => projectStore.current)
/** 本人是否为本项目项目经理（成员列表加载后才能判断） */
const selfIsManager = computed(() => rows.value.some(
  (row) => row.userId === userStore.profile?.id && row.memberRole === '项目经理',
))
/**
 * 能否维护成员：最终以后端候选接口的探测结果为准。
 * 后端 requireProjectAdmin 按「项目经理 或 data_scope=ALL」判定，不是 project.manage，
 * 所以先用本地已知信息乐观判断，探测结果到达后覆盖。
 */
const serverCanManage = ref<boolean | null>(null)
const canManageMembers = computed(() => serverCanManage.value ?? (
  userStore.isAdmin || userStore.hasPermission('project.manage') || selfIsManager.value
))

const userOptions = computed(() => {
  const taken = new Set(rows.value.map((row) => row.userId))
  return users.value
    .filter((user) => !taken.has(user.id))
    .map((user) => ({ value: user.id, label: `${user.displayName}（${user.username}）` }))
})

const managerCount = computed(
  () => rows.value.filter((row) => row.memberRole === '项目经理').length,
)

async function load() {
  if (!projectId.value) {
    rows.value = []
    return
  }
  loading.value = true
  try {
    rows.value = await projectApi.members(projectId.value)
  } finally {
    loading.value = false
  }
}

async function loadUsers() {
  if (!projectId.value) {
    users.value = []
    serverCanManage.value = null
    candidateLoadFailed.value = false
    return
  }
  try {
    // 候选接口本身就是权限探测：200 代表后端认可当前账号可维护成员
    users.value = await projectApi.candidateUsers(projectId.value)
    serverCanManage.value = true
    candidateLoadFailed.value = false
  } catch {
    // 不回退到完整用户管理列表，候选接口由后端按项目管理权限授权。
    users.value = []
    serverCanManage.value = false
    candidateLoadFailed.value = true
  }
}

function openAdd() {
  form.userId = null
  form.memberRole = '成员'
  dialogVisible.value = true
}

async function submit() {
  if (!projectId.value) return
  if (!form.userId) {
    ElMessage.warning('请选择用户')
    return
  }
  saving.value = true
  try {
    await projectApi.addMember(projectId.value, form.userId, form.memberRole)
    ElMessage.success('已加入项目')
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function changeRole(row: ProjectMemberItem, role: string) {
  if (!projectId.value) return
  try {
    await projectApi.updateMemberRole(projectId.value, row.userId, role)
    ElMessage.success('角色已更新')
    await load()
  } catch {
    // 403 时同步收敛按钮状态，避免继续展示不可用的操作
    await load()
    await loadUsers()
  }
}

async function remove(row: ProjectMemberItem) {
  if (!projectId.value) return
  try {
    await ElMessageBox.confirm(
      `确定把「${row.displayName}」移出项目？移出后该账号将看不到本项目的数据。`,
      '移除成员',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await projectApi.removeMember(projectId.value, row.userId)
  ElMessage.success('已移除')
  await load()
}

onMounted(async () => {
  await load()
  await loadUsers()
})

watch(projectId, async () => {
  serverCanManage.value = null
  await load()
  await loadUsers()
})
</script>

<template>
  <div class="page">
    <header class="page-head">
      <div>
        <h2>项目成员</h2>
        <p class="muted">
          成员决定数据可见范围：角色的 data_scope 为 MEMBER 时，只能看到自己参与的项目。
          已通过门径的审批记录不因移出成员而改变。
        </p>
      </div>
      <div class="head-actions">
        <el-tag type="info" effect="plain">{{ currentProject?.name ?? '未选择项目' }}</el-tag>
        <el-button v-if="canManageMembers" type="primary"
                   :disabled="!projectId || candidateLoadFailed || !userOptions.length"
                   @click="openAdd">添加成员</el-button>
      </div>
    </header>

    <el-alert v-if="managerCount === 0 && rows.length > 0" type="warning" :closable="false" show-icon
              title="本项目没有项目经理，只有管理员能维护成员" style="margin-bottom: 12px" />
    <el-alert v-if="candidateLoadFailed" type="info" :closable="false" show-icon
              title="无法加载候选用户：当前账号不是本项目项目经理、也没有跨项目视角，或网络异常。"
              style="margin-bottom: 12px" />

    <el-table v-loading="loading" :data="rows" size="default" border>
      <el-table-column label="姓名" min-width="140">
        <template #default="{ row }">{{ row.displayName }}</template>
      </el-table-column>
      <el-table-column label="登录名" min-width="140">
        <template #default="{ row }">{{ row.username ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="部门" min-width="140">
        <template #default="{ row }">{{ row.deptName ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="项目角色" width="200">
        <template #default="{ row }">
          <el-select :model-value="row.memberRole" size="small" :disabled="!canManageMembers"
                     @change="(value: string) => changeRole(row, value)">
            <el-option v-for="role in MEMBER_ROLES" :key="role" :label="role" :value="role" />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column v-if="canManageMembers" label="操作" width="100" align="right">
        <template #default="{ row }">
          <el-button link type="danger" size="small" @click="remove(row)">移除</el-button>
        </template>
      </el-table-column>
      <template #empty>
        <span class="muted">还没有成员。项目创建后应至少指定一名项目经理。</span>
      </template>
    </el-table>

    <el-dialog v-model="dialogVisible" title="添加项目成员" width="420px">
      <el-form label-width="88px">
        <el-form-item label="用户">
          <el-select v-model="form.userId" filterable placeholder="选择用户" style="width: 100%">
            <el-option v-for="option in userOptions" :key="option.value"
                       :label="option.label" :value="option.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="项目角色">
          <el-select v-model="form.memberRole" style="width: 100%">
            <el-option v-for="role in MEMBER_ROLES" :key="role" :label="role" :value="role" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.page-head h2 {
  margin: 0 0 6px;
  font-size: 20px;
}

.muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
  margin: 0;
  line-height: 1.6;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}
</style>
