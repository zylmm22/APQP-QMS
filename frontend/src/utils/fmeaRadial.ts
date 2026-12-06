export type FmeaRadialNodeKind =
  | 'structure'
  | 'function'
  | 'characteristic'
  | 'failureMode'
  | 'failureEffect'
  | 'failureCause'
  | 'preventionControl'
  | 'detectionControl'

export type RadialAction =
  | 'parent'
  | 'child'
  | 'function'
  | 'characteristic'
  | 'failure'
  | 'cause'
  | 'effect'
  | 'measure'
  | 'focus'
  | 'delete'
  | 'edit'
  | 'ai-assist'
  | 'function-network'
  | 'failure-network'

export interface RadialActionDefinition {
  action: RadialAction
  label: string
  shortcut: string
  angle: number
}

export interface RadialPermissionContext {
  isRoot: boolean
  hasChildren: boolean
  readonly: boolean
}

export const RADIAL_ACTIONS: RadialActionDefinition[] = [
  { action: 'parent', label: '上级', shortcut: 'Alt+0', angle: 0 },
  { action: 'child', label: '下级', shortcut: 'Alt+1', angle: 36 },
  { action: 'function', label: '功能', shortcut: 'Alt+2', angle: 72 },
  { action: 'characteristic', label: '特性', shortcut: 'Alt+3', angle: 108 },
  { action: 'failure', label: '失效', shortcut: 'Alt+4', angle: 144 },
  { action: 'cause', label: '原因', shortcut: 'Alt+5', angle: 180 },
  { action: 'effect', label: '后果', shortcut: 'Alt+6', angle: 216 },
  { action: 'measure', label: '措施', shortcut: 'Alt+7', angle: 252 },
  { action: 'focus', label: '聚焦', shortcut: 'Alt+F', angle: 288 },
  { action: 'delete', label: '删除', shortcut: 'Delete', angle: 324 },
]

const ALLOWED: Record<FmeaRadialNodeKind, RadialAction[]> = {
  structure: ['parent', 'child', 'function', 'focus', 'delete', 'edit', 'ai-assist', 'function-network', 'failure-network'],
  function: ['function', 'characteristic', 'failure', 'focus', 'delete', 'edit', 'ai-assist', 'function-network'],
  characteristic: ['failure', 'focus', 'delete', 'edit', 'ai-assist', 'function-network'],
  failureMode: ['cause', 'effect', 'measure', 'focus', 'delete', 'edit', 'ai-assist', 'failure-network'],
  failureEffect: ['effect', 'cause', 'measure', 'focus', 'delete', 'edit', 'ai-assist', 'failure-network'],
  failureCause: ['cause', 'effect', 'measure', 'focus', 'delete', 'edit', 'ai-assist', 'failure-network'],
  preventionControl: ['measure', 'focus', 'delete', 'edit', 'ai-assist', 'failure-network'],
  detectionControl: ['measure', 'focus', 'delete', 'edit', 'ai-assist', 'failure-network'],
}

export function isRadialActionEnabled(
  action: RadialAction,
  kind: FmeaRadialNodeKind,
  context: RadialPermissionContext,
): boolean {
  if (!ALLOWED[kind].includes(action)) return false
  if (context.readonly && ['edit', 'delete', 'parent', 'child', 'function', 'characteristic', 'failure', 'cause', 'effect', 'measure', 'ai-assist'].includes(action)) {
    return false
  }
  if (kind === 'structure') {
    if (action === 'parent' && context.isRoot) return false
    if (action === 'child' && !context.hasChildren) return false
    if (action === 'delete' && context.isRoot) return false
  }
  return true
}
