/**
 * 交付物与阶段的状态 → Element Plus tag 类型的映射。
 *
 * <p>这两个表原先在 `ApqpGateView` 和 `DeliverableEditView` 各写了一份，
 * 内容一样但没有共享来源。改一处忘另一处时，同一份交付物在两个页面会显示
 * 不同颜色，而且类型检查抓不到——都是 `Record<string, string>`。</p>
 *
 * <p>新增状态时改这里一处即可。</p>
 */

import type { UiTagType } from '@/types/ui'

/** 交付物状态：未开始 → 编制中 → 待审批 →（批准）已批准 /（退回）已退回 */
export const DELIVERABLE_STATUS_TAG: Record<string, UiTagType> = {
  未开始: 'info',
  编制中: 'primary',
  待审批: 'warning',
  已批准: 'success',
  已退回: 'danger',
}

/** APQP 阶段状态 */
export const STAGE_STATUS_TAG: Record<string, UiTagType> = {
  未开始: 'info',
  进行中: 'primary',
  已完成: 'success',
}

/** 控制计划 / FMEA 的发布状态 */
export const PUBLISH_STATUS_TAG: Record<string, UiTagType> = {
  草稿: 'info',
  已批准: 'success',
  已发布: 'success',
  已退回: 'danger',
}
