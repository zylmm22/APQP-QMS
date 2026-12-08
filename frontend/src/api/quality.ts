import { TOKEN_KEY, del, get, post, put } from './http'
import { downloadBlob } from './apqp'

/* ------------------------------ FMEA ------------------------------ */

export interface FmeaStructure {
  id: string
  parentId: string | null
  nodeType: string
  name: string
  functionDesc: string | null
  functionCategory: string | null
  /** 功能要求（手册里功能与要求分两列） */
  requirement: string | null
  /** 工作要素 4M 分类 */
  workElementCategory: string | null
  /** PFMEA 从 PFD 映射来的来源工序 */
  stepId: string | null
  /** PFMEA 映射来源流程图 */
  sourcePfdId: string | null
  /** PFMEA 映射来源 PFD 工序节点 */
  sourcePfdNodeId: string | null
  /** DFMEA 从产品结构树引用的来源节点 */
  productNodeId: string | null
  /** 结构图描点位置（百分比），空表示不在结构图上显示 */
  posX: number | null
  posY: number | null
  seq: number
  characteristics: FmeaCharacteristic[]
  children: FmeaStructure[]
}

export interface FmeaCharacteristic {
  id: string
  libraryId: string | null
  code: string | null
  description: string
  category: string | null
  technicalRequirement: string | null
  specialSymbol: string | null
  seq: number
}

export interface FmeaAction {
  id: string
  rowId: string
  actionType: string
  description: string | null
  owner: string | null
  dueDate: string | null
  status: string
}

export interface FmeaRow {
  id: string
  structureId: string | null
  seq: number
  feDesc: string | null
  impactScope: string | null
  fmDesc: string | null
  fcDesc: string | null
  causeCategory: string | null
  pcDesc: string | null
  dcDesc: string | null
  severity: number
  occurrence: number
  detection: number
  ap: string
  decision: string | null
  decisionNote: string | null
  charNo: string | null
  specialSymbol: string | null
  /** 第 6 步 优化 */
  actionDesc: string | null
  actionOwner: string | null
  actionDue: string | null
  actionStatus: string | null
  actionTaken: string | null
  actionDoneAt: string | null
  postSeverity: number | null
  postOccurrence: number | null
  postDetection: number | null
  postAp: string | null
  remark: string | null
  /** MANUAL 人工录入 / AI_ASSISTED AI 候选经人工确认后写入 */
  source: string | null
  decisionRequired: boolean
  actions: FmeaAction[]
}

export interface FmeaHeader {
  id: string
  fmeaType: string
  title: string
  status: string
  revision: string
  approvedBy: string | null
  approvedAt: string | null
  /** 第 1 步 规划和准备 */
  planTeam: string | null
  planScope: string | null
  planSchedule: string | null
  planTools: string | null
  planTask: string | null
  /** 第 7 步 结果文件 */
  summary: string | null
}

export interface FmeaCompletenessStep {
  number: number
  name: string
  completed: number
  total: number
  complete: boolean
  messages: string[]
  targets: FmeaCompletenessTarget[]
}

export interface FmeaCompletenessTarget {
  structureId: string
  name: string
}

export interface FmeaCompleteness {
  publishable: boolean
  steps: FmeaCompletenessStep[]
  blocking: string[]
  warnings: string[]
}

export interface PfdStructurePreview {
  mode: string
  flowId: string
  flow: string
  steps: number
  existingPfdSteps: number
  matched: number
  added: number
  obsolete: number
  obsoleteWithRows?: number
  authoredAnalysisCount?: number
  authoredRowCount?: number
  hasAuthoredAnalysis?: boolean
  previousPfdIds: string[]
  requiresChoice?: boolean
}

export interface PfdStructureSyncResult extends PfdStructurePreview {
  rootCreated: boolean
  rootName: string
  inserted: number
  updated: number
  removed: number
  keptObsolete: number
  sourceFlowId: string
  sourceFlowName: string
}

export type FmeaLinkType = 'CAUSE' | 'EFFECT'
export type FmeaTargetKind = 'ELEMENT_FAILURE' | 'STEP_FAILURE' | 'EXTERNAL_FE'

/** PFMEA 失效网引用（后端已解析 PC/DC/O/D/S）。 */
export interface FmeaReference {
  id: string
  linkType: FmeaLinkType
  sourceRowId: string
  sourceStructureId: string
  sourceFmDesc?: string | null
  sourceStructureName?: string | null
  targetRowId?: string | null
  targetStructureId?: string | null
  targetStructureName?: string | null
  targetStepName?: string | null
  targetKind: FmeaTargetKind
  targetDesc?: string | null
  targetCategory?: string | null
  severity?: number | null
  occurrence?: number | null
  detection?: number | null
  pcDescs: string[]
  dcDescs: string[]
  ap?: string | null
  resolved: boolean
}

