import { onBeforeUnmount, onMounted, ref, type Ref } from 'vue'

/**
 * 截图粘贴与拖拽入图。
 *
 * 两处（DFMEA 结构图、PFD 底图）都要「Ctrl+V 直接上图」，逻辑一样：
 * 监听 window 的 paste、给目标容器加 drop。
 *
 * 粘贴的关键是不能抢输入框：在输入框里粘文字时如果也拦下来，用户会以为键盘坏了。
 * 所以只有「剪贴板里有图片」且「当前焦点不在可编辑元素上（或剪贴板里没有文本）」才接管。
 */

export type ImageSource = 'paste' | 'drop'

export interface UseImagePasteOptions {
  /** 关闭时完全不拦截（只读、无项目上下文等） */
  enabled?: Ref<boolean> | (() => boolean)
  /** 拖入的落区；不传则只处理粘贴 */
  dropZone?: Ref<HTMLElement | null | undefined>
  onImage: (file: File, source: ImageSource) => void | Promise<void>
  /** 明确的拒绝原因，页面自己决定怎么提示 */
  onReject?: (message: string) => void
  /** 非图片文件拖入时的提示文案 */
  rejectMessage?: string
}

const EDITABLE_TAGS = new Set(['INPUT', 'TEXTAREA', 'SELECT'])

function isEditable(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) {
    return false
  }
  return target.isContentEditable || EDITABLE_TAGS.has(target.tagName)
}

function pickImage(data: DataTransfer | null): File | null {
  if (!data) {
    return null
  }
  for (const item of Array.from(data.items ?? [])) {
    if (item.kind === 'file' && item.type.startsWith('image/')) {
      return item.getAsFile()
    }
  }
  const file = Array.from(data.files ?? []).find((candidate) => candidate.type.startsWith('image/'))
  return file ?? null
}

function hasText(data: DataTransfer | null): boolean {
  return !!data && Array.from(data.types ?? []).some(
    (type) => type === 'text/plain' || type === 'text/html',
  )
}

export function useImagePaste(options: UseImagePasteOptions) {
  const isDragging = ref(false)
  let depth = 0

  const enabled = () => (typeof options.enabled === 'function' ? options.enabled() : (options.enabled?.value ?? true))

  async function deliver(file: File, source: ImageSource) {
    try {
      await options.onImage(file, source)
    } catch (error) {
      options.onReject?.((error as Error).message || '图片处理失败')
    }
  }

  function onPaste(event: ClipboardEvent) {
    if (!enabled()) {
      return
    }
    const data = event.clipboardData
    const file = pickImage(data)
    if (!file) {
      return
    }
    // 输入框里粘的是文字（或者图文混排）时不接管，避免打字时突然插进一张图
    if (isEditable(event.target) && hasText(data)) {
      return
    }
    event.preventDefault()
    deliver(file, 'paste')
  }

  function onDragEnter(event: DragEvent) {
    if (!enabled() || !event.dataTransfer) {
      return
    }
    if (!Array.from(event.dataTransfer.types ?? []).includes('Files')) {
      return
    }
    event.preventDefault()
    depth += 1
    isDragging.value = true
  }

  function onDragOver(event: DragEvent) {
    if (!enabled() || !event.dataTransfer) {
      return
    }
    // dragover 不 preventDefault 的话浏览器会拒收 drop
    event.preventDefault()
    event.dataTransfer.dropEffect = 'copy'
  }

  function onDragLeave() {
    depth = Math.max(0, depth - 1)
    isDragging.value = depth > 0
  }

  function onDrop(event: DragEvent) {
    if (!enabled()) {
      return
    }
    event.preventDefault()
    depth = 0
    isDragging.value = false
    const file = pickImage(event.dataTransfer)
    if (!file) {
      options.onReject?.(options.rejectMessage ?? '请拖入图片文件（png / jpg）')
      return
    }
    deliver(file, 'drop')
  }

  onMounted(() => {
    window.addEventListener('paste', onPaste)
  })

  onBeforeUnmount(() => {
    window.removeEventListener('paste', onPaste)
  })

  return { isDragging, onDragEnter, onDragOver, onDragLeave, onDrop }
}
