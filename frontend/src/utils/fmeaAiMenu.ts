import type { FmeaAiLayer, FmeaAiType } from '@/api/fmea'

export type FmeaAiNodeKind =
  | 'structure'
  | 'function'
  | 'characteristic'
  | 'failureMode'
  | 'failureEffect'
  | 'failureCause'
  | 'preventionControl'
  | 'detectionControl'

export interface FmeaAiMenuTarget {
  kind: FmeaAiNodeKind
  nodeType?: string | null
  /** 当前节点所属结构是否已经有功能；决定「AI 功能」和「AI 原因」是否可用。 */
  hasFunction: boolean
  /** 所属结构的 nodeType（过程项 / 过程步骤 / 工作要素）；用于 PFMEA 分层菜单。 */
  structureNodeType?: string | null
  failureRole?: string | null
}

export interface FmeaAiMenuItem {
  layer: FmeaAiLayer
  label: string
  enabled: boolean
  /** 置灰原因；可用时为 null，菜单用 title 显示。 */
  reason: string | null
}

/** 原地生成后要短暂高亮/定位的节点集合。 */
export interface FmeaAiHighlight {
  structureIds: string[]
  functionStructureIds: string[]
  characteristicIds: string[]
  rowIds: string[]
  labels: string[]
  nonce: number
}

interface MenuDefinition {
  layer: FmeaAiLayer
  label: string
}

const DFMEA_ITEMS: MenuDefinition[] = [
  { layer: 'STRUCTURE', label: 'AI 下级' },
  { layer: 'FUNCTION', label: 'AI 功能' },
  { layer: 'CHARACTERISTIC', label: 'AI 特性' },
  { layer: 'FAILURE', label: 'AI 失效' },
  { layer: 'CAUSE', label: 'AI 原因' },
  { layer: 'EFFECT', label: 'AI 后果' },
  { layer: 'PREVENTION', label: 'AI 预防措施' },
  { layer: 'DETECTION', label: 'AI 探测措施' },
]

const PFMEA_ITEMS: MenuDefinition[] = [
  { layer: 'PROCESS_STEP', label: 'AI 工序' },
  { layer: 'WORK_ELEMENT', label: 'AI 要素' },
  { layer: 'FUNCTION', label: 'AI 功能' },
  { layer: 'CHARACTERISTIC', label: 'AI 特性' },
  { layer: 'FAILURE', label: 'AI 失效' },
  { layer: 'CAUSE', label: 'AI 原因' },
  { layer: 'EFFECT', label: 'AI 后果' },
  { layer: 'PREVENTION', label: 'AI 预防措施' },
  { layer: 'DETECTION', label: 'AI 探测措施' },
]

/** 节点类型与菜单项的通用匹配；结构层级还要再过一遍 nodeType 规则。 */
const LAYER_KINDS: Record<FmeaAiLayer, FmeaAiNodeKind[]> = {
  STRUCTURE: ['structure'],
  PROCESS_STEP: ['structure'],
  WORK_ELEMENT: ['structure'],
  FUNCTION: ['structure', 'function'],
  CHARACTERISTIC: ['structure', 'function', 'characteristic'],
  FAILURE: ['structure', 'function', 'characteristic'],
  CAUSE: ['failureMode'],
  EFFECT: ['failureMode'],
  PREVENTION: ['failureCause'],
  DETECTION: ['failureCause'],
}

/**
 * 结构类菜单项的层级规则。
 *
 * DFMEA：系统 → 子系统 → 零件；PFMEA：过程项 → 过程步骤 → 工作要素。
 * 这里只判断当前 nodeType 是否允许生成该菜单项，不判断节点上是否已有内容。
 */
function structureNodeTypeEnabled(
  layer: FmeaAiLayer,
  target: FmeaAiMenuTarget,
  type: FmeaAiType,
): boolean {
  if (!['STRUCTURE', 'PROCESS_STEP', 'WORK_ELEMENT'].includes(layer)) return true
  if (type === 'DFMEA') {
    return layer === 'STRUCTURE'
      && (target.nodeType === '系统' || target.nodeType === '子系统')
  }
  if (layer === 'PROCESS_STEP') return target.nodeType === '过程项'
  return layer === 'WORK_ELEMENT' && target.nodeType === '过程步骤'
}

function elementContext(target: FmeaAiMenuTarget): boolean {
  return target.structureNodeType === '工作要素'
}