export interface FmeaReferenceCandidate {
  scope: string
  targetKind: FmeaTargetKind
  targetRowId?: string | null
  targetStructureId?: string | null
  targetStructureName?: string | null
  targetStepName?: string | null
  targetCategory?: string | null
  failureDesc: string
  feDesc?: string | null
  severity?: number | null
  occurrence?: number | null
  detection?: number | null
  pcDescs: string[]
  dcDescs: string[]
  alreadyLinked: boolean
}

export interface FmeaReferencePayload {
  sourceRowId: string
  linkType: FmeaLinkType
  items: Array<{
    targetKind: FmeaTargetKind
    targetRowId?: string | null
    targetStructureId?: string | null
    targetDescription?: string | null
    targetSeverity?: number | null
  }>
}

/** 关系树显式关联：FUNCTION 连结构功能，FAILURE 连 FM 与上级 FE / 下级失效。 */
export type FmeaRelationKind = 'FUNCTION' | 'FAILURE'
export type FmeaRelationDirection = 'UP' | 'DOWN'
export type FmeaRelationEntity = 'STRUCTURE' | 'ROW'

export interface FmeaRelationLink {
  id: string
  linkKind: FmeaRelationKind
  sourceType: FmeaRelationEntity
  sourceId: string
  targetType: FmeaRelationEntity
  targetId: string
  /** 目标相对创建时聚焦对象的方位；换焦点后前端按 source/target 自动翻转 */
  direction: FmeaRelationDirection
}

export interface FmeaRelationPayload {
  linkKind: FmeaRelationKind
  direction: FmeaRelationDirection
  sourceId: string
  targetId: string
}

export interface FmeaCanvas {
  header: FmeaHeader
  structures: FmeaStructure[]
  rows: FmeaRow[]
  references: FmeaReference[]
  relations: FmeaRelationLink[]
  apSummary: Record<string, number>
}

export interface FmeaRowPayload {
  structureId: string
  feDesc?: string
  impactScope?: string
  fmDesc?: string
  fcDesc: string
  causeCategory?: string
  pcDesc?: string
  dcDesc?: string
  severity: number
  occurrence: number
  detection: number
  decision?: string
  decisionNote?: string
  charNo?: string
  specialSymbol?: string
  /* 第 6 步 优化 */
  actionDesc?: string
  actionOwner?: string
  actionDue?: string | null
  actionStatus?: string
  actionTaken?: string
  actionDoneAt?: string | null
  postSeverity?: number | null
  postOccurrence?: number | null
  postDetection?: number | null
  remark?: string
}

export interface FmeaAnalysisNodePayload {
  structureId?: string
  sourceRowId?: string
  kind: 'failureMode' | 'failureEffect' | 'failureCause' | 'preventionControl' | 'detectionControl'
  description: string
  severity?: number | null
  occurrence?: number | null
  detection?: number | null
  impactScope?: string
  causeCategory?: string
}

export interface FmeaCharacteristicPayload {
  libraryId?: string | null
  code?: string
  description: string
  category?: string
  technicalRequirement?: string
  specialSymbol?: string
}

export interface FmeaCharacteristicLibraryPayload extends FmeaCharacteristicPayload {
  scopeType: 'PRODUCT' | 'PROCESS'
}

