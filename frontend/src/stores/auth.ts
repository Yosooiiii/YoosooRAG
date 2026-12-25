import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import request, { type ApiResult } from '@/api/request'

export interface UserProfile {
  token: string
  userId: number
  username: string
  nickname: string
  email?: string
  phone?: string
  deptId: number
  deptName: string
  roleCode: string
}

export const useAuthStore = defineStore('auth', () => {
  const saved = localStorage.getItem('yosoo_user')
  const user = ref<UserProfile | null>(saved ? JSON.parse(saved) : null)

  const isAdmin = computed(() => user.value?.roleCode === 'ADMIN')

  function persist(next: UserProfile | null) {
    user.value = next
    if (next) {
      localStorage.setItem('yosoo_token', next.token)
      localStorage.setItem('yosoo_user', JSON.stringify(next))
    } else {
      localStorage.removeItem('yosoo_token')
      localStorage.removeItem('yosoo_user')
    }
  }

  async function login(username: string, password: string) {
    const { data } = await request.post<ApiResult<UserProfile>>('/auth/login', { username, password })
    persist(data.data)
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

  function logout() {
    persist(null)
  }

  return { user, isAdmin, login, refreshProfile, updateLocalProfile, logout }
})
