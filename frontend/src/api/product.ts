import { del, get, post, put } from './http'

export type ProductNodeType = '系统' | '子系统' | '零件' | '特性'

export interface ProductNode {
  id: string
  projectId: string
  parentId: string | null
  nodeType: ProductNodeType
  code: string | null
  name: string
  seq: number
  spec: string | null
  material: string | null
  qty: string | null
  isSpecial: number
  specialSymbol: string | null
  remark: string | null
  children: ProductNode[]
}

export interface ProductNodePayload {
  projectId: string
  parentId: string | null
  nodeType: ProductNodeType
  code?: string
  name: string
  seq?: number
  spec?: string
  material?: string
  qty?: number | null
  isSpecial?: number
  specialSymbol?: string
  remark?: string
}

export interface ProductStructureImage {
  imageData: string | null
  imageWidth: number | null
  imageHeight: number | null
}

export interface ProductStructureNodePayload {
  name: string
  nodeType: ProductNodeType
  parentIndex: number | null
  code?: string
  spec?: string
  material?: string
  qty?: number | null
  isSpecial?: number
  specialSymbol?: string
  remark?: string
}

export const productApi = {
  tree: (projectId: string) => get<ProductNode[]>('/product/tree', { params: { projectId } }),
  image: (projectId: string) => get<ProductStructureImage | null>('/product/image', { params: { projectId } }),
  saveImage: (projectId: string, body: { imageData: string; width?: number; height?: number }) =>
    put<void>(`/product/image?projectId=${projectId}`, body),
  clearImage: (projectId: string) => del<void>(`/product/image?projectId=${projectId}`),
  create: (payload: ProductNodePayload) => post<string>('/product/nodes', payload),
  createBulk: (projectId: string, nodes: ProductStructureNodePayload[], replaceExisting = false) =>
    post<{ created: number; skipped: number; messages: string[] }>(
      `/product/nodes/bulk?replaceExisting=${replaceExisting}`,
      { projectId, nodes }, { timeout: 60_000 }),
  update: (id: string, payload: ProductNodePayload) => put<void>(`/product/nodes/${id}`, payload),
  remove: (id: string) => del<void>(`/product/nodes/${id}`),
}
