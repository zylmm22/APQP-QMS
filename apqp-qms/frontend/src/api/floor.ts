import { del, get, post, put } from './http'

/** 平面布置图：空白画布上手工绘制图元（坐标为百分比，换分辨率不跑偏）。 */
export interface FloorPlan {
  id: string
  projectId: string
  name: string
  imageData: string | null
  imageType: string | null
  imageWidth: number | null
  imageHeight: number | null
  remark: string | null
}

export type MarkerKind = '部门' | '设备' | '区域'
/** rect 矩形 / line 连线 / polyline 折线 / text 文本 */
export type MarkerShape = 'rect' | 'line' | 'polyline' | 'text'
/** 实线（实墙）/ 虚线（无隔墙）/ 点线 */
export type LineStyle = 'solid' | 'dashed' | 'dotted'

export interface FloorMarker {
  id: string
  planId: string
  shape: MarkerShape
  lineStyle: LineStyle
  code: string | null
  kind: MarkerKind
  name: string
  posX: number
  posY: number
  width: number
  height: number
  /** 连线终点 */
  x2: number | null
  y2: number | null
  /** 折线顶点（JSON 字符串 `[[x,y],...]`），仅 polyline 使用 */
  pointsJson: string | null
  /** 内置图标键 */
  iconKey: string | null
  /** 连线是否带箭头 */
  arrow: number
  deptId: string | null
  equipmentCode: string | null
  owner: string | null
  info: string | null
}

export interface FloorPlanView {
  plan: FloorPlan
  markers: FloorMarker[]
}

export interface FloorMarkerPayload {
  shape?: MarkerShape
  kind: MarkerKind
  name: string
  code?: string
  posX: number
  posY: number
  width?: number
  height?: number
  x2?: number | null
  y2?: number | null
  /** 折线顶点，仅 polyline 使用 */
  points?: number[][]
  /** 内置图标键，仅 rect 使用 */
  iconKey?: string
  lineStyle?: LineStyle
  arrow?: boolean
  deptId?: string | null
  equipmentCode?: string
  owner?: string
  info?: string
}

export const floorApi = {
  plans: (projectId: string) => get<FloorPlan[]>('/floor/plans', { params: { projectId } }),
  detail: (id: string) => get<FloorPlanView>(`/floor/plans/${id}`),
  create: (projectId: string, name: string) =>
    post<string>(`/floor/plans?projectId=${projectId}`, { name }),
  rename: (id: string, name: string) => put<void>(`/floor/plans/${id}`, { name }),
  remove: (id: string) => del<void>(`/floor/plans/${id}`),
  createMarker: (planId: string, body: FloorMarkerPayload) =>
    post<string>(`/floor/plans/${planId}/markers`, body),
  /** 「复制多个」：一次落库 N 个同形图元 */
  createMarkers: (planId: string, bodies: FloorMarkerPayload[]) =>
    post<string[]>(`/floor/plans/${planId}/markers/batch`, bodies),
  updateMarker: (id: string, body: FloorMarkerPayload) => put<void>(`/floor/markers/${id}`, body),
  removeMarker: (id: string) => del<void>(`/floor/markers/${id}`),
}
