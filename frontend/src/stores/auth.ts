import { defineStore } from 'pinia'
import { ref } from 'vue'
import request, { type ApiResult } from '@/api/request'

export interface UserProfile {
  token: string
  userId: number
  username: string
  nickname: string
  deptId: number
  deptName: string
  roleCode: string
}

export const useAuthStore = defineStore('auth', () => {
  const saved = localStorage.getItem('yosoo_user')
  const user = ref<UserProfile | null>(saved ? JSON.parse(saved) : null)

  async function login(username: string, password: string) {
    const { data } = await request.post<ApiResult<UserProfile>>('/auth/login', { username, password })
    user.value = data.data
    localStorage.setItem('yosoo_token', data.data.token)
    localStorage.setItem('yosoo_user', JSON.stringify(data.data))
  }

  function logout() {
    user.value = null
    localStorage.removeItem('yosoo_token')
    localStorage.removeItem('yosoo_user')
  }

  return { user, login, logout }
})
