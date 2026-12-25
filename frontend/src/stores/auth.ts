import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import request, { type ApiResult } from '@/api/request'
import type { AuthMenusVO, MenuTreeVO, UserProfile } from '@/types/api'

export type { UserProfile }

export const useAuthStore = defineStore('auth', () => {
  const saved = localStorage.getItem('yosoo_user')
  const parsed: UserProfile | null = saved ? JSON.parse(saved) : null
  const user = ref<UserProfile | null>(parsed)
  const permissions = ref<string[]>(parsed?.permissions || [])
  const menus = ref<MenuTreeVO[]>([])

  const isAdmin = computed(() => user.value?.roleCode === 'ADMIN')

  function persist(next: UserProfile | null) {
    user.value = next
    permissions.value = next?.permissions || []
    if (next) {
      localStorage.setItem('yosoo_token', next.token)
      localStorage.setItem('yosoo_user', JSON.stringify(next))
    } else {
      menus.value = []
      localStorage.removeItem('yosoo_token')
      localStorage.removeItem('yosoo_user')
    }
  }

  function hasPerm(required?: string | string[]): boolean {
    if (!required || (Array.isArray(required) && required.length === 0)) return true
    if (isAdmin.value) return true
    if (permissions.value.includes('*:*:*')) return true
    if (Array.isArray(required)) {
      return required.some((p) => permissions.value.includes(p))
    }
    return permissions.value.includes(required)
  }

  async function login(username: string, password: string) {
    const { data } = await request.post<ApiResult<UserProfile>>('/auth/login', { username, password })
    persist(data.data)
  }

  async function refreshMenus() {
    const token = localStorage.getItem('yosoo_token')
    if (!token) return
    const { data } = await request.get<ApiResult<AuthMenusVO>>('/auth/menus')
    if (data.data) {
      menus.value = data.data.menus || []
      const perms = data.data.permissions || []
      permissions.value = perms
      if (user.value) {
        persist({ ...user.value, permissions: perms })
      }
    }
  }

  async function refreshProfile() {
    const token = localStorage.getItem('yosoo_token')
    if (!token) return
    const { data } = await request.get<ApiResult<Partial<UserProfile>>>('/auth/me')
    if (user.value && data.data) {
      persist({ ...user.value, ...data.data, token })
    }
  }

  function updateLocalProfile(patch: Partial<UserProfile>) {
    if (!user.value) return
    persist({ ...user.value, ...patch })
  }

  async function logout() {
    const token = localStorage.getItem('yosoo_token')
    if (token) {
      try {
        await request.post('/auth/logout')
      } catch {
        // ignore logout network errors
      }
    }
    persist(null)
  }

  return {
    user,
    permissions,
    menus,
    isAdmin,
    hasPerm,
    login,
    refreshMenus,
    refreshProfile,
    updateLocalProfile,
    logout
  }
})