export interface FmeaCharacteristicLibraryItem extends FmeaCharacteristicLibraryPayload {
  id: string
  enabled: number
  sourceProjectId?: string | null
  createdBy?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

export interface FmeaCharacteristicLibraryPage {
  total: number
  page: number
  size: number
  records: FmeaCharacteristicLibraryItem[]
}

/** 第 1 步 规划和准备 + 第 7 步 结果文件 */
export interface FmeaPlanPayload {
  title?: string
  planTeam?: string
  planScope?: string
  planSchedule?: string
  planTools?: string
  planTask?: string
  summary?: string
}

/* ------------------------------ 控制计划 ------------------------------ */

export interface ControlPlan {
  id: string
  projectId: string
  stage: 'PROTOTYPE' | 'PRE_LAUNCH' | 'PRODUCTION'
  version: string
  status: string
  partNo: string | null
  partName: string | null
  customer: string | null
  preparedBy: string | null
  approvedBy: string | null
  approvedAt: string | null
  /** 上游 PFMEA / PFD 在其批准后被改动过时的原因；null 表示来源未变更 */
  staleReason?: string | null
}

export interface CpRow {
  id: string
  cpId: string
  seq: number
  stepId: string | null
  stepNo: string | null
  stepName: string | null
  processChar: string
  specialSymbol: string | null
  productChar: string | null
  specTol: string | null
  controlMethod: string | null
  sampleSize: string | null
  freqValue: number | null
  freqUnit: string | null
  freqTrigger: string | null
  controlMethodType: string | null
  reactionPlan: string | null
  /** 1 表示应用了统计过程控制 */
  spcApplied: number | null
  spcChartType: string | null
  spcNote: string | null
  /** 数值目标值（标称值），同步到 SPC */
  spcTarget: string | null
  /** 数值规格下限，同步到 SPC 的 LSL */
  spcLsl: string | null
  /** 数值规格上限，同步到 SPC 的 USL */
  spcUsl: string | null
  fmeaRowId: string | null
  manualOverride: number
}

export interface ControlPlanView {
  plan: ControlPlan
  rows: CpRow[]
}

export interface CpGenerateResult {
  inserted: number
  updated: number
  skipped: number
  insertedItems: string[]
  updatedItems: string[]
  skippedItems: string[]
}

export interface CpRowPayload {
  stepId?: string | null
  stepNo?: string
  stepName?: string
  processChar: string
  specialSymbol?: string
  productChar?: string
  specTol?: string
  controlMethod?: string
  sampleSize?: string
  freqValue?: number | null
  freqUnit?: string
  freqTrigger?: string
  controlMethodType?: string
  reactionPlan?: string
  /** 是否应用统计过程控制；只有勾选的行才会同步进 SPC 监控项 */
  spcApplied?: boolean
  /** 控制图类型：XBAR-R / XBAR-S / X-MR / P / NP / C / U */
  spcChartType?: string
  spcNote?: string
  /** 数值目标值（标称值），同步到 SPC */
  spcTarget?: number | null
  /** 数值规格下限，同步到 SPC 的 LSL */
  spcLsl?: number | null
  /** 数值规格上限，同步到 SPC 的 USL */
  spcUsl?: number | null
}

/* ------------------------------ PPAP ------------------------------ */

export interface PpapElement {
  id: string
  elementNo: number
  name: string
  isRequired: number
  minLevel: number
  status: string
  evidence: string | null
  note: string | null
}

export interface PpapSubmission {
  id: string
  projectId: string
  level: number
  submissionReason: string | null
  customer: string | null
  organization: string | null
  partRevision: string | null
  status: string
  requestedBy: string | null
  requestedAt: string | null
  approvedBy: string | null
  approvedAt: string | null
}

export interface PpapView {
  submission: PpapSubmission
  elements: PpapElement[]
  requiredCount: number
  completedCount: number
  missing: string[]
  ready: boolean
}

export interface PackageResult {
  packageId: string
  zipName: string
  fileCount: number
  pkgHash: string
  files: string[]
}

/* ------------------------------ SPC / MSA ------------------------------ */

export interface SpcMeasurement {
  id: string
  code: string
  name: string
  chartType: string
  unit: string | null
  target: string | null
  lsl: string | null
  usl: string | null
  subgroupSize: number
  cpkTarget: string
  /** 设备分辨率（如 0.01），决定默认显示位数 */
  resolution: string | null
  /** 人工指定的显示位数，空表示自动 */
  decimalPlaces: number | null
  /** 判异规则掩码：bit0=规则 1 … bit7=规则 8；255 为八条全开 */
  ruleMask: number | null
}

/** 子组数据（GET /spc/{id}/subgroups） */
export interface SpcSubgroup {
  id: string
  measurementId: string
  seq: number
  batchNo: string | null
  sampledAt: string | null
  valuesJson: string
  meanValue: string | null
  rangeValue: string | null
}

/** 临时分析：模拟数据生成参数（不落库） */
export interface SpcSimulateRequest {
  chartType?: string
  lsl?: number
  usl?: number
  cpkTarget?: number
  resolution?: number
  subgroupCount?: number
  subgroupSize?: number
  anomalies?: number
  seed?: number
  /** IID（平稳）/ STRATIFY（分层）/ TREND（趋势）/ SHIFT（漂移） */
  pattern?: 'IID' | 'STRATIFY' | 'TREND' | 'SHIFT'
  /** UP / DOWN / ALTERNATE：判异点越限方向 */
  anomalyDirection?: 'UP' | 'DOWN' | 'ALTERNATE'
  ruleMask?: number
  /** 计数型：每组的检验数（单位数） */
  sampleSize?: number
  /** 计数型：目标不合格率（或单位缺陷率） */
  targetRate?: number
}

export interface SpcPoint {
  index: number
  label: string
  value: string
  violated: boolean
  reason: string | null
}

export interface ChartSeries {
  title: string
  labels: string[]
  points: SpcPoint[]
  center: string | null
  ucl: string | null
  lcl: string | null
}

export interface WecoViolation {
  /** 触发点（一段连续点的末点） */
  index: number
  /** 该段连续点的首点；单点规则与 index 相同 */
  startIndex: number
  type: string
  value: string | null
}

export interface SpcResult {
  chartType: string
  subgroupSize: number
  subgroupCount: number
  xbarChart: ChartSeries
  secondaryChart: ChartSeries
  sigmaWithin: string
  sigmaOverall: string
  cp: string | null
  cpk: string | null
  pp: string | null
  ppk: string | null
  cpkTarget: string
  capabilityVerdict: string
  /** 主图（均值 / 单值）的判异 */
  violations: WecoViolation[]
  /** 副图（R / S / MR）的判异：副图只判超限 */
  secondaryViolations: WecoViolation[]
  diagnostics: string[]
  /** 统一显示位数（按分辨率推导或人工指定） */
  decimals: number
  /** 正态性检验（Anderson–Darling）：Cpk 与判异区间的前提 */
  normality: NormalityResult
}

/** 正态性检验结果 */
export interface NormalityResult {
  sampleSize: number
  /** AD 统计量 A²；样本不足时为 NaN（JSON 里是字符串 "NaN"） */
  statistic: number
  /** 近似 p 值 */
  pValue: number
  verdict: string
  normal: boolean
}

export interface SpcSummaryItem {
  id: string
  code: string
  name: string
  chartType: string
  cpkTarget: string
  cpk: string | null
  ppk: string | null
  sigmaWithin: string | null
  subgroupCount: number
  violations: number
  verdict: string
  /** 来源控制计划在其批准后被改动过时的原因；null 表示来源未变更 */
  staleReason?: string | null
}

/** 公司级量具台账。 */
export interface MsaGauge {
  id: string
  code: string
  name: string
  gaugeType: string | null
  rangeMin: string | null
  rangeMax: string | null
  /** 量程单位（下限/上限共用），如 mm / g / Ω */
  unit: string | null
  resolution: string | null
  accuracy: string | null
  deptId: string | null
  owner: string | null
  status: string
  calibratedAt: string | null
  nextCalibrate: string | null
  remark: string | null
}

export interface CalibrationAlert {
  id: string
  code: string
  name: string
  nextCalibrate: string
  daysLeft: number
  level: '临期' | '逾期'
}

/** ANOVA 方差分析表。 */
export interface GrrAnovaResult {
  ssParts: string
  ssOper: string
  ssInter: string
  ssError: string
  dfParts: string
  dfOper: string
  dfInter: string
  dfError: string
  msParts: string
  msOper: string
  msInter: string
  msError: string
  fValue: string
  pValue: string
  ev: string
  av: string
  inter: string
  grr: string
  pv: string
  tv: string
  pctEv: string
  pctAv: string
  pctInter: string
  pctGrr: string
  pctTol: string
  pctOverall: string
  ndc: number
  judgment: string
  reason: string
  warnings: string[]
}

export interface MsaStudy {
  id: string
  code: string
  gaugeId: string | null
  grrMethod: string | null
  gaugeName: string | null
  gaugeCode: string | null
  charName: string | null
  parts: number
  operators: number
  trials: number
  tolerance: string | null
  evValue: string
  avValue: string
  grrValue: string
  pvValue: string
  tvValue: string
  pctEv: string
  pctAv: string
  pctGrr: string
  pctTol: string
  pctOverall: string
  ndc: number
  judgment: string
  judgmentReason: string
  /** 原始测量矩阵 JSON：data[operator][trial][part] */
  dataJson: string | null
  studiedBy: string | null
  studiedAt: string | null
}

export interface AttributeSeries {
  title: string
  points: { index: number; label: string; value: string; violated: boolean; reason: string | null }[]
  center: string
  ucl: string
  lcl: string
}

export interface AttributeResult {
  chartType: string
  subgroupCount: number
  chart: AttributeSeries
  averageRate: string
  targetRate: string | null
  verdict: string
  violations: string[]
  diagnostics: string[]
}

export interface GrrResult {
  ev: string
  av: string
  grr: string
  pv: string
  tv: string
  pctEv: string
  pctAv: string
  pctGrr: string
  pctTol: string
  pctOverall: string
  ndc: number
  judgment: string
  reason: string
  warnings: string[]
}

export const fmeaApi = {
  canvas: (projectId: string, type: 'DFMEA' | 'PFMEA') =>
    get<FmeaCanvas>('/fmea', { params: { projectId, type } }),
  createStructure: (projectId: string, type: string, body: unknown) =>
    post<string>(`/fmea/structures?projectId=${projectId}&type=${type}`, body),
  updateStructure: (id: string, body: unknown) => put<void>(`/fmea/structures/${id}`, body),
  deleteStructure: (id: string) => del<void>(`/fmea/structures/${id}`),
  characteristicLibrary: (params: {
    projectId?: string
    scopeType: 'PRODUCT' | 'PROCESS'
    category?: string
    keyword?: string
    page?: number
    size?: number
    allSources?: boolean
  }) => get<FmeaCharacteristicLibraryPage>('/fmea/characteristic-library', { params }),
  createCharacteristicLibrary: (projectId: string | null, body: FmeaCharacteristicLibraryPayload) =>
    post<string>(`/fmea/characteristic-library${projectId ? `?projectId=${projectId}` : ''}`, body),
  updateCharacteristicLibrary: (id: string, body: FmeaCharacteristicLibraryPayload) =>
    put<void>(`/fmea/characteristic-library/${id}`, body),
  deleteCharacteristicLibrary: (id: string) =>
    del<void>(`/fmea/characteristic-library/${id}`),
  addCharacteristics: (structureId: string, body: FmeaCharacteristicPayload[]) =>
    post<number>(`/fmea/structures/${structureId}/characteristics`, body),
  updateCharacteristic: (id: string, body: FmeaCharacteristicPayload) =>
    put<void>(`/fmea/characteristics/${id}`, body),
  deleteCharacteristic: (id: string) => del<void>(`/fmea/characteristics/${id}`),
  createAnalysisNode: (body: FmeaAnalysisNodePayload) =>
    post<string>('/fmea/analysis-nodes', body),
  updateAnalysisNode: (id: string, body: FmeaAnalysisNodePayload) =>
    put<void>(`/fmea/analysis-nodes/${id}`, body),
  referenceCandidates: (projectId: string, type: 'DFMEA' | 'PFMEA', sourceRowId: string, scope: string) =>
    get<FmeaReferenceCandidate[]>('/fmea/references/candidates', {
      params: { projectId, type, sourceRowId, scope },
    }),
  createReferences: (projectId: string, type: 'DFMEA' | 'PFMEA', body: FmeaReferencePayload) =>
    post<FmeaReference[]>(`/fmea/references?projectId=${projectId}&type=${type}`, body),
  deleteReference: (id: string) => del<void>(`/fmea/references/${id}`),
  relations: (projectId: string, type: 'DFMEA' | 'PFMEA') =>
    get<FmeaRelationLink[]>('/fmea/relations', { params: { projectId, type } }),
  createRelation: (projectId: string, type: 'DFMEA' | 'PFMEA', body: FmeaRelationPayload) =>
    post<FmeaRelationLink>(`/fmea/relations?projectId=${projectId}&type=${type}`, body),
  deleteRelation: (id: string) => del<void>(`/fmea/relations/${id}`),
  createRow: (projectId: string, type: string, body: FmeaRowPayload) =>
    post<string>(`/fmea/rows?projectId=${projectId}&type=${type}`, body),
  updateRow: (id: string, body: FmeaRowPayload) => put<string>(`/fmea/rows/${id}`, body),
  deleteRow: (id: string) => del<void>(`/fmea/rows/${id}`),
  addAction: (rowId: string, actionType: string, description: string, dueDate?: string) =>
    post<string>(`/fmea/rows/${rowId}/actions?actionType=${encodeURIComponent(actionType)}`
      + `&description=${encodeURIComponent(description)}`
      + (dueDate ? `&dueDate=${dueDate}` : '')),
  deleteAction: (id: string) => del<void>(`/fmea/actions/${id}`),
  publish: (projectId: string, type: string, pfdId?: string | null) =>
    post<void>(`/fmea/publish?projectId=${projectId}&type=${type}`
      + (pfdId ? `&pfdId=${pfdId}` : '')),
  withdraw: (projectId: string, type: string) =>
    post<void>(`/fmea/withdraw?projectId=${projectId}&type=${type}`),
  /** 第 1 步规划准备 / 第 7 步结果文件 */
  savePlan: (projectId: string, type: string, body: FmeaPlanPayload) =>
    put<void>(`/fmea/plan?projectId=${projectId}&type=${type}`, body),
  /** PFMEA ← PFD 一键映射 */
  previewStructureFromPfd: (projectId: string, flowId: string) =>
    get<PfdStructurePreview>(
      `/fmea/structures/from-pfd/preview?projectId=${projectId}&flowId=${flowId}`),
  structureFromPfd: (projectId: string, flowId: string, syncMode: 'SYNC' | 'RESET' = 'SYNC') =>
    post<PfdStructureSyncResult>(
      `/fmea/structures/from-pfd?projectId=${projectId}&flowId=${flowId}&syncMode=${syncMode}`),
  /** DFMEA ← 产品结构树引用 */
  structureFromProductTree: (projectId: string) =>
    post<{ tree: string; nodes: number; inserted: number; skipped: number }>(
      `/fmea/structures/from-product-tree?projectId=${projectId}`),
  /** 七步法标准表导出（AIAG-VDA 模板版式） */
  completeness: (projectId: string, type: 'DFMEA' | 'PFMEA', pfdId?: string | null) =>
    get<FmeaCompleteness>('/fmea/completeness', {
      params: { projectId, type, ...(pfdId ? { pfdId } : {}) },
    }),
  exportExcel: (projectId: string, type: string) =>
    downloadBlob(`/api/fmea/export?projectId=${projectId}&type=${type}`,
      `${type}_七步法标准表.xlsx`),
  /** AI 识别确认后批量建结构树 */
  createStructuresBulk: (projectId: string, type: string, nodes: AiStructureNode[]) =>
    post<{ created: number; skipped: number; messages: string[] }>(
      `/fmea/structures/bulk?projectId=${projectId}&type=${type}`, { nodes }, { timeout: 60_000 }),
  /** AI 候选失效经人工勾选、编辑并填写 S/O/D 后批量保存 */
  createRowsBulk: (projectId: string, type: string, rows: FmeaRowPayload[]) =>
    post<{ created: number; source: string }>(
      `/fmea/rows/bulk?projectId=${projectId}&type=${type}`, { rows }, { timeout: 60_000 }),
}

/** AI 识别出的结构节点（下标即父节点引用） */
export interface AiStructureNode {
  name: string
  nodeType: string
  parentIndex: number | null
  posX: number | null
  posY: number | null
}

export interface AiStructureResult {
  nodes: AiStructureNode[]
  count: number
  warnings: string[]
  model: string
}

export interface AiPfdStep {
  name: string
  stepType: string
  x: number | null
  y: number | null
}

export interface AiPfdResult {
  steps: AiPfdStep[]
  links: Array<[number, number]>
  count: number
  warnings: string[]
  model: string
  imageWidth: number | null
  imageHeight: number | null
}

export interface AiStatus {
  configured: boolean
  enabled: boolean
  provider: 'OPENAI_COMPATIBLE' | 'OLLAMA'
  model: string
  hint: string
}

/** AI 候选失效链：只有 FM/FC 必填，S/O/D 由用户显式填写。 */
export interface AiFailureCandidate {
  feDesc: string
  fmDesc: string
  fcDesc: string
  pcDesc: string
  dcDesc: string
  rationale: string
}

export interface AiFailureCandidateResult {
  projectId: string
  type: string
  structureId: string
  structureName: string
  candidates: AiFailureCandidate[]
  count: number
  warnings: string[]
  model: string
}

/** AI 推荐的功能与可测量要求（AIAG-VDA 2.3）：只产出草稿，应用后才写回节点。 */
export interface AiFunctionCandidate {
  functionDesc: string
  requirement: string
  rationale: string
}

export interface AiFunctionCandidateResult {
  projectId: string
  type: string
  structureId: string
  structureName: string
  candidates: AiFunctionCandidate[]
  count: number
  warnings: string[]
  model: string
}

/** 截图识别（视觉模型）、FMEA 功能与候选失效：只产出草稿，确认后才落库 */
export const aiApi = {
  status: () => get<AiStatus>('/ai/status'),
  recognizeProductStructure: (projectId: string) =>
    post<AiStructureResult>(`/ai/product/structure?projectId=${projectId}`,
      undefined, { timeout: 240_000 }),
  recognizePfd: (flowId: string) =>
    post<AiPfdResult>(`/ai/pfd/recognize?flowId=${flowId}`, undefined, { timeout: 240_000 }),
  suggestFunctions: (projectId: string, type: string, structureId: string) =>
    post<AiFunctionCandidateResult>(
      `/ai/fmea/functions?projectId=${projectId}&type=${type}&structureId=${structureId}`,
      undefined, { timeout: 240_000 }),
  suggestFailureCandidates: (projectId: string, type: string, structureId: string) =>
    post<AiFailureCandidateResult>(
      `/ai/fmea/candidates?projectId=${projectId}&type=${type}&structureId=${structureId}`,
      undefined, { timeout: 240_000 }),
}

export const cpApi = {
  plans: (projectId: string) => get<ControlPlan[]>('/cp/plans', { params: { projectId } }),
  plan: (projectId: string, stage: string) =>
    get<ControlPlanView>('/cp', { params: { projectId, stage } }),
  createPlan: (projectId: string, stage: string, body: Record<string, string>) =>
    post<string>(`/cp/plans?projectId=${projectId}&stage=${stage}`, body),
  addRow: (planId: string, body: CpRowPayload) => post<string>(`/cp/${planId}/rows`, body),
  updateRow: (id: string, body: CpRowPayload) => put<void>(`/cp/rows/${id}`, body),
  deleteRow: (id: string) => del<void>(`/cp/rows/${id}`),
  generate: (planId: string) => post<CpGenerateResult>(`/cp/${planId}/generate`),
  approve: (planId: string) => post<void>(`/cp/${planId}/approve`),
  withdraw: (planId: string) => post<void>(`/cp/${planId}/withdraw`),
}

export interface PpapGate {
  unlocked: boolean
  reason: string
  blocking: string[]
  approvedRequired: number
  totalRequired: number
}

export const ppapApi = {
  gate: (projectId: string) => get<PpapGate>('/ppap/gate', { params: { projectId } }),
  view: (projectId: string) => get<PpapView>('/ppap', { params: { projectId } }),
  updateLevel: (projectId: string, level: number) =>
    put<void>(`/ppap/submission?projectId=${projectId}`, { level }),
  updateElement: (id: string, body: { status?: string; evidence?: string; note?: string }) =>
    put<void>(`/ppap/elements/${id}`, body),
  submit: (projectId: string) => post<void>(`/ppap/submit?projectId=${projectId}`),
  buildPackage: (projectId: string) => post<PackageResult>(`/ppap/package?projectId=${projectId}`),
  downloadUrl: (projectId: string) => `/api/ppap/package/download?projectId=${projectId}`,
  cpExportUrl: (projectId: string, stage = 'PRE_LAUNCH') =>
    `/api/ppap/export/cp?projectId=${projectId}&stage=${stage}`,
  fmeaExportUrl: (projectId: string, type = 'PFMEA') =>
    `/api/ppap/export/fmea?projectId=${projectId}&type=${type}`,
}

export const spcApi = {
  measurements: (projectId: string) =>
    get<SpcMeasurement[]>('/spc/measurements', { params: { projectId } }),
  summary: (projectId: string) => get<SpcSummaryItem[]>('/spc/summary', { params: { projectId } }),
  compute: (id: string) => get<SpcResult>(`/spc/${id}/compute`),
  importSubgroups: (id: string, labels: string[], data: number[][]) =>
    post<number>(`/spc/${id}/subgroups`, { labels, data }),
  /** 计数型控制图（P / NP / C / U）。 */
  computeAttribute: (id: string) => get<AttributeResult>(`/spc/${id}/compute-attribute`),
  /** 从「已发布」的控制计划同步监控项；只有勾了「应用 SPC」的行会被同步。 */
  syncControlPlan: (projectId: string, chartType = 'XBAR-R') =>
    post<{
      plans: number
      inserted: number
      updated: number
      skipped: number
      skippedNoSpc: number
      skippedItems: string[]
      missingLimits: number
      missingLimitItems: string[]
    }>(`/spc/sync-control-plan?projectId=${projectId}&chartType=${chartType}`),
  /** 修改监控项：规格限、控制图类型、目标 Cpk、分辨率、显示位数 */
  updateMeasurement: (id: string, body: Partial<SpcMeasurement>) =>
    put<void>(`/spc/measurements/${id}`, body),
  /** 子组明细（展开「子组数据」时加载） */
  subgroups: (id: string) => get<SpcSubgroup[]>(`/spc/${id}/subgroups`),
  /** SPC 报告导出（A4 纵向归档） */
  exportReport: (id: string, format: 'docx' | 'xlsx', code: string) =>
    downloadBlob(`/api/spc/${id}/export?format=${format}`, `SPC_${code}.${format}`),
  /** 临时分析：上传 Excel 直接算，不落库 */
  analyze: (form: FormData) =>
    post<SpcAnalyzeResult>('/spc/analyze', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 60_000,
    }),
  /** 临时分析：生成模拟数据并计算，不落库 */
  analyzeSimulate: (body: SpcSimulateRequest) =>
    post<SpcAnalyzeResult>('/spc/analyze/simulate', body, { timeout: 60_000 }),
  /** 临时分析导出：把内存里的参数、子组与控制图截图提交后端生成 xlsx，不落库 */
  exportAnalyze: (body: SpcAnalyzeExportRequest) => exportSpcAnalyze(body),
}

