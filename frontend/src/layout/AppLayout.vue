<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  DataAnalysis,
  Document,
  Grid,
  OfficeBuilding,
  Setting,
  Share,
  User,
  Connection,
  Files,
  Flag,
  Warning,
  TrendCharts,
  Odometer,
  Box,
  ArrowDown,
  Expand,
  Fold,
} from '@element-plus/icons-vue'
import { authApi } from '@/api/system'
import { useUserStore } from '@/stores/user'
import { useProjectStore } from '@/stores/project'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const projectStore = useProjectStore()

/**
 * 窄屏把侧栏收成图标条：228px 固定宽度在 1024 以下会吃掉正文宽度，
 * 而质量工具页都是宽表，正文被挤窄比少个菜单更糟。
 * 桌面端优先，所以只做「收起」，不做移动端抽屉。
 */
const narrow = ref(false)
const sidebarCollapsed = ref(localStorage.getItem('apqp-sidebar-collapsed') === '1')
const asideCollapsed = computed(() => narrow.value || sidebarCollapsed.value)
let media: MediaQueryList | null = null
const syncNarrow = (event: MediaQueryListEvent | MediaQueryList) => {
  narrow.value = event.matches
}

function toggleSidebar() {
  sidebarCollapsed.value = !sidebarCollapsed.value
  localStorage.setItem('apqp-sidebar-collapsed', sidebarCollapsed.value ? '1' : '0')
}

/**
 * 「APQP 阶段」下的每一阶段是同一路由的不同 query，
 * 菜单 index 带 query，高亮也要带，否则点哪一项都不会亮。
 */
const activeMenu = computed(() => {
  if (route.path === '/apqp/gate') {
    return `/apqp/gate?phase=${route.query.phase ?? 1}`
  }
  return route.path
})

/** 阶段名与 AIAG 五阶段一致，菜单里直接列出，省一次页面内切换 */
const APQP_PHASES = [
  { phase: 1, name: '策划和定义项目' },
  { phase: 2, name: '产品设计和开发' },
  { phase: 3, name: '过程设计和开发' },
  { phase: 4, name: '产品和过程确认' },
  { phase: 5, name: '反馈评定和纠正措施' },
]

/** 面包屑：所属模块 + 当前页；工作台只有一级，避免「概览 / 概览」重复 */
const crumbs = computed(() => {
  const title = (route.meta.title as string | undefined) ?? ''
  if (route.path === '/dashboard') {
    return ['工作台']
  }
  if (route.path.startsWith('/system')) {
    return ['系统管理', title]
  }
  if (route.path.startsWith('/base-data')) {
    return ['基础数据', title]
  }
  if (route.path.startsWith('/tools')) {
    return ['质量工具', title]
  }
  // APQP 阶段页的标题与模块同名，只留一级
  return title === 'APQP 阶段' ? ['APQP 阶段'] : ['APQP 阶段', title]
})

const displayName = computed(() => userStore.profile?.displayName ?? '未登录')
const deptName = computed(() => userStore.profile?.deptName ?? '')
const initial = computed(() => (displayName.value || '?').slice(0, 1))
const appVersion = import.meta.env.VITE_APP_VERSION
const canAccess = (...points: string[]) => points.some((point) => userStore.hasPermission(point))
/**
 * 质量工具只按权限过滤「系统管理」：后端工具模块的 GET 接口只校验项目成员，
 * 写接口才要求 *.edit / *.approve。若用编辑权限挡整页，只读成员连查看都进不去，
 * 因此工具页对所有项目成员开放，写入口在页面内按权限禁用。
 */
const showProjectMembers = computed(() => Boolean(projectStore.currentId))
const showSystemMenu = computed(() => showProjectMembers.value || canAccess('project.manage', 'user.manage'))

const currentProjectLabel = computed(() => {
  const project = projectStore.current
  return project ? `${project.code} · ${project.name}` : '选择项目'
})

/** 顶栏切换项目：写回 store（含 localStorage），各页面 watch currentId 自行重新加载 */
function switchProject(id: string) {
  projectStore.setCurrent(id)
}

