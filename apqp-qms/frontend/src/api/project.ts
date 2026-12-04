import { del, get, post, put } from './http'

export interface ProjectItem {
  id: string
  code: string
  name: string
  customer: string | null
  partNo: string | null
  productName: string | null
  owner: string | null
  status: string
  startDate: string | null
  hidden: boolean
}

export interface ProjectCreateRequest {
  code: string
  name: string
  customer?: string
  partNo?: string
  productName?: string
  owner?: string
  startDate?: string
}

/** 项目成员：memberRole 取 项目经理 / 成员 / 只读。 */
export interface ProjectMemberItem {
  id: string
  userId: string
  username: string | null
  displayName: string
  deptName: string | null
  memberRole: string
}

export interface UserCandidate {
  id: string
  username: string
  displayName: string
  deptName: string | null
}

export const projectApi = {
  list: (params?: { keyword?: string; includeHidden?: boolean }) =>
    get<ProjectItem[]>('/projects', { params }),

  create: (body: ProjectCreateRequest) => post<string>('/projects', body),

  remove: (id: string) => del<void>(`/projects/${id}`),

  forceDeletePreview: (id: string) =>
    get<ProjectForceDeletePreview>(`/projects/${id}/force-delete/preview`),

  forceDelete: (id: string, confirmCode: string, reason?: string) =>
    post<ProjectForceDeleteResult>(`/projects/${id}/force-delete`, { confirmCode, reason }),

  setVisibility: (id: string, hidden: boolean) =>
    put<void>(`/projects/${id}/visibility`, { hidden }),

  members: (projectId: string) => get<ProjectMemberItem[]>(`/projects/${projectId}/members`),

  /** 候选用户；非项目经理/管理员会 403。silent：调用方用它探测成员管理权限，不弹全局错误 */
  candidateUsers: (projectId: string, keyword?: string) =>
    get<UserCandidate[]>(`/projects/${projectId}/candidate-users`, { params: { keyword }, silent: true }),

  addMember: (projectId: string, userId: string, memberRole: string) =>
    post<string>(`/projects/${projectId}/members`, { userId, memberRole }),

  updateMemberRole: (projectId: string, userId: string, memberRole: string) =>
    put<void>(`/projects/${projectId}/members/${userId}`, { memberRole }),

  removeMember: (projectId: string, userId: string) =>
    del<void>(`/projects/${projectId}/members/${userId}`),
}

export const MEMBER_ROLES = ['项目经理', '成员', '只读'] as const

/** 演示数据体检结果；仅管理员可读取。 */
export interface DemoDataInspect {
  exists: boolean
  projectId: string | null
  code: string
  name: string | null
  used: boolean
  reasons: string[]
  counts: Record<string, number>
}

export interface DemoDataCleanResult {
  dryRun: boolean
  deleted: boolean
  totalDeleted: number
  deletedCounts: Record<string, number>
  warnings: string[]
}

/** 管理员受控强删预览：逐表数量，不含系统级共享数据。 */
export interface ProjectForceDeletePreview {
  projectId: string
  code: string
  name: string | null
  businessStarted: number
  counts: Record<string, number>
  total: number
}

export interface ProjectForceDeleteResult {
  projectId: string
  code: string
  name: string | null
  totalDeleted: number
  deletedCounts: Record<string, number>
  auditId: string
}

export const demoDataApi = {
  inspect: () => get<DemoDataInspect>('/admin/demo-data/inspect', { silent: true }),
  clean: (confirmCode: string | null, dryRun: boolean, force = false) =>
    post<DemoDataCleanResult>('/admin/demo-data/clean', { confirmCode, dryRun, force }),
}
