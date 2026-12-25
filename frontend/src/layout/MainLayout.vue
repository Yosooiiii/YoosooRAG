<template>
  <t-layout class="ys-shell">
    <t-aside :width="collapsed ? '64px' : '232px'" class="ys-aside">
      <div class="ys-brand" :class="{ collapsed }" @click="router.push('/dashboard')">
        <svg class="ys-logo-mark" width="28" height="28" viewBox="0 0 28 28" fill="none" aria-hidden="true">
          <rect width="28" height="28" rx="7" fill="#0052d9" />
          <path d="M7.5 9.5H15.5L11.5 14.5H19.5L13 20.5" stroke="#ffffff" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
          <circle cx="20" cy="9.5" r="2" fill="#9cc2ff" />
        </svg>
        <div v-if="!collapsed" class="ys-brand-text">
          <span class="ys-brand-name">YoosooRAG</span>
          <span class="ys-brand-sub">AI 制度与审批平台</span>
        </div>
      </div>

      <t-menu
        theme="light"
        :value="activePath"
        :collapsed="collapsed"
        class="ys-nav-menu"
        @change="handleMenuChange"
      >
        <t-menu-group title="业务协同">
          <t-menu-item value="/dashboard">
            <template #icon><DashboardIcon /></template>
            工作台
          </t-menu-item>
          <t-menu-item value="/knowledge">
            <template #icon><BookOpenIcon /></template>
            知识库中心
          </t-menu-item>
          <t-menu-item value="/chat">
            <template #icon><ChatMessageIcon /></template>
            AI 制度问答
          </t-menu-item>
          <t-menu-item value="/approvals">
            <template #icon><TaskCheckedIcon /></template>
            OA 审批中心
          </t-menu-item>
        </t-menu-group>

        <t-menu-group title="系统治理">
          <t-menu-item value="/admin/org">
            <template #icon><UsergroupIcon /></template>
            组织与用户
          </t-menu-item>
          <t-menu-item value="/settings">
            <template #icon><AdjustmentIcon /></template>
            AI 与制度配置
          </t-menu-item>
          <t-menu-item value="/admin/audit">
            <template #icon><HistoryIcon /></template>
            审计日志
          </t-menu-item>
        </t-menu-group>
      </t-menu>
    </t-aside>

    <t-layout class="ys-main-wrap">
      <t-header class="ys-header">
        <div class="ys-header-left">
          <t-button variant="text" shape="square" @click="collapsed = !collapsed">
            <template #icon>
              <MenuUnfoldIcon v-if="collapsed" />
              <MenuFoldIcon v-else />
            </template>
          </t-button>
          <h1 class="ys-page-title">{{ currentTitle }}</h1>
        </div>

        <div class="ys-header-right">
          <t-tag variant="light-outline" theme="primary" size="small">
            {{ roleLabel(authStore.user?.roleCode) }}
          </t-tag>
          <span class="ys-dept-label">{{ authStore.user?.deptName || '总部' }}</span>

          <t-button variant="text" class="ys-user-trigger" @click="openProfileDrawer">
            <template #icon><UserIcon /></template>
            <span>{{ authStore.user?.nickname || authStore.user?.username }}</span>
          </t-button>

          <t-button variant="text" theme="default" @click="handleLogout">
            <template #icon><LogoutIcon /></template>
            退出
          </t-button>
        </div>
      </t-header>

      <t-content class="ys-content" :class="{ 'ys-content-flush': route.path === '/chat' }">
        <router-view />
      </t-content>
    </t-layout>

    <t-drawer
      v-model:visible="profileDrawerVisible"
      header="个人资料与安全"
      size="440px"
      :footer="false"
    >
      <t-tabs v-model="profileTab">
        <t-tab-panel value="profile" label="基本资料">
          <t-form class="ys-drawer-form" label-align="top" @submit="saveProfile">
            <t-form-item label="登录账号">
              <t-input :model-value="authStore.user?.username" disabled />
            </t-form-item>
            <t-form-item label="所属部门与角色">
              <t-input
                :model-value="`${authStore.user?.deptName || '-'} · ${roleLabel(authStore.user?.roleCode)}`"
                disabled
              />
            </t-form-item>
            <t-form-item label="姓名 / 昵称">
              <t-input v-model="profileForm.nickname" placeholder="请输入姓名或昵称" />
            </t-form-item>
            <t-form-item label="企业邮箱">
              <t-input v-model="profileForm.email" placeholder="name@company.cn" />
            </t-form-item>
            <t-form-item label="联系电话">
              <t-input v-model="profileForm.phone" placeholder="请输入手机号" />
            </t-form-item>
            <t-form-item>
              <t-button theme="primary" type="submit" :loading="savingProfile" block>保存资料</t-button>
            </t-form-item>
          </t-form>
        </t-tab-panel>

        <t-tab-panel value="password" label="修改密码">
          <t-form class="ys-drawer-form" label-align="top" @submit="savePassword">
            <t-form-item label="原密码">
              <t-input v-model="pwdForm.oldPassword" type="password" placeholder="请输入当前密码" />
            </t-form-item>
            <t-form-item label="新密码">
              <t-input v-model="pwdForm.newPassword" type="password" placeholder="6~64 位字符" />
            </t-form-item>
            <t-form-item label="确认新密码">
              <t-input v-model="pwdForm.confirmPassword" type="password" placeholder="再次输入新密码" />
            </t-form-item>
            <t-form-item>
              <t-button theme="primary" type="submit" :loading="savingPwd" block>更新登录密码</t-button>
            </t-form-item>
          </t-form>
        </t-tab-panel>
      </t-tabs>
    </t-drawer>
  </t-layout>