/** Excel 临时分析结果 */
export interface SpcAnalyzeResult {
  chartType: string
  attribute: boolean
  rowCount: number
  columnCount: number
  headers: string[]
  preview: string[][]
  /** 全量子组（首列批次号），导出报告时原样带回后端 */
  dataRows: string[][]
  variable: SpcResult | null
  attributeResult: AttributeResult | null
  notes: string[]
  /** UPLOAD：用户上传文件；SIMULATED：系统生成、未保存、仅用于演示计算 */
  source: 'UPLOAD' | 'SIMULATED'
}

/** 临时分析导出请求：全程不落库 */
export interface SpcAnalyzeExportRequest {
  chartType: string
  source: 'UPLOAD' | 'SIMULATED'
  /** 上传文件的原文件名（UPLOAD 时） */
  fileName: string | null
  /** 模拟数据模式（SIMULATED 时） */
  pattern: string | null
  headers: string[]
  rows: string[][]
  lsl: number | null
  usl: number | null
  cpkTarget: number | null
  sampleSize: number | null
  targetRate: number | null
  ruleMask: number | null
  /** ECharts 截图（base64 PNG data URL），主图在前 */
  images: string[]
}

/**
 * 临时分析导出：POST 内存数据，后端直接生成 xlsx 流式返回。
 *
 * 不能用 axios 的 post（统一按 JSON 解析），这里单独 fetch 并读取
 * Content-Disposition 里的中文文件名。
 */
