export type PfdLayoutDirection = 'LR' | 'TB' | 'RL' | 'BT'

export interface PfdLayoutPoint {
  x: number
  y: number
}

interface PfdLayoutOptions {
  count: number
  viewportWidth: number
  viewportHeight: number
  direction: PfdLayoutDirection
  nodeWidth: number
  nodeHeight: number
  horizontalGap?: number
  verticalGap?: number
  margin?: number
}

/**
 * 按画布可用空间把流程排成回形网格。序号仍由调用方按连线关系排好，
 * 这里只负责在横向逐行、纵向逐列时交替正反走，避免长链被压成一条线。
 */
export function adaptivePfdLayout({
  count,
  viewportWidth,
  viewportHeight,
  direction,
  nodeWidth,
  nodeHeight,
  horizontalGap = 64,
  verticalGap = 72,
  margin = 24,
}: PfdLayoutOptions): PfdLayoutPoint[] {
  if (count <= 0) return []

  const horizontal = direction === 'LR' || direction === 'RL'
  const usableWidth = Math.max(nodeWidth, viewportWidth - margin * 2)
  const usableHeight = Math.max(nodeHeight, viewportHeight - margin * 2)
  const perLine = Math.max(1, Math.min(count,
    horizontal
      ? Math.floor((usableWidth + horizontalGap) / (nodeWidth + horizontalGap))
      : Math.floor((usableHeight + verticalGap) / (nodeHeight + verticalGap)),
  ))
  const lineCount = Math.ceil(count / perLine)
  const width = horizontal
    ? perLine * nodeWidth + (perLine - 1) * horizontalGap
    : lineCount * nodeWidth + (lineCount - 1) * horizontalGap
  const height = horizontal
    ? lineCount * nodeHeight + (lineCount - 1) * verticalGap
    : perLine * nodeHeight + (perLine - 1) * verticalGap
  const originX = margin + Math.max(0, (viewportWidth - margin * 2 - width) / 2)
  const originY = margin + Math.max(0, (viewportHeight - margin * 2 - height) / 2)

  return Array.from({ length: count }, (_, index) => {
    const line = Math.floor(index / perLine)
    const slot = index % perLine
    const forward = direction === 'LR' || direction === 'TB'
      ? line % 2 === 0
      : line % 2 !== 0
    const crossIndex = forward ? slot : perLine - 1 - slot
    if (horizontal) {
      return {
        x: Math.round(originX + crossIndex * (nodeWidth + horizontalGap)),
        y: Math.round(originY + line * (nodeHeight + verticalGap)),
      }
    }
    return {
      x: Math.round(originX + line * (nodeWidth + horizontalGap)),
      y: Math.round(originY + crossIndex * (nodeHeight + verticalGap)),
    }
  })
}
