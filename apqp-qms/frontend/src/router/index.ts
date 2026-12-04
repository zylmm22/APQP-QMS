import { createRouter, createWebHistory, type RouteMeta, type RouteRecordRaw } from 'vue-router'
import { useUserStore } from '@/stores/user'

declare module 'vue-router' {
  interface RouteMeta {
    permissions?: readonly string[]
    /** 仅系统管理员角色可见；普通 `*` 权限角色不满足 */
    adminOnly?: boolean
    /** 无权限时的落点；缺省回工作台 */
    fallback?: string
  }
}

/**
 * 页面级权限只用于「整个模块都受权限保护」的入口（系统管理）。
 * 质量工具页的后端只有写接口带 @SaCheckPermission，GET 只做项目成员校验，
 * 因此这里不能用 *.edit 限制整页——否则只读成员连查看都会被挡在门外。
 */
function canAccessRoute(meta: RouteMeta, user: ReturnType<typeof useUserStore>): boolean {
  if (meta?.adminOnly && !user.isAdmin) {
    return false
  }
  return !meta?.permissions?.length || meta.permissions.some((point) => user.hasPermission(point))
}

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { public: true, title: '登录' },
  },
  {
    path: '/change-password',
    name: 'change-password',
    component: () => import('@/views/ChangePasswordView.vue'),
    meta: { title: '修改初始密码' },
  },
  {
    path: '/',
    component: () => import('@/layout/AppLayout.vue'),
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/DashboardView.vue'),
        meta: { title: '概览', requiresProject: true },
      },
      {
        path: 'apqp/gate',
        name: 'apqp-gate',
        component: () => import('@/views/tools/ApqpGateView.vue'),
        meta: { title: 'APQP 阶段', requiresProject: true },
      },
      {
        // 交付物表单独立成页：纸质表单内容多，弹窗里要来回滚动
        path: 'apqp/deliverables/:id',
        name: 'deliverable-edit',
        component: () => import('@/views/tools/DeliverableEditView.vue'),
        // URL 只含 ID；交付物可见权限仍由详情接口判断。
        meta: { title: '交付物表单', requiresProject: true },
      },
      {
        path: 'tools/pfd',
        name: 'pfd',
        component: () => import('@/views/tools/PfdView.vue'),
        meta: { title: '工艺流程图 PFD', requiresProject: true },
      },
      {
        path: 'tools/product-tree',
        name: 'product-tree',
        component: () => import('@/views/tools/ProductTreeView.vue'),
        meta: { title: '产品结构树', requiresProject: true },
      },
      {
        path: 'tools/floor-plan',
        name: 'floor-plan',
        component: () => import('@/views/tools/FloorPlanView.vue'),
        meta: { title: '平面布置图', requiresProject: true },
      },
      {
        path: 'tools/fmea',
        name: 'fmea',
        component: () => import('@/views/tools/FmeaView.vue'),
        meta: { title: 'FMEA 工作台', requiresProject: true },
      },
      {
        path: 'tools/cp',
        name: 'control-plan',
        component: () => import('@/views/tools/ControlPlanView.vue'),
        meta: { title: '控制计划 CP', requiresProject: true },
      },
      {
        path: 'tools/spc',
        name: 'spc',
        component: () => import('@/views/tools/SpcView.vue'),
        meta: { title: 'SPC 过程能力', requiresProject: true },
      },
      {
        // 临时分析：上传 Excel 直接算，不落库
        path: 'tools/spc/analyze',
        name: 'spc-analyze',
        component: () => import('@/views/tools/SpcAnalyzeView.vue'),
        meta: { title: 'SPC 临时分析' },
      },
      {
        path: 'tools/msa',
        name: 'msa',
        component: () => import('@/views/tools/MsaView.vue'),
        meta: { title: 'MSA 测量系统', requiresProject: true },
      },
      {
        path: 'tools/gauges',
        name: 'gauge-ledger',
        component: () => import('@/views/tools/GaugeLedgerView.vue'),
        meta: { title: '量具设备台账' },
      },
      {
        path: 'tools/ppap',
        name: 'ppap',
        component: () => import('@/views/tools/PpapView.vue'),
        meta: { title: 'PPAP 提交', requiresProject: true },
      },
      {
        path: 'base-data/master',
        name: 'base-data-master',
        component: () => import('@/views/BaseDataView.vue'),
        meta: { title: '主数据' },
      },
      {
        path: 'base-data/knowledge',
        name: 'base-data-knowledge',
        component: () => import('@/views/BaseDataView.vue'),
        meta: { title: '知识库' },
      },
      {
        path: 'base-data/dictionary',
        name: 'base-data-dictionary',
        component: () => import('@/views/BaseDataView.vue'),
        meta: { title: '字典库' },
      },
      {
        path: 'base-data/tags',
        name: 'base-data-tags',
        component: () => import('@/views/BaseDataView.vue'),
        meta: { title: '标签库' },
      },
      {
        path: 'system/projects',
        name: 'sys-projects',
        component: () => import('@/views/system/ProjectView.vue'),
        meta: { title: '项目管理', permissions: ['project.manage'] }
      },
      {
        // 成员决定数据可见范围，与用户/角色放在一起
        path: 'system/project-members',
        name: 'sys-project-members',
        component: () => import('@/views/system/ProjectMemberView.vue'),
        // 项目成员名单按项目可见范围授权；维护权限由成员页和后端另行校验。
        meta: { title: '项目成员', requiresProject: true },
      },
      {
        path: 'system/users',
        name: 'sys-users',
        component: () => import('@/views/system/UserView.vue'),
        meta: { title: '用户管理', permissions: ['user.manage'] }
      },
      {
        path: 'system/depts',
        name: 'sys-depts',
        component: () => import('@/views/system/DeptView.vue'),
        meta: { title: '部门管理', permissions: ['user.manage'] }
      },
      {
        path: 'system/roles',
        name: 'sys-roles',
        component: () => import('@/views/system/RoleView.vue'),
        meta: { title: '角色权限', permissions: ['user.manage'] }
      },
      {
        // 密钥配置权限只给系统管理员，不下放给普通 user.manage
        path: 'system/ai-config',
        name: 'sys-ai-config',
        component: () => import('@/views/system/AiConfigView.vue'),
        meta: { title: 'AI 配置', adminOnly: true }
      },
    ],
  },
  { path: '/:pathMatch(.*)*', redirect: '/dashboard' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach(async (to) => {
  const userStore = useUserStore()
  document.title = to.meta.title ? `${to.meta.title} · APQP` : 'APQP 质量管理系统'

  if (to.meta.public) {
    return true
  }
  if (!userStore.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (userStore.mustChangePassword && to.path !== '/change-password') {
    return { path: '/change-password' }
  }
  if (!userStore.mustChangePassword && to.path === '/change-password') {
    return { path: '/dashboard' }
  }
  if (!userStore.profile) {
    try {
      await userStore.loadProfile()
    } catch {
      return { path: '/login' }
    }
  }

  if (!userStore.isLoggedIn || !userStore.profile) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (!canAccessRoute(to.meta, userStore)) {
    const fallback = to.meta.fallback ?? '/dashboard'
    // 目标页若无权限且落点就是自身，避免自跳循环
    return fallback === to.path ? false : { path: fallback, replace: true }
  }
  return true
})

export default router
