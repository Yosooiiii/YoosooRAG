<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="ys-toolbar tab-bar">
        <t-tabs v-model="activeTab" class="clean-tabs">
          <t-tab-panel value="system" label="AI 与制度参数配置" />
          <t-tab-panel value="account" label="个人资料与密码" />
        </t-tabs>

        <t-button
          v-if="activeTab === 'system' && authStore.isAdmin"
          theme="primary"
          :loading="savingConfigs"
          @click="saveAllConfigs"
        >
          保存全部参数
        </t-button>
      </div>

      <template v-if="activeTab === 'system'">
        <t-alert
          v-if="!authStore.isAdmin"
          theme="info"
          class="mb-14"
          message="您当前处于只读视图，修改 RAG 切片参数、大模型温度或差旅报销阈值需使用管理员账号。"
        />

        <t-skeleton v-if="loadingConfigs" animation="flashed" :row-col="[{ height: '100px' }, { height: '100px' }]" />

        <div v-else class="config-groups">
          <div v-for="grp in groupedConfigs" :key="grp.key" class="config-group">
            <div class="group-head">
              <h3>{{ grp.title }}</h3>
              <span>{{ grp.desc }}</span>
            </div>

            <div class="config-rows">
              <div v-for="cfg in grp.items" :key="cfg.configKey" class="config-row">
                <div class="config-meta">
                  <div class="config-title">{{ cfg.description || cfg.configKey }}</div>
                  <div class="mono config-key">{{ cfg.configKey }}</div>
                </div>
                <div class="config-control">
                  <t-textarea
                    v-if="cfg.configKey.includes('prompt')"
                    v-model="draftValues[cfg.configKey]"
                    :disabled="!authStore.isAdmin"
                    :autosize="{ minRows: 3, maxRows: 6 }"
                  />
                  <t-input
                    v-else
                    v-model="draftValues[cfg.configKey]"
                    :disabled="!authStore.isAdmin"
                    class="tabular-nums"
                  />
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>

      <template v-else>
        <div class="account-grid">
          <div class="account-panel">
            <h3 class="sub-title">基本资料</h3>
            <t-form label-align="top" @submit="saveProfile">
              <t-form-item label="用户名">
                <t-input :model-value="authStore.user?.username" disabled />
              </t-form-item>
              <t-form-item label="姓名 / 昵称">
                <t-input v-model="profileForm.nickname" placeholder="请输入姓名或昵称" />
              </t-form-item>
              <t-form-item label="企业邮箱">
                <t-input v-model="profileForm.email" placeholder="name@yosoo.cn" />
              </t-form-item>
              <t-form-item label="联系电话">
                <t-input v-model="profileForm.phone" placeholder="请输入联系电话" />
              </t-form-item>
              <t-form-item>
                <t-button theme="primary" type="submit" :loading="savingProfile">保存个人资料</t-button>
              </t-form-item>
            </t-form>
          </div>

          <div class="account-panel">
            <h3 class="sub-title">修改登录密码</h3>
            <t-form label-align="top" @submit="savePassword">
              <t-form-item label="当前密码">
                <t-input v-model="pwdForm.oldPassword" type="password" placeholder="请输入原密码" />
              </t-form-item>
              <t-form-item label="新密码">
                <t-input v-model="pwdForm.newPassword" type="password" placeholder="6~64 位新密码" />
              </t-form-item>
              <t-form-item label="确认新密码">
                <t-input v-model="pwdForm.confirmPassword" type="password" placeholder="再次输入新密码" />
              </t-form-item>
              <t-form-item>
                <t-button theme="primary" variant="outline" type="submit" :loading="savingPwd">更新密码</t-button>
              </t-form-item>
            </t-form>
          </div>
        </div>
      </template>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin } from 'tdesign-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { SysConfig, UserVO } from '@/types/api'

const authStore = useAuthStore()

const activeTab = ref('system')
const loadingConfigs = ref(false)
const savingConfigs = ref(false)
const configs = ref<SysConfig[]>([])
const draftValues = reactive<Record<string, string>>({})

