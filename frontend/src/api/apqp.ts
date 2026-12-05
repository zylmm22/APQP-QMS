import { get, post, put, TOKEN_KEY } from './http'

export type DeliverableStatus = '未开始' | '编制中' | '待审批' | '已批准' | '已退回'

/** 表单字段定义（后端 FormSchema.Field） */
export interface FormField {
  k: string
  label: string
  /** text / textarea / date / number / select */
  type?: string
  /** 栅格宽度：12 整行、6 半行、4 三分之一 */
  span?: number
  required?: boolean
  hint?: string
  placeholder?: string
  defaultValue?: string
  options?: string[]
}

export interface FormColumn {
  k: string
  label: string
  width?: number
  type?: string
  options?: string[]
  hint?: string
  /** 固定列：表格预先印好的内容，只读，且不计入「该行是否已填」 */
  fixed?: boolean
  /** 预置文本列：给了一个可改的基线值，同样不计入「该行是否已填」 */
  prefilled?: boolean
}

export interface FormSection {
  key: string
  title: string
  type: 'fields' | 'table'
  fields?: FormField[]
  columns?: FormColumn[]
  rows?: number
  /** 清单类表单的标准条目，用户只做判定 */
  defaultRows?: Array<Record<string, string>>
  /** 每一行都必须判定 */
  requireAllRows?: boolean
  /** 行数锁定：标准清单不允许增删行 */
  lockRows?: boolean
  required?: boolean
  hint?: string
}

export interface FormSchema {
  code: string
  name: string
  rev: string
  standard?: string
  purpose?: string
  module?: { key: string; arg?: string; label: string; path: string } | null
  sections: FormSection[]
  sign?: boolean
  /** 签署角色，默认 编制 / 审核 / 批准 */
  signRoles?: string[]
}

/** 表单数据：与后端 FormDataBinder 的 data_json 同构 */
export interface FormData {
  fields: Record<string, string>
  tables: Record<string, Array<Record<string, string>>>
  sign: Record<string, string>
  /** 最近一次工具同步的来源与时间（普通保存会保留） */
  _sync?: {
    provider?: string
    label?: string
    at?: string
    mode?: string
    cells?: number
    sourceIds?: string[]
  }
}

/** 交付物 ↔ 工具联动预览 */
export interface SyncPreview {
  code: string
  name: string
  provider: string
  providerLabel: string
  available: boolean
  sourceUpdatedAt: string | null
  syncAt: string | null
  stale: boolean
  total: number
  fillable: number
  overwrite: number
  notes: string[]
  sample: Array<{
    section: string
    row: number | null
    column: string
    label: string
    value: string
    willWrite: boolean
  }>
  push: boolean
  pullSupported: boolean
}

export interface SyncResult {
  applied: number
  skipped: number
  mode?: string
  provider?: string
  at?: string
  message: string
}

export interface MsaPushResult {
  created: number
  updated: number
  completed: number
  skipped: number
  messages: string[]
  statusSynced?: number
  message: string
}

export interface Deliverable {
  id: string
  code: string
  name: string
  owner: string | null
  isRequired: number
  status: DeliverableStatus
  version: string
  content: string | null
  data: FormData | null
  formRev: string | null
  formAvailable: boolean
  filled: number
  requiredTotal: number
  percent: number
  missing: string[]
  submittedBy: string | null
  submittedAt: string | null
  approvedBy: string | null
  approvedAt: string | null
  rejectedBy: string | null
  rejectedAt: string | null
  rejectReason: string | null
}

export interface StageView {
  id: string
  phase: number
  name: string
  objective: string | null
  status: string
  gateStatus: string
  gateReviewer: string | null
  gateReviewedAt: string | null
  gateComment: string | null
  totalCount: number
  approvedCount: number
  requiredCount: number
  requiredApprovedCount: number
  gateReady: boolean
  deliverables: Deliverable[]
}

export interface ProjectOverview {
  projectId: string
  currentPhase: number
  overallProgress: number
  totalDeliverables: number
  approvedDeliverables: number
  pendingReviewDeliverables: number
  stages: StageView[]
}

export interface DeliverableDetail {
  deliverable: Deliverable
  schema: FormSchema | null
}

export interface DeliverableSaveRequest {
  name?: string
  owner?: string
  content?: string
  fields?: Record<string, string>
  tables?: Record<string, Array<Record<string, string>>>
  sign?: Record<string, string>
}

/**
 * 带登录态的下载：window.open 不会带 satoken，只能 fetch 成 Blob 再触发下载。
 * 文件名优先用后端 Content-Disposition 里的（已 URL 编码），取不到就回退到编号。
 */
export async function downloadBlob(url: string, fallbackName: string): Promise<string> {
  const token = localStorage.getItem(TOKEN_KEY) ?? ''
  const response = await fetch(url, { headers: { satoken: token } })
  if (!response.ok) {
    const text = await response.text()
    throw new Error(text.slice(0, 200) || `HTTP ${response.status}`)
  }
  const blob = await response.blob()
  const disposition = response.headers.get('content-disposition') ?? ''
  const matched = /filename\*=UTF-8''([^;]+)/i.exec(disposition)
  const filename = matched ? decodeURIComponent(matched[1]) : fallbackName
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = filename
  link.click()
  URL.revokeObjectURL(link.href)
  return filename
}

export const apqpApi = {
  overview: (projectId: string) => get<ProjectOverview>(`/apqp/projects/${projectId}/overview`),
  detail: (id: string) => get<DeliverableDetail>(`/apqp/deliverables/${id}`),
  forms: () => get<FormSchema[]>('/apqp/forms'),
  updateDeliverable: (id: string, body: DeliverableSaveRequest) =>
    put<void>(`/apqp/deliverables/${id}`, body),
  submit: (id: string) => post<void>(`/apqp/deliverables/${id}/submit`),
  approve: (id: string) => post<void>(`/apqp/deliverables/${id}/approve`),
  reject: (id: string, reason: string) => post<void>(`/apqp/deliverables/${id}/reject`, { reason }),
  review: (stageId: string, decision: '已通过' | '已退回', comment?: string) =>
    post<StageView>(`/apqp/stages/${stageId}/review`, { decision, comment }),
  exportDeliverable: (id: string, format: 'docx' | 'xlsx', code: string) =>
    downloadBlob(`/api/apqp/deliverables/${id}/export?format=${format}`, `${code}.${format}`),
  /** 工具 → 交付物：同步预览 */
  syncPreview: (id: string) => get<SyncPreview>(`/apqp/deliverables/${id}/sync-preview`),
  /** 工具 → 交付物：执行同步（fill 只填空 / overwrite 覆盖） */
  syncDeliverable: (id: string, mode: 'fill' | 'overwrite' = 'fill') =>
    post<SyncResult>(`/apqp/deliverables/${id}/sync?mode=${mode}`),
  /** P3-09 → MSA 模块：下发计划并回填状态 */
  pushMsaPlan: (id: string) => post<MsaPushResult>(`/apqp/deliverables/${id}/push-msa-plan`),
}
