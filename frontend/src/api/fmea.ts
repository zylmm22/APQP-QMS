import { post } from './http'

export type FmeaAiType = 'DFMEA' | 'PFMEA'

/** 画布轻量 AI 菜单的生成层级，与后端 FmeaAiInlineLayer 一一对应。 */
export type FmeaAiLayer =
  | 'STRUCTURE'
  | 'PROCESS_STEP'
  | 'WORK_ELEMENT'
  | 'FUNCTION'
  | 'CHARACTERISTIC'
  | 'FAILURE'
  | 'CAUSE'
  | 'EFFECT'
  | 'PREVENTION'
  | 'DETECTION'

export interface FmeaAiInlineRequest {
  structureId: string
  layer: FmeaAiLayer
  nodeKind: string
  rowId?: string | null
  label?: string | null
}

export interface FmeaAiInlineResult {
  layer: FmeaAiLayer
  created: number
  filled: number
  skipped: number
  structureIds: string[]
  functionStructureIds: string[]
  characteristicIds: string[]
  rowIds: string[]
  labels: string[]
  messages: string[]
  model: string
}

export interface FmeaAiCharacteristic {
  code: string | null
  charName: string
  category: string | null
  technicalRequirement: string | null
  isSpecial: boolean | null
  specialSymbol: string | null
}

export interface FmeaAiProfileResult {
  functionApplied: boolean
  characteristicsCreated: number
  characteristicsSkipped: number
  source: 'AI_ASSISTED'
}

/** 分层推导第 1 层：功能候选 */
export interface FmeaAiFunctionCandidate {
  functionDesc: string
  functionCategory: string | null
  requirement: string | null
  rationale: string
  source?: 'AI' | 'EXISTING'
}

export interface FmeaAiFunctionDraft {
  mode: 'FUNCTIONS'
  projectId: string
  type: FmeaAiType
  structureId: string
  structureName: string
  functions: FmeaAiFunctionCandidate[]
  warnings: string[]
  model: string
}

/** 分层推导第 2 层：特性候选（按功能归属） */
export interface FmeaAiCharacteristicCandidate {
  functionDesc: string
  code: string | null
  charName: string
  category: string | null
  technicalRequirement: string | null
  isSpecial: boolean | null
  specialSymbol: string | null
  rationale: string
  source?: 'AI' | 'EXISTING'
}

export interface FmeaAiCharacteristicDraft {
  mode: 'CHARACTERISTICS'
  projectId: string
  type: FmeaAiType
  structureId: string
  structureName: string
  characteristics: FmeaAiCharacteristicCandidate[]
  warnings: string[]
  model: string
}

/** 单类型推导：一轮只识别一种分析节点，固定返回 4 条候选。 */
export type FmeaAiNodeKind =
  | 'failureMode'
  | 'failureEffect'
  | 'failureCause'
  | 'preventionControl'
  | 'detectionControl'

export interface FmeaAiNodeCandidate {
  description: string
  impactScope: string | null
  severity: number | null
  occurrence: number | null
  detection: number | null
  causeCategory: string | null
  rationale: string
}

export interface FmeaAiNodeDraft {
  mode: FmeaAiNodeKind
  projectId: string
  type: FmeaAiType
  structureId: string
  structureName: string
  parentLabel: string
  candidates: FmeaAiNodeCandidate[]
  warnings: string[]
  model: string
}

export interface FmeaAiNodeRow extends FmeaAiNodeCandidate {
  key: string
  selected: boolean
}

export interface FmeaAiNodeApplyResult {
  created: number
  skipped: number
  source: 'AI_ASSISTED'
}

/** 结构层推导：DFMEA 下级 / PFMEA 工序、要素。 */
export type FmeaAiStructureKind = 'structureChild' | 'processStep' | 'workElement'

export interface FmeaAiStructureCandidate {
  name: string
  category: string | null
  rationale: string
}

export interface FmeaAiStructureDraft {
  mode: FmeaAiStructureKind
  projectId: string
  type: FmeaAiType
  structureId: string
  structureName: string
  childNodeType: string
  candidates: FmeaAiStructureCandidate[]
  warnings: string[]
  model: string
}

export interface FmeaAiStructureRow extends FmeaAiStructureCandidate {
  key: string
  selected: boolean
}

export interface FmeaAiStructureApplyResult {
  created: number
  skipped: number
  nodeType: string
  source: 'AI_ASSISTED'
}

export interface FmeaAiFunctionRef {
  functionDesc: string
  functionCategory: string | null
  requirement: string | null
}

export interface FmeaAiProfileRequest {
  structureId: string
  functionDesc: string | null
  functionCategory: string | null
  requirement: string | null
  characteristics: FmeaAiCharacteristic[]
}