/* ------------------------------ 修改密码 ------------------------------ */
const passwordVisible = ref(false)
const passwordForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const passwordSaving = ref(false)

function openPasswordDialog() {
  passwordForm.oldPassword = ''
  passwordForm.newPassword = ''
  passwordForm.confirmPassword = ''
  passwordVisible.value = true
}

async function submitPassword() {
  if (passwordForm.newPassword.length < 8) {
    ElMessage.warning('新密码长度不能少于 8 位')
    return
  }
  if (passwordForm.newPassword !== passwordForm.confirmPassword) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  passwordSaving.value = true
  try {
    await authApi.changePassword(passwordForm.oldPassword, passwordForm.newPassword)
    passwordVisible.value = false
    ElMessage.success('密码已修改，请用新密码重新登录')
    userStore.clearSession()
    await router.push('/login')
  } finally {
    passwordSaving.value = false
  }
}

async function handleLogout() {
  try {
    await ElMessageBox.confirm('确定退出登录？', '提示', { type: 'warning' })
  } catch {
    return
  }
  await userStore.logout()
  await router.push('/login')
}

async function reloadProjects() {
  try {
    await projectStore.load()
  } catch {
    // 请求工具已提示失败，可从空态重试。
  }
}

// 每次进入布局或账号改变都刷新，不复用上一个账号或上次进入的缓存。
watch([() => userStore.token, () => userStore.profile?.id], () => {
  if (userStore.isLoggedIn) void reloadProjects()
}, { immediate: true })

// 独立交付物 URL 属于原项目，切换项目后返回新项目的阶段列表。
watch(() => projectStore.currentId, (id, previousId) => {
  if (id && previousId && id !== previousId && route.name === 'deliverable-edit') {
    void router.replace({ path: '/apqp/gate', query: route.query })
  }
})

onMounted(() => {
  media = window.matchMedia('(max-width: 1100px)')
  syncNarrow(media)
  media.addEventListener('change', syncNarrow)
})

onBeforeUnmount(() => {
  media?.removeEventListener('change', syncNarrow)
})
</script>