export async function exportSpcAnalyze(body: SpcAnalyzeExportRequest): Promise<string> {
  const token = localStorage.getItem(TOKEN_KEY) ?? ''
  const response = await fetch('/api/spc/analyze/export', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', satoken: token },
    body: JSON.stringify(body),
  })
  if (!response.ok) {
    let message = `导出失败（HTTP ${response.status}）`
    try {
      const data = await response.json() as { message?: string }
      if (data?.message) {
        message = data.message
      }
    } catch {
      // 错误体不是 JSON（如网关错误页），保留默认提示
    }
    throw new Error(message)
  }
  const blob = await response.blob()
  const disposition = response.headers.get('content-disposition') ?? ''
  const matched = /filename\*=UTF-8''([^;]+)/i.exec(disposition)
  const filename = matched ? decodeURIComponent(matched[1]) : 'SPC临时分析报告.xlsx'
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = filename
  link.click()
  URL.revokeObjectURL(link.href)
  return filename
}

/** 公司级 MSA 计划 */
export interface MsaPlan {
  id: string
  code: string
  gaugeId: string | null
  gaugeCode: string | null
  gaugeName: string | null
  charName: string | null
  tolerance: string | null
  studyType: string | null
  status: string
  source: string
  projectId: string | null
  projectName: string | null
  studyId: string | null
  plannedDate: string | null
  completedAt: string | null
  owner: string | null
  remark: string | null
}

