import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { authApi, type UserProfile } from '@/api/system'
import { TOKEN_KEY } from '@/api/http'
import { useProjectStore } from '@/stores/project'

const MUST_CHANGE_KEY = 'apqp-must-change-password'

export const useUserStore = defineStore('user', () => {
  const token = ref<string>(localStorage.getItem(TOKEN_KEY) ?? '')
  const profile = ref<UserProfile | null>(null)
  const mustChangePassword = ref(localStorage.getItem(MUST_CHANGE_KEY) === '1')
  let sessionVersion = 0

  const isLoggedIn = computed(() => Boolean(token.value))
  const roles = computed(() => profile.value?.roles ?? [])
  const isAdmin = computed(() => roles.value.includes('admin'))
  const permissions = computed(() => profile.value?.permissions ?? [])

  function hasPermission(point: string): boolean {
    const list = permissions.value
    return list.includes('*') || list.includes(point)
  }

  function clearSession() {
    token.value = ''
    profile.value = null
    mustChangePassword.value = false
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(MUST_CHANGE_KEY)
    useProjectStore().reset()
  }

  async function login(username: string, password: string) {
    const version = ++sessionVersion
    clearSession()
    const result = await authApi.login(username, password)
    if (version !== sessionVersion) return
    localStorage.setItem(TOKEN_KEY, result.tokenValue)
    token.value = result.tokenValue
    profile.value = result.user
    mustChangePassword.value = Boolean(result.mustChangePassword)
    if (mustChangePassword.value) {
      localStorage.setItem(MUST_CHANGE_KEY, '1')
    } else {
      localStorage.removeItem(MUST_CHANGE_KEY)
    }
  }

  async function loadProfile() {
    const currentToken = token.value
    const version = sessionVersion
    if (!currentToken) return
    const user = await authApi.me()
    if (version === sessionVersion && currentToken === token.value) {
      if (profile.value && profile.value.id !== user.id) useProjectStore().reset()
      profile.value = user
    }
  }

  async function logout() {
    const version = ++sessionVersion
    useProjectStore().reset()
    try {
      await authApi.logout()
    } finally {
      if (version === sessionVersion) clearSession()
    }
  }

  return {
    token, profile, isLoggedIn, roles, isAdmin, permissions, hasPermission,
    mustChangePassword, clearSession, login, loadProfile, logout,
  }
})