</template>

<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin, type MenuValue } from 'tdesign-vue-next'
import {
  AdjustmentIcon,
  BookOpenIcon,
  ChatMessageIcon,
  DashboardIcon,
  HistoryIcon,
  LogoutIcon,
  MenuFoldIcon,
  MenuUnfoldIcon,
  TaskCheckedIcon,
  UserIcon,
  UsergroupIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { UserVO } from '@/types/api'
import { roleLabel } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const collapsed = ref(false)
const profileDrawerVisible = ref(false)
const profileTab = ref('profile')
const savingProfile = ref(false)
const savingPwd = ref(false)

const profileForm = reactive({ nickname: '', email: '', phone: '' })
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

const activePath = computed(() => route.path)
const currentTitle = computed(() => String(route.meta.title || '工作台'))

function handleMenuChange(val: MenuValue) {
  const path = String(val)
  if (path && path !== route.path) {
    router.push(path)
  }
}

async function openProfileDrawer() {
  profileDrawerVisible.value = true
  try {
    const { data } = await request.get<ApiResult<UserVO>>('/auth/me')
    profileForm.nickname = data.data.nickname || ''
    profileForm.email = data.data.email || ''
    profileForm.phone = data.data.phone || ''
  } catch {
    profileForm.nickname = authStore.user?.nickname || ''
    profileForm.email = authStore.user?.email || ''
    profileForm.phone = authStore.user?.phone || ''
  }
}

async function saveProfile() {
  if (!profileForm.nickname.trim()) {
    MessagePlugin.warning('昵称不能为空')
    return
  }
  savingProfile.value = true
  try {
    const { data } = await request.put<ApiResult<UserVO>>('/auth/profile', {
      nickname: profileForm.nickname.trim(),
      email: profileForm.email.trim(),
      phone: profileForm.phone.trim()
    })
    authStore.updateLocalProfile({
      nickname: data.data.nickname,
      email: data.data.email,
      phone: data.data.phone
    })
    MessagePlugin.success('个人资料已更新')
  } finally {
    savingProfile.value = false
  }
}

async function savePassword() {
  if (!pwdForm.oldPassword || pwdForm.newPassword.length < 6) {
    MessagePlugin.warning('请输入原密码及至少 6 位新密码')
    return
  }
  if (pwdForm.newPassword !== pwdForm.confirmPassword) {
    MessagePlugin.warning('两次输入的新密码不一致')
    return
  }
  savingPwd.value = true
  try {
    await request.put('/auth/password', {
      oldPassword: pwdForm.oldPassword,
      newPassword: pwdForm.newPassword
    })
    MessagePlugin.success('密码修改成功')
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
    profileDrawerVisible.value = false
  } finally {
    savingPwd.value = false
  }
}

function handleLogout() {
  authStore.logout()
  router.push('/login')
}
</script>

<style scoped>
.ys-shell {
  height: 100vh;
  overflow: hidden;
  background: var(--ys-bg-canvas);
}

.ys-aside {
  background: var(--ys-bg-rail);
  border-right: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  transition: width var(--ys-transition);
  overflow: hidden;
}

.ys-brand {
  height: 56px;
  padding: 0 18px;
  display: flex;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid var(--ys-border);
  cursor: pointer;
  flex-shrink: 0;
}

.ys-brand.collapsed {
  justify-content: center;
  padding: 0;
}

.ys-logo-mark {
  flex-shrink: 0;
}

.ys-brand-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.ys-brand-name {
  font-size: 15px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ys-ink-primary);
  line-height: 1.2;
}

.ys-brand-sub {
  font-size: 11px;
  color: var(--ys-ink-muted);
  line-height: 1.3;
}

.ys-nav-menu {
  flex: 1;
  width: 100% !important;
  overflow-y: auto;
  padding-top: 8px;
}

.ys-main-wrap {
  min-width: 0;
  height: 100vh;
  display: flex;
  flex-direction: column;
}

.ys-header {
  height: 56px;
  background: var(--ys-bg-surface);
  border-bottom: 1px solid var(--ys-border);
  padding: 0 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
}

.ys-header-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.ys-page-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  letter-spacing: -0.01em;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ys-header-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.ys-dept-label {
  font-size: 13px;
  color: var(--ys-ink-secondary);
  white-space: nowrap;
  max-width: 180px;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ys-user-trigger {
  font-weight: 500;
}

.ys-content {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
}

.ys-content-flush {
  padding: 16px;
  overflow: hidden;
}

.ys-drawer-form {
  padding-top: 16px;
}

@media (max-width: 768px) {
  .ys-dept-label {
    display: none;
  }
  .ys-content {
    padding: 12px;
  }
}
</style>
