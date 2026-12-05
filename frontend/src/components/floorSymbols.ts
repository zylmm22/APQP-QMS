/**
 * 平面布置图的内置图标。
 *
 * 全部是 24×24 视框的 SVG path，用 `currentColor` 描边，跟图元的文字颜色走，
 * 因此换主题色不用改这里。不引第三方图标库：布置图只需要「一眼认得出是电脑还是机台」，
 * 七个足够，多引一个库不划算。
 */
export interface FloorSymbol {
  key: string
  label: string
  /** SVG path，24×24 视框，描边绘制 */
  path: string
}

export const FLOOR_SYMBOLS: FloorSymbol[] = [
  {
    key: 'computer',
    label: '电脑 / 工位',
    // 显示器 + 底座
    path: 'M3 4h18v12H3z M9 20h6 M12 16v4',
  },
  {
    key: 'machine',
    label: '设备 / 机台',
    // 机身 + 顶部料斗
    path: 'M4 9h16v11H4z M7 9V4h10v5 M8 13h3 M13 13h3',
  },
  {
    key: 'rack',
    label: '货架',
    path: 'M3 4v16 M21 4v16 M3 9h18 M3 14h18 M3 19h18',
  },
  {
    key: 'bench',
    label: '检验台',
    path: 'M3 10h18v2H3z M5 12v8 M19 12v8 M8 6l4-3 4 3',
  },
  {
    key: 'door',
    label: '门 / 出入口',
    path: 'M4 3v18h16V3 M4 21h16 M14 3v18 M17 12h.01',
  },
  {
    key: 'forklift',
    label: '叉车 / 物流',
    path: 'M3 17h9V8H3z M11 13h3v4h-3z M14 5v8 M16 5h3 M6 20a1.5 1.5 0 100-3 1.5 1.5 0 000 3 M13 20a1.5 1.5 0 100-3 1.5 1.5 0 000 3',
  },
  {
    key: 'person',
    label: '人员',
    path: 'M12 4a3 3 0 100 6 3 3 0 000-6 M5 21v-2a7 7 0 0114 0v2',
  },
]

export const FLOOR_SYMBOL_MAP = Object.fromEntries(
  FLOOR_SYMBOLS.map((symbol) => [symbol.key, symbol]),
) as Record<string, FloorSymbol>

export function symbolOf(key: string | null | undefined): FloorSymbol | null {
  return key ? FLOOR_SYMBOL_MAP[key] ?? null : null
}