function kindEnabled(layer: FmeaAiLayer, target: FmeaAiMenuTarget): boolean {
  if (!LAYER_KINDS[layer].includes(target.kind)) return false
  // 功能字段只有一个：已有功能时不能再生成，否则会得到两个并列的功能节点。
  if (layer === 'FUNCTION' && target.hasFunction) return false
  // 原因推导会让后端复用功能上下文；功能为空时先让用户补功能。
  if (layer === 'CAUSE' && (!target.hasFunction || elementContext(target))) return false
  if ((layer === 'PREVENTION' || layer === 'DETECTION')
      && target.kind === 'failureMode' && elementContext(target)) {
    return true
  }
  return true
}

/** PFMEA 分层：工序层与 4M 要素层只显示各自允许的生成项。 */
function layerVisible(layer: FmeaAiLayer, target: FmeaAiMenuTarget | null, type: 'DFMEA' | 'PFMEA'): boolean {
  if (type !== 'PFMEA' || !target) return true
  if (layer === 'PROCESS_STEP') {
    return target.kind === 'structure' && target.structureNodeType === '过程项'
  }
  if (layer === 'WORK_ELEMENT') {
    return target.kind === 'structure' && target.structureNodeType === '过程步骤'
  }
  if (layer === 'CAUSE' || layer === 'EFFECT') {
    return target.kind === 'failureMode' && target.structureNodeType === '过程步骤'
  }
  return true
}

function labelFor(layer: FmeaAiLayer, fallback: string, target: FmeaAiMenuTarget | null): string {
  if (!target || target.structureNodeType !== '工作要素') {
    if (target?.structureNodeType === '过程步骤') {
      if (layer === 'FUNCTION') return 'AI 工序功能'
      if (layer === 'CHARACTERISTIC') return 'AI 产品特性'
      if (layer === 'FAILURE') return 'AI 失效模式'
    }
    return fallback
  }
  if (layer === 'FUNCTION') return 'AI 要素功能'
  if (layer === 'CHARACTERISTIC') return 'AI 过程特性'
  if (layer === 'FAILURE') return 'AI 要素失效'
  if (layer === 'PREVENTION') return 'AI 预防措施 PC'
  if (layer === 'DETECTION') return 'AI 探测措施 DC'
  return fallback
}

function reasonFor(layer: FmeaAiLayer, target: FmeaAiMenuTarget, type: FmeaAiType): string {
  if (['STRUCTURE', 'PROCESS_STEP', 'WORK_ELEMENT'].includes(layer)) {
    if (target.kind !== 'structure') return '请选中结构节点'
    if (type === 'DFMEA') {
      return target.nodeType === '零件' ? '零件已是结构末级' : '请选中系统或子系统'
    }
    return layer === 'PROCESS_STEP' ? '仅过程项可生成工序' : '仅过程步骤可生成工作要素'
  }
  if (layer === 'FUNCTION') {
    return target.hasFunction ? '已有功能，如需重新生成请先清空' : '请选中结构或功能节点'
  }
  if (layer === 'CAUSE' && !target.hasFunction) {
    return '请先补全当前节点功能'
  }
  if (layer === 'CAUSE' && elementContext(target)) {
    return '仅工序层失效模式可推荐原因'
  }
  if (layer === 'CHARACTERISTIC' || layer === 'FAILURE') {
    return '请选中结构、功能或特性节点'
  }
  if (layer === 'EFFECT') {
    return '请选中失效模式节点'
  }
  return '请选中失效原因节点'
}

/** 菜单顶部提示；返回 null 表示可以让用户逐项判断。 */
export function aiMenuHint(
  target: FmeaAiMenuTarget | null,
  readonly: boolean,
  aiAvailable: boolean,
): string | null {
  if (!aiAvailable) return 'AI 未配置，请联系管理员'
  if (readonly) return '当前 FMEA 只读或已发布'
  if (!target) return '请先在分析树中选中一个节点'
  return null
}

export function buildAiMenuItems(
  type: FmeaAiType,
  target: FmeaAiMenuTarget | null,
  readonly: boolean,
  aiAvailable: boolean,
): FmeaAiMenuItem[] {
  const definitions = (type === 'DFMEA' ? DFMEA_ITEMS : PFMEA_ITEMS)
    .filter((definition) => layerVisible(definition.layer, target, type))
  const blocked = aiMenuHint(target, readonly, aiAvailable)
  return definitions.map((definition) => {
    const label = labelFor(definition.layer, definition.label, target)
    if (blocked || !target) {
      return {
        ...definition,
        label,
        enabled: false,
        reason: blocked ?? '请先在分析树中选中一个节点',
      }
    }
    const enabled = kindEnabled(definition.layer, target)
      && structureNodeTypeEnabled(definition.layer, target, type)
    return {
      ...definition,
      label,
      enabled,
      reason: enabled ? null : reasonFor(definition.layer, target, type),
    }
  })
}
