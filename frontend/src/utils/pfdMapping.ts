import { ElMessageBox } from 'element-plus'
import type { PfdStructurePreview } from '@/api/quality'

export type PfdSyncMode = 'SYNC' | 'RESET'

/**
 * 已有 PFD 工序时先让用户选择同步或重置。
 * SYNC 按工序号匹配并保留分析行；RESET 才是显式破坏性重建。
 */
export async function choosePfdSyncMode(preview: PfdStructurePreview): Promise<PfdSyncMode | null> {
  if (preview.existingPfdSteps === 0) {
    return 'SYNC'
  }
  const authoredCount = preview.authoredAnalysisCount ?? 0
  const authoredWarning = authoredCount > 0
    ? `当前流程图「${preview.flow}」下已有 ${authoredCount} 条已编写的分析数据：`
      + `「同步更新」将保留它们；「仅重置当前流程图」将清空这 ${authoredCount} 条数据，不影响其他流程图。`
    : `当前流程图「${preview.flow}」下还没有已编写的分析数据。`
  const obsoleteWarning = preview.obsolete > 0
    ? `当前流程图删除的 ${preview.obsolete} 道旧工序中，${preview.obsoleteWithRows ?? 0} 道已有分析行。`
    : ''
  try {
    await ElMessageBox.confirm(
      `当前流程图「${preview.flow}」已有 ${preview.existingPfdSteps} 道 PFD 工序。`
        + `同步将匹配 ${preview.matched} 道、新增 ${preview.added} 道。${authoredWarning}${obsoleteWarning}`,
      '选择 PFMEA 同步方式',
      {
        type: 'warning',
        distinguishCancelAndClose: true,
        confirmButtonText: '同步更新',
        cancelButtonText: '仅重置当前流程图',
        cancelButtonClass: 'el-button--danger',
      },
    )
    return 'SYNC'
  } catch (action) {
    if (action !== 'cancel') {
      return null
    }
  }
  if (authoredCount === 0) {
    return 'RESET'
  }
  try {
    await ElMessageBox.confirm(
      `当前流程图「${preview.flow}」下已有 ${authoredCount} 条已编写的功能、失效或措施数据。`
        + '仅重置该流程图会将这些数据从工作台移除；其他流程图的数据不会被修改。是否继续？',
      '确认仅重置当前流程图',
      {
        type: 'error',
        confirmButtonText: '确认仅重置当前流程图',
        cancelButtonText: '取消',
      },
    )
    return 'RESET'
  } catch {
    return null
  }
}