const savingProfile = ref(false)
const savingPwd = ref(false)
const profileForm = reactive({ nickname: '', email: '', phone: '' })
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

const groupMeta: Record<string, { title: string; desc: string; order: number }> = {
  RAG: { title: 'RAG 检索与切片引擎', desc: '控制召回数量、默认切片窗口与上下文重叠长度', order: 1 },
  AI: { title: 'AI 模型推理配置', desc: '控制大模型生成温度与企业问答系统提示词', order: 2 },
  POLICY: { title: 'OA 合规预审制度阈值', desc: '动态生效于 Flowable AI 合规预审与规则兜底引擎', order: 3 }
}

const groupedConfigs = computed(() => {
  const map = new Map<string, SysConfig[]>()
  for (const cfg of configs.value) {
    const g = cfg.configGroup || 'AI'
    if (!map.has(g)) map.set(g, [])
    map.get(g)!.push(cfg)
  }
  return Array.from(map.entries())
    .map(([key, items]) => ({
      key,
      title: groupMeta[key]?.title || key,
      desc: groupMeta[key]?.desc || '',
      order: groupMeta[key]?.order || 9,
      items
    }))
    .sort((a, b) => a.order - b.order)
})

async function loadConfigs() {
  loadingConfigs.value = true
  try {
    const { data } = await request.get<ApiResult<SysConfig[]>>('/admin/configs')
    configs.value = data.data || []
    for (const c of configs.value) {
      draftValues[c.configKey] = c.configValue
    }
  } finally {
    loadingConfigs.value = false
  }
}

async function saveAllConfigs() {
  savingConfigs.value = true
  try {
    const payload: Record<string, string> = {}
    for (const c of configs.value) {
      payload[c.configKey] = draftValues[c.configKey] ?? c.configValue
    }
    const { data } = await request.put<ApiResult<SysConfig[]>>('/admin/configs', payload)
    configs.value = data.data || configs.value
    MessagePlugin.success('系统参数已保存并即时生效')
  } finally {
    savingConfigs.value = false
  }
}

async function loadMe() {
  const { data } = await request.get<ApiResult<UserVO>>('/auth/me')
  profileForm.nickname = data.data.nickname || ''
  profileForm.email = data.data.email || ''
  profileForm.phone = data.data.phone || ''
}

async function saveProfile() {
  if (!profileForm.nickname.trim()) {
    MessagePlugin.warning('姓名 / 昵称不能为空')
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
    MessagePlugin.success('密码已更新')
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
  } finally {
    savingPwd.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadConfigs(), loadMe()])
})
</script>

<style scoped>
.tab-bar {
  border-bottom: 1px solid var(--ys-border);
  padding-bottom: 8px;
  margin-bottom: 16px;
}

.clean-tabs :deep(.t-tabs__nav-container.t-is-top::after) {
  display: none;
}

.mb-14 {
  margin-bottom: 14px;
}

.config-groups {
  display: flex;
  flex-direction: column;
  gap: 22px;
}

.config-group {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  overflow: hidden;
}

.group-head {
  background: var(--ys-bg-subtle);
  border-bottom: 1px solid var(--ys-border);
  padding: 12px 16px;
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.group-head h3 {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.group-head span {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.config-rows {
  display: flex;
  flex-direction: column;
}

.config-row {
  display: grid;
  grid-template-columns: minmax(220px, 1fr) minmax(280px, 1.2fr);
  gap: 16px;
  align-items: start;
  padding: 14px 16px;
  border-bottom: 1px solid var(--ys-border);
}

.config-row:last-child {
  border-bottom: none;
}

.config-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ys-ink-primary);
  margin-bottom: 3px;
}

.config-key {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.account-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 24px;
  max-width: 900px;
}

.account-panel {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 18px 20px;
}

.sub-title {
  margin: 0 0 14px;
  font-size: 15px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

@media (max-width: 820px) {
  .config-row,
  .account-grid {
    grid-template-columns: 1fr;
  }
}
</style>