export const msaPlanApi = {
  list: (params: { status?: string; projectId?: string }) =>
    get<MsaPlan[]>('/msa/plans', { params }),
  addFromGauge: (body: {
    gaugeId: string
    charName: string
    tolerance?: number | null
    plannedDate?: string | null
    owner?: string
    remark?: string
  }) => post<string>('/msa/plans/from-gauge', body),
  updateStatus: (id: string, status: string) =>
    put<void>(`/msa/plans/${id}/status?status=${encodeURIComponent(status)}`),
  remove: (id: string) => del<void>(`/msa/plans/${id}`),
  /** 公司级 MSA 计划导出：签批栏 + 1–12 月打点矩阵 */
  exportPlans: (format: 'docx' | 'xlsx') =>
    downloadBlob(`/api/msa/plans/export?format=${format}`, `MSA计划.${format}`),
}

export const msaApi = {
  studies: (projectId: string) => get<MsaStudy[]>('/msa/studies', { params: { projectId } }),
  create: (projectId: string, body: unknown) => post<MsaStudy>(`/msa/studies?projectId=${projectId}`, body),
  preview: (body: unknown) => post<GrrResult>('/msa/preview', body),
  /** ANOVA 法：返回完整方差分析表。 */
  previewAnova: (body: unknown) => post<GrrAnovaResult>('/msa/preview/anova', body),
  remove: (id: string) => del<void>(`/msa/studies/${id}`),
  /** 按「基准值 + 公差 + 目标 %GRR」生成演示数据 */
  demo: (body: {
    partBase?: number
    tolerance?: number
    targetPctGrr?: number
    parts?: number
    operators?: number
    trials?: number
    seed?: number
  }) => post<string[][][]>('/msa/demo', body),
  /** GR&R 研究报告（含统计图与签批栏） */
  exportStudy: (id: string, format: 'docx' | 'xlsx', code: string) =>
    downloadBlob(`/api/msa/studies/${id}/export?format=${format}`, `GRR_${code}.${format}`),
}

/** 公司级量具台账：项目 MSA 计划从这里拉量具。 */
export const gaugeApi = {
  list: (params: { keyword?: string; status?: string }) =>
    get<MsaGauge[]>('/msa/gauges', { params }),
  alerts: () => get<CalibrationAlert[]>('/msa/gauges/alerts'),
  create: (body: unknown) => post<string>('/msa/gauges', body),
  update: (id: string, body: unknown) => put<void>(`/msa/gauges/${id}`, body),
  remove: (id: string) => del<void>(`/msa/gauges/${id}`),
}