<template>
  <el-container class="layout">
    <el-aside :width="asideCollapsed ? 'var(--sidebar-width-collapsed)' : 'var(--sidebar-width)'"
              class="aside">
      <button v-if="!narrow" type="button" class="aside-toggle"
              :title="asideCollapsed ? '展开导航' : '收起导航'"
              :aria-label="asideCollapsed ? '展开导航' : '收起导航'"
              :aria-expanded="!asideCollapsed" @click="toggleSidebar">
        <el-icon><Expand v-if="asideCollapsed" /><Fold v-else /></el-icon>
      </button>
      <div class="brand" :class="{ 'is-narrow': asideCollapsed }">
        <span class="brand-mark">{{ asideCollapsed ? 'A' : 'APQP' }}</span>
        <span v-if="!asideCollapsed" class="brand-sub">先期产品质量策划</span>
      </div>
      <el-scrollbar class="menu-scroll">
        <!-- 颜色不写在 props 上：Element Plus 会用内联样式覆盖 CSS 变量，
             这里交给 element-plus.scss 的 --el-menu-* 映射，主题改动只改一处。 -->
        <el-menu :default-active="activeMenu" router class="menu" :collapse="asideCollapsed"
                 :collapse-transition="false">
          <el-menu-item index="/dashboard">
            <el-icon><DataAnalysis /></el-icon>
            <span>工作台</span>
          </el-menu-item>
          <el-sub-menu index="apqp">
            <template #title>
              <el-icon><Flag /></el-icon>
              <span>APQP 阶段</span>
            </template>
            <el-menu-item v-for="item in APQP_PHASES" :key="item.phase"
                          :index="`/apqp/gate?phase=${item.phase}`">
              <span class="menu-idx">P{{ item.phase }}</span>
              <span>{{ item.name }}</span>
            </el-menu-item>
          </el-sub-menu>
          <el-sub-menu index="tools">
            <template #title>
              <el-icon><Share /></el-icon>
              <span>质量工具</span>
            </template>
            <el-menu-item index="/tools/pfd">
              <el-icon><Connection /></el-icon>
              <span>工艺流程图 PFD</span>
            </el-menu-item>
            <el-menu-item index="/tools/product-tree">
              <el-icon><Files /></el-icon>
              <span>产品结构树</span>
            </el-menu-item>
            <el-menu-item index="/tools/floor-plan">
              <el-icon><Grid /></el-icon>
              <span>平面布置图</span>
            </el-menu-item>
            <el-menu-item index="/tools/fmea">
              <el-icon><Warning /></el-icon>
              <span>FMEA 工作台</span>
            </el-menu-item>
            <el-menu-item index="/tools/cp">
              <el-icon><Document /></el-icon>
              <span>控制计划 CP</span>
            </el-menu-item>
            <el-menu-item index="/tools/spc">
              <el-icon><TrendCharts /></el-icon>
              <span>SPC 过程能力</span>
            </el-menu-item>
            <el-menu-item index="/tools/msa">
              <el-icon><Odometer /></el-icon>
              <span>MSA 测量系统</span>
            </el-menu-item>
            <el-menu-item index="/tools/gauges">
              <el-icon><Odometer /></el-icon>
              <span>量具设备台账</span>
            </el-menu-item>
            <el-menu-item index="/tools/ppap">
              <el-icon><Box /></el-icon>
              <span>PPAP 提交</span>
            </el-menu-item>
          </el-sub-menu>
          <el-sub-menu index="base-data">
            <template #title>
              <el-icon><Files /></el-icon>
              <span>基础数据</span>
            </template>
            <el-menu-item index="/base-data/master">
              <el-icon><Files /></el-icon>
              <span>主数据</span>
            </el-menu-item>
            <el-menu-item index="/base-data/knowledge">
              <el-icon><Document /></el-icon>
              <span>知识库</span>
            </el-menu-item>
            <el-menu-item index="/base-data/dictionary">
              <el-icon><Connection /></el-icon>
              <span>字典库</span>
            </el-menu-item>
            <el-menu-item index="/base-data/tags">
              <el-icon><Box /></el-icon>
              <span>标签库</span>
            </el-menu-item>
          </el-sub-menu>
          <el-sub-menu v-if="showSystemMenu" index="system">
            <template #title>
              <el-icon><Setting /></el-icon>
              <span>系统管理</span>
            </template>
            <el-menu-item v-if="userStore.hasPermission('project.manage')" index="/system/projects">
              <el-icon><Files /></el-icon>
              <span>项目管理</span>
            </el-menu-item>
            <el-menu-item v-if="showProjectMembers" index="/system/project-members">
              <el-icon><User /></el-icon>
              <span>项目成员</span>
            </el-menu-item>
            <el-menu-item v-if="userStore.hasPermission('user.manage')" index="/system/users">
              <el-icon><User /></el-icon>
              <span>用户管理</span>
            </el-menu-item>
            <el-menu-item v-if="userStore.hasPermission('user.manage')" index="/system/depts">
              <el-icon><OfficeBuilding /></el-icon>
              <span>部门管理</span>
            </el-menu-item>
            <el-menu-item v-if="userStore.hasPermission('user.manage')" index="/system/roles">
              <el-icon><Share /></el-icon>
              <span>角色权限</span>
            </el-menu-item>
            <el-menu-item v-if="userStore.isAdmin" index="/system/ai-config">
              <el-icon><Connection /></el-icon>
              <span>AI 配置</span>
            </el-menu-item>
          </el-sub-menu>
        </el-menu>
      </el-scrollbar>
      <div class="aside-foot" :class="{ 'is-narrow': asideCollapsed }">
        <span class="dot" />
        <span v-if="!asideCollapsed">v{{ appVersion }}</span>
      </div>
    </el-aside>

    <el-container class="body">
      <el-header height="var(--header-height)" class="header">
        <div class="header-left">
          <el-breadcrumb separator="/">
            <el-breadcrumb-item v-for="(crumb, index) in crumbs" :key="crumb">
              <span :class="{ 'crumb-current': index === crumbs.length - 1 }">{{ crumb }}</span>
            </el-breadcrumb-item>
          </el-breadcrumb>
        </div>

        <div class="header-right">
          <!-- 全局项目切换：任一页面切换后，页面通过 watch(currentId) 重新加载 -->
          <el-dropdown trigger="click" @command="switchProject">
            <button type="button" class="project-picker" :title="currentProjectLabel">
              <span class="project-dot" />
              <span class="project-name">{{ currentProjectLabel }}</span>
              <el-icon class="project-caret"><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu class="project-menu">
                <el-dropdown-item v-for="project in projectStore.projects" :key="project.id"
                                  :command="project.id"
                                  :class="{ 'is-current': project.id === projectStore.currentId }">
                  <span class="pm-code">{{ project.code }}</span>
                  <span class="pm-name">{{ project.name }}</span>
                </el-dropdown-item>
                <el-dropdown-item v-if="!projectStore.projects.length" disabled>
                  暂无可选项目
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <div class="header-divider" />

          <el-dropdown>
            <button type="button" class="user-chip">
              <span class="avatar">{{ initial }}</span>
              <span class="user-meta">
                <span class="user-name">{{ displayName }}</span>
                <span class="user-dept">{{ deptName || '未分配部门' }}</span>
              </span>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>
                  角色：{{ userStore.roles.join(' / ') || '无' }}
                </el-dropdown-item>
                <el-dropdown-item divided @click="openPasswordDialog">修改密码</el-dropdown-item>
                <el-dropdown-item @click="handleLogout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="main">
        <!-- 无有效项目时卸载业务页，防止旧表单继续使用上一个项目的 ID。 -->
        <div v-if="route.meta.requiresProject && !projectStore.currentId" v-loading="projectStore.loading" class="page">
          <div class="card">
            <el-empty :description="projectStore.loading ? '正在加载项目' : '暂无可选项目，请新建项目或联系管理员授权'">
              <el-button v-if="userStore.hasPermission('project.manage')" type="primary"
                         @click="router.push('/system/projects')">项目管理</el-button>
              <el-button :loading="projectStore.loading" @click="reloadProjects">刷新项目</el-button>
            </el-empty>
          </div>
        </div>
        <router-view v-else v-slot="{ Component }">
          <!-- 旧页立即卸载，新页 180ms 淡入 + 4px 上移；不做离场动画，避免 out-in 的空白帧 -->
          <transition name="page-enter" mode="out-in">
            <component :is="Component"
                       :key="`${userStore.profile?.id ?? ''}:${route.meta.requiresProject ? projectStore.currentId : ''}`" />
          </transition>
        </router-view>
      </el-main>
    </el-container>

    <el-dialog v-model="passwordVisible" title="修改密码" width="420px">
      <el-form :model="passwordForm" label-width="88px">
        <el-form-item label="原密码">
          <el-input v-model="passwordForm.oldPassword" type="password" show-password
                    autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="passwordForm.newPassword" type="password" show-password
                    autocomplete="new-password" placeholder="至少 8 位" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="passwordForm.confirmPassword" type="password" show-password
                    autocomplete="new-password" />
        </el-form-item>
      </el-form>
      <p class="muted password-hint">修改成功后所有登录会话会失效，需要用新密码重新登录。</p>
      <template #footer>
        <el-button @click="passwordVisible = false">取消</el-button>
        <el-button type="primary" :loading="passwordSaving" @click="submitPassword">确认修改</el-button>
      </template>
    </el-dialog>
  </el-container>
