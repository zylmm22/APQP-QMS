/** 读取 :root 上的设计令牌。单独成文件，避免只用到颜色桥接的模块把 ECharts 打进包里。 */
export function cssVar(name: string, fallback = ''): string {
  if (typeof document === 'undefined') {
    return fallback
  }
  const value = getComputedStyle(document.documentElement).getPropertyValue(name).trim()
  return value || fallback
}

/**
 * 批量读取并缓存：SVG 画布会为每个节点/连线取色，逐次 getComputedStyle 太贵。
 * 令牌在运行期是静态的，需要换肤时调用 resetTokenCache 即可。
 */
const cache = new Map<string, string>()

export function token(name: string, fallback = ''): string {
  const hit = cache.get(name)
  if (hit !== undefined) {
    return hit
  }
  const value = cssVar(name, fallback)
  cache.set(name, value)
  return value
}

export function resetTokenCache(): void {
  cache.clear()
}
