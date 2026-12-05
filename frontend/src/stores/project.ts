import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { projectApi, type ProjectItem } from '@/api/project'
import { TOKEN_KEY } from '@/api/http'

const STORAGE_KEY = 'apqp-current-project'

export const useProjectStore = defineStore('project', () => {
  const projects = ref<ProjectItem[]>([])
  // 持久化 ID 只有在当前账号的项目列表校验通过后才能启用。
  const currentId = ref<string | null>(null)
  const loading = ref(false)
  let loadVersion = 0

  const current = computed(() => projects.value.find((item) => item.id === currentId.value) ?? null)

  async function load(preferredId?: string) {
    const token = localStorage.getItem(TOKEN_KEY)
    if (!token) {
      reset()
      return
    }
    const version = ++loadVersion
    loading.value = true
    try {
      const items = await projectApi.list()
      // 退出/换账号或更晚一次刷新后，旧请求不再写回任何项目状态。
      if (version !== loadVersion || token !== localStorage.getItem(TOKEN_KEY)) return
      projects.value = items.filter((item) => !item.hidden)
      const selectedId = preferredId ?? currentId.value ?? localStorage.getItem(STORAGE_KEY)
      setCurrent(projects.value.some((item) => item.id === selectedId)
        ? selectedId
        : projects.value[0]?.id ?? null)
    } finally {
      if (version === loadVersion) loading.value = false
    }
  }

  function setCurrent(id: string | null) {
    currentId.value = id
    if (id == null) {
      localStorage.removeItem(STORAGE_KEY)
    } else {
      localStorage.setItem(STORAGE_KEY, id)
    }
  }

  function removeFromList(id: string) {
    ++loadVersion
    loading.value = false
    projects.value = projects.value.filter((item) => item.id !== id)
    if (currentId.value === id) setCurrent(projects.value[0]?.id ?? null)
  }

  function reset() {
    ++loadVersion
    projects.value = []
    loading.value = false
    setCurrent(null)
  }

  return { projects, currentId, current, loading, load, setCurrent, removeFromList, reset }
})