</template>

<style scoped lang="scss">
.layout {
  height: 100%;
}

/* ------------------------------------------------------------ 侧栏 */

.aside {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  /* el-aside 默认 overflow: auto，会裁掉骑在侧栏右边界上的折叠按钮 */
  overflow: visible;
  background: var(--color-bg-sidebar);
  border-right: 1px solid var(--color-border-sidebar);
}

.aside-toggle {
  position: absolute;
  z-index: 4;
  top: var(--space-5);
  right: -12px;
  display: grid;
  place-items: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 1px solid var(--color-border-sidebar-strong);
  border-radius: 50%;
  color: var(--color-text-sidebar);
  background: var(--color-bg-sidebar-hover);
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard),
    color var(--duration-fast) var(--ease-standard);

  &:hover {
    color: var(--color-text-inverse);
    background: var(--color-bg-sidebar-active);
  }

  &:focus-visible {
    outline: 2px solid var(--color-border-focus);
    outline-offset: 2px;
  }
}

.password-hint {
  margin: 0;
  font-size: var(--font-size-xs);
  line-height: var(--line-height-relaxed);
  color: var(--color-text-tertiary);
}

.brand {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-7) var(--space-7) var(--space-6);
  border-bottom: 1px solid var(--color-border-sidebar);
}

