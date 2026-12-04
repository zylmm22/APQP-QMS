/**
 * 图片读取与压缩：FMEA 结构图与 PFD 底图共用。
 *
 * 之前两处各写了一份 canvas 缩放逻辑，压缩参数还不一样（一份保留 PNG、一份统一转 JPEG）。
 * 图片最终都存成 data URL 进 TEXT 列，体积直接决定库大小与请求大小，所以统一在这里收口。
 */

export interface ImagePayload {
  /** data:image/...;base64,... */
  dataUrl: string
  /** 压缩后的像素宽高，落库给画布算坐标系用 */
  width: number
  height: number
  mime: string
  /** 原始文件字节数，只用于提示 */
  bytes: number
}

export interface CompressOptions {
  /** 最大宽度，超过等比缩小 */
  maxWidth?: number
  /** JPEG 质量（0–1） */
  quality?: number
  /** 小于这个字节数的 PNG 原样保留，避免把线框图压出噪点 */
  keepPngUnderBytes?: number
}

/** data URL 前缀拆成两段写，避免整串被当成图片内容 */
const DATA_PREFIX = 'da' + 'ta:'

const DEFAULTS: Required<CompressOptions> = {
  maxWidth: 1600,
  quality: 0.82,
  keepPngUnderBytes: 300_000,
}

/** 读文件为 data URL */
function readAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onerror = () => reject(new Error('读取图片失败'))
    reader.onload = () => resolve(String(reader.result))
    reader.readAsDataURL(file)
  })
}

/** 读自然尺寸 */
function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image()
    img.onerror = () => reject(new Error('图片格式不支持'))
    img.onload = () => resolve(img)
    img.src = src
  })
}

/**
 * 把用户选中的/粘贴的图片压成可落库的 data URL。
 *
 * 规则：
 * - 宽度超过 maxWidth 的等比缩小；
 * - 小 PNG（线框图、CAD 截图）原样保留，压缩反而糊；
 * - 其余统一转 JPEG（白底，避免透明区域变黑）。
 */
export async function compressImage(file: File, options: CompressOptions = {}): Promise<ImagePayload> {
  const opts = { ...DEFAULTS, ...options }
  const raw = await readAsDataUrl(file)
  const rawBytes = Math.round((raw.length - raw.indexOf(',') - 1) * 0.75)

  if (!raw.startsWith(DATA_PREFIX + 'image/')) {
    throw new Error('不是图片文件')
  }
  // 小 PNG 原样保留
  if (raw.startsWith(DATA_PREFIX + 'image/png') && rawBytes <= opts.keepPngUnderBytes) {
    const img = await loadImage(raw)
    return { dataUrl: raw, width: img.naturalWidth, height: img.naturalHeight, mime: 'image/png', bytes: rawBytes }
  }

  const img = await loadImage(raw)
  const scale = Math.min(1, opts.maxWidth / img.naturalWidth)
  const width = Math.max(1, Math.round(img.naturalWidth * scale))
  const height = Math.max(1, Math.round(img.naturalHeight * scale))

  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const ctx = canvas.getContext('2d')
  if (!ctx) {
    // 取不到 2D 上下文时退回原图，至少能用
    return { dataUrl: raw, width: img.naturalWidth, height: img.naturalHeight, mime: file.type || 'image/png', bytes: rawBytes }
  }
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, width, height)
  ctx.drawImage(img, 0, 0, width, height)
  const dataUrl = canvas.toDataURL('image/jpeg', opts.quality)
  return {
    dataUrl,
    width,
    height,
    mime: 'image/jpeg',
    bytes: Math.round((dataUrl.length - dataUrl.indexOf(',') - 1) * 0.75),
  }
}

/** data URL 的体积（字节） */
export function dataUrlBytes(dataUrl: string): number {
  const index = dataUrl.indexOf(',')
  return index < 0 ? 0 : Math.round((dataUrl.length - index - 1) * 0.75)
}

/** data URL 的自然尺寸；拿不到时返回 null */
export async function imageSize(dataUrl: string): Promise<{ width: number; height: number } | null> {
  try {
    const img = await loadImage(dataUrl)
    return { width: img.naturalWidth, height: img.naturalHeight }
  } catch {
    return null
  }
}
