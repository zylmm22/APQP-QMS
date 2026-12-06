import { post } from './http'

export type FmeaAiType = 'DFMEA' | 'PFMEA'
export type FmeaAiMode =
  | 'FULL'
  | 'CAUSES'
  | 'FUNCTIONS'
  | 'CHARACTERISTICS'
  | 'FAILURES'
export type FmeaAiEffectLevel = 'LINE' | 'PLANT' | 'USER'

export interface FmeaAiCharacteristic {
  code: string | null
  charName: string
  category: string | null
  technicalRequirement: string | null
  isSpecial: boolean | null
  specialSymbol: string | null
}

export interface FmeaAiCandidate {
  structureId: string
  workElementName: string | null
  workElementCategory: 'MAN' | 'MACHINE' | 'MATERIAL' | 'METHOD' | 'ENVIRONMENT' | null
  processStepFunction: string | null
  functionDesc: string
  functionCategory: string | null
  requirement: string | null
  characteristics: FmeaAiCharacteristic[]
  effectLevel: FmeaAiEffectLevel
  impactScope: string | null
  effectDescription: string
  severity: number | null
  failureMode: string
  causeType: string | null
  causeCategory: string | null
  causeDescription: string
  preventionControls: string
  occurrence: number | null
  detectionControls: string
  detection: number | null
  actionPriority: string | null
  suggestedOptimization: string
  actionType: string
  rationale: string
}

export interface FmeaAiDraft {
  mode: FmeaAiMode
  projectId: string
  type: FmeaAiType
  structureId: string
  structureName: string
  candidates: FmeaAiCandidate[]
  warnings: string[]
  model: string
}

export interface FmeaAiConfirmResult {
  rowsCreated: number
  rowsSkipped?: number
  characteristicsCreated: number
  characteristicsSkipped: number
  actionsCreated: number
  workElementsCreated: number
  functionApplied: boolean
  functionCollapsed?: boolean
  rowIds: string[]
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

export interface FmeaAiFunctionRef {
  functionDesc: string
  functionCategory: string | null
  requirement: string | null
}

export interface FmeaAiSelectedCharacteristic {
  functionDesc: string
  characteristic: FmeaAiCharacteristic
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

export interface FmeaAiFailureRow extends FmeaAiCandidate {
  key: string
  selected: boolean
  apVersion: number
}

export const fmeaAiApi = {
  analyze: (projectId: string, type: FmeaAiType, structureId: string) =>
    post<FmeaAiDraft>('/ai/fmea/analyze', undefined, {
      params: { projectId, type, structureId },
      timeout: 240_000,
    }),
  inferCauses: (projectId: string, type: FmeaAiType,
                body: { structureId: string; failureMode: string; severity: number | null }) =>
    post<FmeaAiDraft>('/ai/fmea/causes', body, {
      params: { projectId, type },
      timeout: 240_000,
    }),
  resolveAp: (severity: number, occurrence: number, detection: number) =>
    post<string>('/ai/fmea/ap', { severity, occurrence, detection }),
  confirm: (projectId: string, type: FmeaAiType, candidates: FmeaAiCandidate[]) =>
    post<FmeaAiConfirmResult>('/ai/fmea/confirm', { candidates }, {
      params: { projectId, type },
      timeout: 60_000,
    }),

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

  inferFailures: (projectId: string, type: FmeaAiType, structureId: string,
                  functions: FmeaAiFunctionRef[],
                  characteristics: FmeaAiSelectedCharacteristic[]) =>
    post<FmeaAiDraft>('/ai/fmea/layers/failures', { functions, characteristics }, {
      params: { projectId, type, structureId },
      timeout: 240_000,
    }),

  applyProfile: (projectId: string, type: FmeaAiType, payload: FmeaAiProfileRequest) =>
    post<FmeaAiConfirmResult>('/ai/fmea/layers/profile', payload, {
      params: { projectId, type },
      timeout: 60_000,
    }),
}
