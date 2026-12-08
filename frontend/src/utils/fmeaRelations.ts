import type {
  FmeaRelationKind,
  FmeaRelationLink,
  FmeaRow,
  FmeaStructure,
} from '@/api/quality'

export interface RelationDots {
  /** 左侧 = 已关联至少一个上级 */
  left: boolean
  /** 右侧 = 已关联至少一个下级 */
  right: boolean
}

/**
 * 关联方向是相对「建立时的聚焦对象」记录的。
 * 当前聚焦到另一端时，UP/DOWN 必须翻转，否则同一条关联会在两端显示成同一侧。
 */
export function relationSide(
  link: FmeaRelationLink,
  focusId: string,
): 'UP' | 'DOWN' {
  if (link.sourceId === focusId) return link.direction
  return link.direction === 'UP' ? 'DOWN' : 'UP'
}

export function otherRelationEnd(link: FmeaRelationLink, focusId: string): string {
  return link.sourceId === focusId ? link.targetId : link.sourceId
}

/** 查当前聚焦项与某个候选之间是否已有指定类型的关联。 */
export function findRelation(
  links: FmeaRelationLink[],
  kind: FmeaRelationKind,
  focusId: string,
  candidateId: string,
): FmeaRelationLink | undefined {
  return links.find((link) => link.linkKind === kind
    && ((link.sourceId === focusId && link.targetId === candidateId)
      || (link.sourceId === candidateId && link.targetId === focusId)))
}

/**
 * 计算聚焦项左右两侧的连接点。
 *
 * 左侧代表「上级已关联」，右侧代表「下级已关联」；
 * 一条关联都没建立时两边都应保持空心。
 */
export function connectionDots(
  links: FmeaRelationLink[],
  focusId: string,
): RelationDots {
  const dots: RelationDots = { left: false, right: false }
  links.forEach((link) => {
    if (link.sourceId !== focusId && link.targetId !== focusId) return
    if (relationSide(link, focusId) === 'UP') dots.left = true
    else dots.right = true
  })
  return dots
}

/** 按结构树深度优先展开，便于做 id → 节点索引。 */
export function flattenStructures(nodes: FmeaStructure[]): FmeaStructure[] {
  const result: FmeaStructure[] = []
  const walk = (items: FmeaStructure[]) => {
    items.forEach((item) => {
      result.push(item)
      walk(item.children ?? [])
    })
  }
  walk(nodes)
  return result
}

export function structureById(nodes: FmeaStructure[]): Map<string, FmeaStructure> {
  return new Map(flattenStructures(nodes).map((node) => [node.id, node]))
}

/** 结构节点的功能展示文本；未填写时保留占位，避免空卡片失去点击区域。 */
export function functionLabel(structure: FmeaStructure | null | undefined): string {
  if (!structure) return '功能未填写'
  const name = structure.functionDesc?.trim()
  return name || '功能未填写'
}

/** FM 展示文本：画布按 fmDesc 分组，关系树也以同一分组作为失效身份。 */
export function failureModeLabel(row: FmeaRow): string {
  return row.fmDesc?.trim() || row.fcDesc?.trim() || '失效未填写'
}

/**
 * 工作要素的分析行里，fmDesc 是「要素失效」，它才是上级 FM 的失效原因。
 * 关系树右栏与失效网下级的 FC 都取这个字段，而不是 fcDesc。
 */
export function failureCauseLabel(row: FmeaRow): string {
  return row.fmDesc?.trim() || row.fcDesc?.trim() || '失效未填写'
}

/** 按 fmDesc 分组后的 FM 身份（锚点行 + 组内所有行）。 */
export interface FailureGroup {
  key: string
  label: string
  anchor: FmeaRow
  rows: FmeaRow[]
}

export function groupFailureModes(rows: FmeaRow[]): FailureGroup[] {
  const map = new Map<string, FailureGroup>()
  rows.forEach((row) => {
    const text = row.fmDesc?.trim()
    if (!text) return
    const group = map.get(text)
    if (group) {
      group.rows.push(row)
      return
    }
    map.set(text, { key: text, label: text, anchor: row, rows: [row] })
  })
  return [...map.values()]
}

/** 行按结构分组，关系树左右栏都按结构组织。 */
export function rowsByStructure(rows: FmeaRow[]): Map<string, FmeaRow[]> {
  const map = new Map<string, FmeaRow[]>()
  rows.forEach((row) => {
    if (!row.structureId) return
    const list = map.get(row.structureId) ?? []
    list.push(row)
    map.set(row.structureId, list)
  })
  return map
}

export function structureNumber(structure: FmeaStructure): string {
  const match = structure.name.match(/^(\d{2,3})\b/)
  return match ? match[1] : ''
}

/** 网络图节点标题：工序号有就带，避免只显示名称时无法区分层级。 */
export function structureTitle(structure: FmeaStructure): string {
  const name = structure.name.trim()
  const number = structureNumber(structure)
  // PFD 映射来的名称本身已带「010 领料」，再前缀一次会变成「010 010 领料」。
  if (!number || name.startsWith(number)) return name
  return `${number} ${name}`
}
