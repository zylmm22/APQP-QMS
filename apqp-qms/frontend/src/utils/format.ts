/**
 * 显示层格式化。
 *
 * <p><b>为什么要有这个文件</b>：后端 LocalDateTime 序列化成 ISO 串
 * （{@code 2026-11-10T08:26:46.123}），直接绑到模板上会把 T 和小数秒
 * 一起显示给用户。之前 FmeaView 自己写了一份 {@code formatTime}，
 * 而交付物详情与门径页是裸渲染，同一份数据在两个页面显示不一样。</p>
 */

/**
 * ISO 时间串 → `YYYY-MM-DD HH:mm`；空值返回空串。
 *
 * <p>只做字符串截取，不构造 Date：后端给的是本地时间且不带时区，
 * 交给 {@code new Date()} 会被当成本地时区再解析一次，跨时区时反而偏移。</p>
 */
export function formatTime(value: string | null | undefined): string {
  if (!value) {
    return ''
  }
  return value.replace('T', ' ').slice(0, 16)
}

/** ISO 日期串 → `YYYY-MM-DD`；空值返回空串。 */
export function formatDate(value: string | null | undefined): string {
  if (!value) {
    return ''
  }
  return value.slice(0, 10)
}

/** 数值或字符串 → 带单位的文本；空值显示破折号，避免页面上出现 "null"。 */
export function orDash(value: string | number | null | undefined, unit = ''): string {
  if (value == null || value === undefined || value === '') {
    return '—'
  }
  return `${value}${unit}`
}