.brand-mark {
  color: var(--color-text-inverse);
  font-size: var(--font-size-xl);
  font-weight: var(--font-weight-bold);
  letter-spacing: 3px;
}

.brand-sub {
  color: var(--color-text-sidebar-muted);
  font-size: var(--font-size-2xs);
  letter-spacing: 0.5px;
}

.menu-scroll {
  flex: 1;
  min-height: 0;
}

.menu {
  border-right: none;
  padding: var(--space-4) 0;
}

.menu-idx {
  display: inline-block;
  width: 22px;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-2xs);
  color: var(--color-text-sidebar-muted);
}

:deep(.el-menu-item),
:deep(.el-sub-menu__title) {
  height: var(--el-menu-item-height);
  line-height: var(--el-menu-item-height);
  margin: var(--space-1) var(--space-4);
  border-radius: var(--radius-md);
  font-size: var(--font-size-sm);
  transition: background-color var(--duration-fast) var(--ease-standard);
}

:deep(.el-menu-item:hover),
:deep(.el-sub-menu__title:hover) {
  background: var(--color-bg-sidebar-hover) !important;
}

:deep(.el-menu-item.is-active) {
  background: var(--color-bg-sidebar-active) !important;
  color: var(--color-text-inverse);
  font-weight: var(--font-weight-medium);
}

:deep(.el-menu-item.is-active .menu-idx) {
  color: var(--color-text-inverse);
  opacity: 0.75;
}

/* 折叠态只留图标，键盘焦点仍然可见 */
:deep(.el-menu-item:focus-visible),
:deep(.el-sub-menu__title:focus-visible) {
  outline: 2px solid var(--color-border-focus);
  outline-offset: -2px;
}

:deep(.el-sub-menu .el-menu) {
  background: transparent !important;
}

:deep(.el-sub-menu .el-menu-item) {
  min-width: 0;
  padding-left: 40px !important;
}

:deep(.el-sub-menu .el-menu-item .el-icon) {
  margin-right: 6px;
}

.aside-foot {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  padding: var(--space-5) var(--space-7);
  border-top: 1px solid var(--color-border-sidebar);
  color: var(--color-text-sidebar-muted);
  font-size: var(--font-size-2xs);
  font-variant-numeric: tabular-nums;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--color-status-online);
}

/* ------------------------------------------------------------ 顶栏 */

.body {
  min-width: 0;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-6);
  height: var(--header-height);
  padding: 0 var(--space-7);
  background: var(--color-bg-surface);
  border-bottom: 1px solid var(--color-border);
}

.header-left {
  min-width: 0;
}

:deep(.el-breadcrumb) {
  font-size: var(--font-size-xs);
  line-height: 1;
}

:deep(.el-breadcrumb__inner) {
  color: var(--color-text-tertiary);
  font-weight: var(--font-weight-regular);
}

:deep(.el-breadcrumb__separator) {
  color: var(--color-text-placeholder);
  margin: 0 var(--space-2);
}

.crumb-current {
  color: var(--color-text-primary);
  font-weight: var(--font-weight-semibold);
}