export interface FmeaAiProfileResult {
  functionApplied: boolean
  characteristicsCreated: number
  characteristicsSkipped: number
  characteristicIds?: string[]
  source: 'AI_ASSISTED'
}

/** 弹窗内部使用的草稿行 */
export interface FmeaAiFunctionRow extends FmeaAiFunctionCandidate {
  key: string
  selected: boolean
}

export interface FmeaAiCharacteristicRow extends FmeaAiCharacteristicCandidate {
  key: string
  functionKey: string
  selected: boolean
}

/** AI 推荐失效原因：先预览，勾选后由 applyCauseReferences 原子写入要素失效 + 引用。 */
export interface FmeaAiCauseCandidate {
  description: string
  causeCategory: string | null
  occurrence: number | null
  detection: number | null
  pcDesc: string | null
  dcDesc: string | null
  targetElementStructureId: string | null
  targetElementName: string | null
  rationale: string | null
}

export interface FmeaAiCauseDraft {
  candidates: FmeaAiCauseCandidate[]
  warnings: string[]
  model: string | null
}

export interface FmeaAiCauseSelection {
  description: string
  causeCategory: string | null
  occurrence: number | null
  detection: number | null
  pcDesc: string | null
  dcDesc: string | null
  targetElementStructureId: string | null
  createElementCategory: string | null
  createElementName: string | null
}

export interface FmeaAiCauseApplyResult {
  created: number
  rowIds: string[]
  linkIds: string[]
  labels: string[]
}

export const fmeaAiApi = {
  resolveAp: (severity: number, occurrence: number, detection: number) =>
    post<string>('/ai/fmea/ap', { severity, occurrence, detection }),

  inferFunctions: (projectId: string, type: FmeaAiType, structureId: string) =>
    post<FmeaAiFunctionDraft>('/ai/fmea/layers/functions', undefined, {
      params: { projectId, type, structureId },
      timeout: 240_000,
    }),

  inferCharacteristics: (projectId: string, type: FmeaAiType, structureId: string,
                         functions: FmeaAiFunctionRef[]) =>
    post<FmeaAiCharacteristicDraft>('/ai/fmea/layers/characteristics', { functions }, {
      params: { projectId, type, structureId },
      timeout: 240_000,
    }),

  inferStructures: (projectId: string, type: FmeaAiType,
                    body: { structureId: string; kind: FmeaAiStructureKind }) =>
    post<FmeaAiStructureDraft>('/ai/fmea/structures', body, {
      params: { projectId, type },
      timeout: 240_000,
    }),

  applyStructures: (projectId: string, type: FmeaAiType,
                    body: { parentId: string;
                      items: Array<{ name: string; category: string | null }> }) =>
    post<FmeaAiStructureApplyResult>('/ai/fmea/structures/apply', body, {
      params: { projectId, type },
      timeout: 60_000,
    }),

  inferNodes: (projectId: string, type: FmeaAiType,
               body: { structureId: string; sourceRowId: string | null;
                 kind: FmeaAiNodeKind; failureMode: string | null }) =>
    post<FmeaAiNodeDraft>('/ai/fmea/nodes', body, {
      params: { projectId, type },
      timeout: 240_000,
    }),

  applyNodes: (projectId: string, type: FmeaAiType,
               body: { structureId: string; sourceRowId: string | null;
                 kind: FmeaAiNodeKind;
                 items: Array<{ description: string; impactScope: string | null;
                   severity: number | null; occurrence: number | null;
                   detection: number | null; causeCategory: string | null }> }) =>
    post<FmeaAiNodeApplyResult>('/ai/fmea/nodes/apply', body, {
      params: { projectId, type },
      timeout: 60_000,
    }),

  applyProfile: (projectId: string, type: FmeaAiType, payload: FmeaAiProfileRequest) =>
    post<FmeaAiProfileResult>('/ai/fmea/layers/profile', payload, {
      params: { projectId, type },
      timeout: 60_000,
    }),

  /** 画布轻量菜单：生成 + 写入一次完成，超时与生成接口一致。 */
  inline: (projectId: string, type: FmeaAiType, body: FmeaAiInlineRequest) =>
    post<FmeaAiInlineResult>('/ai/fmea/inline', body, {
      params: { projectId, type },
      timeout: 240_000,
    }),

  inferCauseCandidates: (projectId: string, type: FmeaAiType,
                         body: { structureId: string; sourceRowId: string }) =>
    post<FmeaAiCauseDraft>('/ai/fmea/causes', body, {
      params: { projectId, type },
      timeout: 240_000,
    }),

  applyCauseReferences: (projectId: string, type: FmeaAiType,
                         body: { sourceRowId: string; items: FmeaAiCauseSelection[] }) =>
    post<FmeaAiCauseApplyResult>('/ai/fmea/causes/apply', body, {
      params: { projectId, type },
      timeout: 60_000,
    }),
}
