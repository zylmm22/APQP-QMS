import { del, get, post, put } from './http'

export type BaseDataType =
  | 'PRODUCT'
  | 'PROCESS_STEP'
  | 'WORK_ELEMENT'
  | 'FUNCTION'
  | 'FAILURE'
  | 'MEASURE'
  | 'DICT_CATEGORY'
  | 'DICT_ITEM'
  | 'TAG_CATEGORY'
  | 'TAG_ITEM'

export interface BaseDataItem {
  id: string
  dataType: BaseDataType
  parentId: string | null
  code: string | null
  name: string
  description: string | null
  category: string | null
  subCategory: string | null
  tags: string | null
  color: string | null
  sortOrder: number
  systemLocked: number
  enabled: number
  createdBy: string | null
  createdAt: string | null
  updatedAt: string | null
}

export interface BaseDataPayload {
  dataType: BaseDataType
  parentId?: string | null
  code?: string
  name: string
  description?: string
  category?: string
  subCategory?: string
  tags?: string
  color?: string
  sortOrder?: number
  enabled?: number
}

export interface BaseDataPage {
  total: number
  page: number
  size: number
  records: BaseDataItem[]
}

export const baseDataApi = {
  list: (params: {
    dataType: BaseDataType
    parentId?: string
    category?: string
    keyword?: string
    page?: number
    size?: number
  }) => get<BaseDataPage>('/base-data', { params }),
  options: (category: string) =>
    get<BaseDataItem[]>('/base-data/options', { params: { category } }),
  create: (body: BaseDataPayload) => post<string>('/base-data', body),
  update: (id: string, body: BaseDataPayload) => put<void>(`/base-data/${id}`, body),
  remove: (id: string) => del<void>(`/base-data/${id}`),
  batchRemove: (ids: string[]) => post<void>('/base-data/batch-delete', ids),
}