.header-right {
  display: flex;
  align-items: center;
  gap: var(--space-5);
}

.header-divider {
  width: 1px;
  height: 20px;
  background: var(--color-border);
}

.project-picker,
.user-chip {
  display: flex;
  align-items: center;
  gap: var(--space-4);
  padding: var(--space-3) var(--space-4);
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--radius-md);
  font-family: inherit;
  font-size: var(--font-size-sm);
  color: var(--color-text-secondary);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard),
    border-color var(--duration-fast) var(--ease-standard);
}

.project-picker:hover,
.user-chip:hover {
  background: var(--color-bg-subtle);
  border-color: var(--color-border);
}

.project-picker:focus-visible,
.user-chip:focus-visible {
  outline: 2px solid var(--color-border-focus);
  outline-offset: 2px;
}

.project-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--color-action-primary);
}

.project-name {
  max-width: min(260px, 22vw);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.project-caret {
  color: var(--color-text-placeholder);
  font-size: var(--font-size-xs);
}

.avatar {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--color-action-primary-soft);
  color: var(--color-action-primary);
  font-size: var(--font-size-sm);
  font-weight: var(--font-weight-semibold);
}

.user-meta {
  display: flex;
  flex-direction: column;
  line-height: var(--line-height-tight);
  text-align: left;
}

.user-name {
  font-weight: var(--font-weight-medium);
  color: var(--color-text-primary);
}

.user-dept {
  font-size: var(--font-size-2xs);
  color: var(--color-text-tertiary);
}

/* 内容区统一内边距 16 / 20 / 24；各页面的 .page 只保留宽度限制，不再叠加 padding */
.main {
  padding: var(--space-6) var(--space-7) var(--space-8);
  background: var(--color-bg-page);
  overflow: auto;
}

/* ------------------------------------------------------ 窄屏适配 */

.brand.is-narrow {
  align-items: center;
  padding: var(--space-7) 0 var(--space-6);
}

.brand.is-narrow .brand-mark {
  font-size: var(--font-size-lg);
  letter-spacing: 0;
}

.aside-foot.is-narrow {
  justify-content: center;
  padding: var(--space-5) 0;
}

:deep(.el-menu--collapse) {
  width: var(--sidebar-width-collapsed);
  padding: var(--space-4) 0;
}

:deep(.el-menu--collapse .el-menu-item),
:deep(.el-menu--collapse .el-sub-menu__title) {
  margin: var(--space-1) var(--space-4);
  padding: 0 !important;
  justify-content: center;
}

:deep(.el-menu--collapse .el-menu-item .el-icon),
:deep(.el-menu--collapse .el-sub-menu__title .el-icon) {
  margin: 0;
}

@media (max-width: 900px) {
  .header {
    padding: 0 var(--space-5);
  }

  .header-left {
    display: none;
  }

  .user-meta {
    display: none;
  }

  .project-name {
    max-width: 42vw;
  }

  .main {
    padding: var(--space-5) var(--space-5) var(--space-8);
  }
}
</style>

<!--
  下拉菜单会被 teleport 到 body，scoped 样式够不着，这里单独放一段非 scoped 的。
-->
<style lang="scss">
.project-menu .el-dropdown-menu__item {
  display: flex;
  align-items: baseline;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-6);
  font-size: var(--font-size-sm);
}

.project-menu .pm-code {
  flex: none;
  font-family: var(--font-family-mono);
  font-size: var(--font-size-xs);
  color: var(--color-text-tertiary);
  font-variant-numeric: tabular-nums;
}

.project-menu .pm-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--color-text-primary);
}

.project-menu .el-dropdown-menu__item.is-current {
  background: var(--color-action-primary-soft);
  color: var(--color-action-primary);
}

.project-menu .el-dropdown-menu__item.is-current .pm-code,
.project-menu .el-dropdown-menu__item.is-current .pm-name {
  color: var(--color-action-primary);
  font-weight: var(--font-weight-semibold);
}
</style>
