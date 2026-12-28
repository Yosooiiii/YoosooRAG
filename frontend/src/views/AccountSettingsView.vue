<template>
  <div class="ys-page">
    <div class="acct-grid">
      <section class="ys-surface-pad acct-profile-card">
        <div class="acct-hero">
          <div class="acct-avatar">{{ avatarText }}</div>
          <div class="acct-identity">
            <h2 class="acct-name">{{ authStore.user?.nickname || authStore.user?.username || '-' }}</h2>
            <div class="acct-sub mono">@{{ authStore.user?.username || '-' }}</div>
          </div>
        </div>

        <div class="acct-tags">
          <t-tag theme="primary" variant="light" size="small">
            {{ roleLabel(authStore.user?.roleCode) }}
          </t-tag>
          <t-tag theme="default" variant="outline" size="small">
            {{ authStore.user?.deptName || '总部' }}
          </t-tag>
        </div>

        <dl class="acct-meta">
          <div class="acct-meta-row">
            <dt>企业邮箱</dt>
            <dd>{{ authStore.user?.email || '未填写' }}</dd>
          </div>
          <div class="acct-meta-row">
            <dt>联系电话</dt>
            <dd class="tabular-nums">{{ authStore.user?.phone || '未填写' }}</dd>
          </div>
          <div class="acct-meta-row">
            <dt>角色编码</dt>
            <dd class="mono">{{ authStore.user?.roleCode || '-' }}</dd>
          </div>
          <div class="acct-meta-row">
            <dt>已授权项</dt>
            <dd class="tabular-nums">
              {{ authStore.isAdmin ? '全部权限 (*:*:*)' : `${authStore.permissions.length} 项功能权限` }}
            </dd>
          </div>
        </dl>

        <div class="acct-actions">
          <t-button variant="outline" block @click="handleLogout">
            <template #icon><LogoutIcon /></template>
            退出当前账号
          </t-button>
        </div>
      </section>

      <section class="ys-surface-pad acct-main-card">
        <t-tabs v-model="activeTab">
          <t-tab-panel value="profile" label="基本资料">
            <t-form label-align="top" class="acct-form" @submit="saveProfile">
              <div class="form-row-2">
                <t-form-item label="登录账号">
                  <t-input :model-value="authStore.user?.username" disabled />
                </t-form-item>
                <t-form-item label="所属部门与角色">
                  <t-input
                    :model-value="`${authStore.user?.deptName || '-'} · ${roleLabel(authStore.user?.roleCode)}`"
                    disabled
                  />
                </t-form-item>
              </div>

              <t-form-item label="姓名 / 昵称" required-mark>
                <t-input v-model="profileForm.nickname" placeholder="请输入真实姓名或岗位称呼" />
              </t-form-item>

              <div class="form-row-2">
                <t-form-item label="企业邮箱">
                  <t-input v-model="profileForm.email" placeholder="name@company.cn" />
                </t-form-item>
                <t-form-item label="联系电话">
                  <t-input v-model="profileForm.phone" placeholder="请输入 11 位手机号" />
                </t-form-item>
              </div>

              <div class="form-foot">
                <t-button theme="primary" type="submit" :loading="savingProfile">
                  <template #icon><CheckCircleIcon /></template>
                  保存基本资料
                </t-button>
              </div>
            </t-form>
          </t-tab-panel>

          <t-tab-panel value="password" label="修改登录密码">
            <t-form label-align="top" class="acct-form" @submit="savePassword">
              <t-alert
                theme="info"
                message="建议定期更换密码，新密码长度需为 6~64 位字符；若管理员开启了强密码策略，须同时包含字母与数字且不少于 8 位。"
                style="margin-bottom: 14px"
              />

              <t-form-item label="当前原密码" required-mark>
                <t-input v-model="pwdForm.oldPassword" type="password" placeholder="请输入当前正在使用的密码" />
              </t-form-item>

              <div class="form-row-2">
                <t-form-item label="新密码" required-mark>
                  <t-input v-model="pwdForm.newPassword" type="password" placeholder="请输入 6~64 位新密码" />
                </t-form-item>
                <t-form-item label="确认新密码" required-mark>
                  <t-input v-model="pwdForm.confirmPassword" type="password" placeholder="再次输入新密码" />
                </t-form-item>
              </div>

              <div class="form-foot">
                <t-button theme="primary" type="submit" :loading="savingPwd">
                  <template #icon><LockOnIcon /></template>
                  更新登录密码
                </t-button>
              </div>
            </t-form>
          </t-tab-panel>
        </t-tabs>
      </section>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import { CheckCircleIcon, LockOnIcon, LogoutIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { UserVO } from '@/types/api'
import { roleLabel } from '@/utils/format'

const router = useRouter()
const authStore = useAuthStore()

const activeTab = ref<'profile' | 'password'>('profile')
const savingProfile = ref(false)
const savingPwd = ref(false)

const profileForm = reactive({
  nickname: '',
  email: '',
  phone: ''
})

const pwdForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
})

const avatarText = computed(() => {
  const name = authStore.user?.nickname || authStore.user?.username || 'U'
  return name.slice(0, 1).toUpperCase()
})

function syncFormFromStore() {
  profileForm.nickname = authStore.user?.nickname || ''
  profileForm.email = authStore.user?.email || ''
  profileForm.phone = authStore.user?.phone || ''
}

async function saveProfile() {
  if (!profileForm.nickname.trim()) {
    MessagePlugin.warning('请输入姓名或昵称')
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
    MessagePlugin.success('个人资料已保存')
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
    MessagePlugin.success('登录密码修改成功')
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
  } finally {
    savingPwd.value = false
  }
}

async function handleLogout() {
  await authStore.logout()
  router.push('/login')
}

onMounted(() => {
  syncFormFromStore()
})
</script>

<style scoped>
.acct-grid {
  display: grid;
  grid-template-columns: 300px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.acct-profile-card {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.acct-hero {
  display: flex;
  align-items: center;
  gap: 12px;
}

.acct-avatar {
  width: 48px;
  height: 48px;
  border-radius: 12px;
  background: var(--ys-brand);
  color: #ffffff;
  font-size: 20px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.acct-identity {
  min-width: 0;
}

.acct-name {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.acct-sub {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
  margin-top: 2px;
}

.acct-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.acct-meta {
  margin: 0;
  padding-top: 12px;
  border-top: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.acct-meta-row {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
}

.acct-meta-row dt {
  color: var(--ys-ink-muted);
  flex-shrink: 0;
}

.acct-meta-row dd {
  margin: 0;
  color: var(--ys-ink-primary);
  text-align: right;
  word-break: break-all;
}

.acct-actions {
  padding-top: 12px;
  border-top: 1px solid var(--ys-border);
}

.acct-form {
  padding-top: 16px;
  max-width: 640px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.form-row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.form-foot {
  margin-top: 10px;
}

@media (max-width: 860px) {
  .acct-grid,
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
