import { get, post, put, del } from './http'

export interface UserProfile {
  id: string
  username: string
  displayName: string
  deptId: string | null
  deptName: string | null
  status: number
  roles: string[]
  permissions: string[]
}

export interface LoginResult {
  tokenName: string
  tokenValue: string
  user: UserProfile
  roles: string[]
  permissions: string[]
  /** 初始/重置密码未修改时为 true，前端必须先跳转改密 */
  mustChangePassword: boolean
}

export interface PageResult<T> {
  total: number
  page: number
  size: number
  records: T[]
}

export interface SysUser {
  id: string
  username: string
  displayName: string
  deptId: string | null
  email: string | null
  phone: string | null
  status: number
  lastLoginAt: string | null
}

/** 部门（平级结构）：不再有上下级，改为关联「分管副总」。 */
export interface DeptNode {
  id: string
  deptCode: string
  deptName: string
  leader: string | null
  /** 分管副总用户 id */
  vpUserId: string | null
  /** 分管副总姓名（快照，列表直接用） */
  vpName: string | null
  sortNo: number
  status: number
}

export interface RoleView {
  id: string
  roleCode: string
  roleName: string
  dataScope: string
  sortNo: number
  status: number
  permissions: string[]
}

export const authApi = {
  login: (username: string, password: string) =>
    post<LoginResult>('/auth/login', { username, password }),
  logout: () => post<void>('/auth/logout'),
  me: () => get<UserProfile>('/auth/me'),
  changePassword: (oldPassword: string, newPassword: string) =>
    post<void>('/auth/password', { oldPassword, newPassword }),
}

export const userApi = {
  page: (params: { page: number; size: number; keyword?: string; deptId?: string | null; status?: number | null }) =>
    get<PageResult<SysUser>>('/system/users', { params }),
  detail: (id: string) => get<SysUser>(`/system/users/${id}`),
  roleIds: (id: string) => get<string[]>(`/system/users/${id}/roles`),
  create: (body: unknown) => post<string>('/system/users', body),
  update: (id: string, body: unknown) => put<string>(`/system/users/${id}`, body),
  resetPassword: (id: string, password: string) =>
    post<void>(`/system/users/${id}/reset-password`, { password }),
  remove: (id: string) => del<void>(`/system/users/${id}`),
}

export const deptApi = {
  tree: () => get<DeptNode[]>('/system/depts/list'),
  create: (body: unknown) => post<string>('/system/depts', body),
  update: (id: string, body: unknown) => put<string>(`/system/depts/${id}`, body),
  remove: (id: string) => del<void>(`/system/depts/${id}`),
}

export interface PermissionPoint {
  code: string
  label: string
}

export interface PermissionGroup {
  name: string
  points: PermissionPoint[]
}

/** 权限点目录与中文标签（后端按表单模板动态生成，交付物权限细化到单份）。 */
export const permissionApi = {
  catalog: () => get<PermissionGroup[]>('/permissions'),
  labels: () => get<Record<string, string>>('/permissions/labels'),
}

export const roleApi = {
  list: () => get<RoleView[]>('/system/roles'),
  create: (body: unknown) => post<string>('/system/roles', body),
  update: (id: string, body: unknown) => put<string>(`/system/roles/${id}`, body),
  remove: (id: string) => del<void>(`/system/roles/${id}`),
}

/** 系统管理 → AI 配置；密钥只返回掩码。 */
export type AiProvider = 'OPENAI_COMPATIBLE' | 'OLLAMA'

export interface AiConfigView {
  provider: AiProvider
  enabled: boolean
  baseUrl: string
  model: string
  apiKeyConfigured: boolean
  apiKeyMasked: string | null
  ollamaApiKeyConfigured: boolean
  ollamaApiKeyMasked: string | null
  timeoutSeconds: number
  maxTokens: number
  updatedBy: string | null
  updatedAt: string | null
}

export interface AiConfigPayload {
  provider: AiProvider
  enabled: boolean
  baseUrl: string
  model: string
  /** 云端 API Key 留空表示保留；clearApiKey=true 时清除 */
  apiKey?: string
  clearApiKey: boolean
  /** Ollama 认证代理 Key 留空表示保留；与云端 Key 分开保存 */
  ollamaApiKey?: string
  clearOllamaApiKey: boolean
  timeoutSeconds: number
  maxTokens: number
}

export interface AiConfigTestResult {
  ok: boolean
  provider: AiProvider
  model: string
  latencyMs: number
  message: string
}

export const aiConfigApi = {
  get: () => get<AiConfigView>('/system/ai-config'),
  save: (body: AiConfigPayload) => put<AiConfigView>('/system/ai-config', body),
  test: () => post<AiConfigTestResult>('/system/ai-config/test', undefined, { timeout: 240_000 }),
}
