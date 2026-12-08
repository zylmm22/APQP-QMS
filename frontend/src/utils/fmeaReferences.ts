import type { FmeaReference, FmeaRow } from '@/api/quality'

export type EffectiveFmeaRow = FmeaRow & {
  reference?: boolean
  referenceLinkId?: string
  referenceOrigin?: string
}

function originOf(reference: FmeaReference): string {
  if (reference.targetKind === 'ELEMENT_FAILURE') return reference.targetStructureName || '要素'
  if (reference.targetKind === 'STEP_FAILURE') {
    return reference.targetStepName || reference.targetStructureName || '工序'
  }
  return '外部'
}

function join(values: string[] | undefined | null): string {
  return (values ?? []).filter(Boolean).join('；')
}

function withRemark(row: FmeaRow, suffix: string): string {
  return [row.remark, suffix].filter(Boolean).join(' ')
}

/**
 * 把失效引用展开成“有效行”：
 * - CAUSE → 追加一条带引用 FC/PC/DC/O/D/AP 的合成行；
 * - EFFECT → 追加一条 FE/S 来自目标的合成行。
 * 源行本身仍保留，保证报告能看到 FM 自身内容。
 */
export function withReferenceRows(rows: FmeaRow[], references: FmeaReference[]): EffectiveFmeaRow[] {
  if (!references.length) return rows
  const byId = new Map(rows.map((row) => [row.id, row]))
  const refsBySource = new Map<string, FmeaReference[]>()
  references.filter((reference) => reference.resolved)
    .forEach((reference) => {
      const list = refsBySource.get(reference.sourceRowId) ?? []
      list.push(reference)
      refsBySource.set(reference.sourceRowId, list)
    })

  const result: EffectiveFmeaRow[] = []
  const expanded = new Set<string>()
  rows.forEach((row) => {
    result.push(row)
    const refs = refsBySource.get(row.id)
    if (!refs || expanded.has(row.id)) return
    expanded.add(row.id)
    refs.forEach((reference) => {
      const anchor = byId.get(reference.sourceRowId)
      if (!anchor) return
      const origin = originOf(reference)
      if (reference.linkType === 'CAUSE') {
        result.push({
          ...row,
          id: `ref-${reference.id}`,
          fcDesc: `${origin}：${reference.targetDesc ?? ''}`,
          pcDesc: join(reference.pcDescs),
          dcDesc: join(reference.dcDescs),
          occurrence: reference.occurrence ?? row.occurrence,
          detection: reference.detection ?? row.detection,
          ap: reference.ap ?? row.ap,
          remark: withRemark(row, '[引用]'),
          reference: true,
          referenceLinkId: reference.id,
          referenceOrigin: origin,
        })
      } else {
        result.push({
          ...row,
          id: `ref-${reference.id}`,
          feDesc: reference.targetDesc ?? '',
          severity: reference.severity ?? row.severity,
          ap: reference.ap ?? row.ap,
          remark: withRemark(row, '[引用]'),
          reference: true,
          referenceLinkId: reference.id,
          referenceOrigin: origin,
        })
      }
    })
  })
  return result
}
