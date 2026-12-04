import { del, get, patch, post, put } from './http'

export type PfdMode = 'INITIAL' | 'PROCESS'
export type StepType = '加工' | '制造' | '检验' | '搬运' | '暂存'

export interface PfdFlow {
  id: string
  projectId: string
  code: string | null
  name: string
  pfdMode: PfdMode
  version: string
  status: string
  description: string | null
  publishedAt: string | null
  publishedBy: string | null
  /** 截图底图（列表不带，按需调 image()） */
  imageData?: string | null
  imageWidth?: number | null
  imageHeight?: number | null
}

export interface PfdStep {
  id: string
  flowId: string
  parentStepId: string | null
  stepNo: string
  name: string
  stepType: StepType
  seq: number
  materialName: string | null
  equipment: string | null
  measurementEquipment: string | null
  fixture: string | null
  inputDesc: string | null
  outputDesc: string | null
  productChar: string | null
  processChar: string | null
  specialSymbol: string | null
  keyChar: string | null
  controlMethod: string | null
  posX: number
  posY: number
  status: string
  remark: string | null
}

export interface PfdLink {
  id: string
  flowId: string
  sourceStepId: string
  targetStepId: string
  label: string | null
}

export interface PfdCanvas {
  flow: PfdFlow
  steps: PfdStep[]
  links: PfdLink[]
}

export interface FlowPayload {
  projectId: string
  code?: string
  name: string
  pfdMode: PfdMode
  description?: string
}

export interface StepPayload {
  stepNo?: string
  name: string
  stepType: StepType
  /** 与读取侧保持一致：后端 Long 序列化成字符串，19 位雪花号超出 JS 安全整数范围 */
  parentStepId?: string | null
  materialName?: string
  equipment?: string
  measurementEquipment?: string
  fixture?: string
  inputDesc?: string
  outputDesc?: string
  productChar?: string
  processChar?: string
  specialSymbol?: string
  keyChar?: string
  controlMethod?: string
  posX?: number
  posY?: number
  status?: string
  remark?: string
}

export const pfdApi = {
  flows: (projectId: string, mode: PfdMode) =>
    get<PfdFlow[]>('/pfd/flows', { params: { projectId, mode } }),
  canvas: (flowId: string) => get<PfdCanvas>(`/pfd/flows/${flowId}/canvas`),
  createFlow: (payload: FlowPayload) => post<string>('/pfd/flows', payload),
  updateFlow: (id: string, payload: FlowPayload) => put<void>(`/pfd/flows/${id}`, payload),
  publishFlow: (id: string) => post<void>(`/pfd/flows/${id}/publish`),
  withdrawFlow: (id: string) => post<void>(`/pfd/flows/${id}/withdraw`),
  createStep: (flowId: string, payload: StepPayload) =>
    post<PfdStep>(`/pfd/flows/${flowId}/steps`, payload),
  updateStep: (id: string, payload: StepPayload) => put<void>(`/pfd/steps/${id}`, payload),
  moveStep: (id: string, posX: number, posY: number) =>
    patch<void>(`/pfd/steps/${id}/position`, { posX, posY }),
  deleteStep: (id: string) => del<void>(`/pfd/steps/${id}`),
  createLink: (flowId: string, sourceStepId: string, targetStepId: string) =>
    post<PfdLink>(`/pfd/flows/${flowId}/links`, { sourceStepId, targetStepId }),
  deleteLink: (id: string) => del<void>(`/pfd/links/${id}`),
  /** 截图底图：画布不返回，按需单独取 */
  image: (flowId: string) => get<PfdFlow>(`/pfd/flows/${flowId}/image`),
  saveImage: (flowId: string, body: { imageData: string; width?: number; height?: number }) =>
    put<void>(`/pfd/flows/${flowId}/image`, body),
  clearImage: (flowId: string) => del<void>(`/pfd/flows/${flowId}/image`),
  /** AI 识别确认后批量建工序与连线（坐标已是画布像素） */
  createStepsBulk: (flowId: string,
                    body: { steps: Array<{ name: string; stepType: string; posX: number; posY: number }>,
                            links: Array<[number, number]> }) =>
    post<{ steps: number; links: number; messages: string[] }>(
      `/pfd/flows/${flowId}/steps/bulk`, body, { timeout: 60_000 }),
}
