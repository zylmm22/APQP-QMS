import { post } from './http'

export type FmeaAiType = 'DFMEA' | 'PFMEA'
export type FmeaAiMode = 'FULL' | 'CAUSES'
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
  characteristicsCreated: number
  characteristicsSkipped: number
  actionsCreated: number
  workElementsCreated: number
  functionApplied: boolean
  rowIds: string[]
  source: 'AI_ASSISTED'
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
}
