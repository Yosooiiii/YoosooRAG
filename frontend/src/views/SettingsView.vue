<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="ys-toolbar tab-bar">
        <t-tabs v-model="activeTab" class="clean-tabs">
          <t-tab-panel value="system" label="系统参数与 AI 配置" />
          <t-tab-panel value="account" label="个人资料与密码" />
        </t-tabs>

        <div v-if="activeTab === 'system' && authStore.isAdmin" class="ys-toolbar-group">
          <t-button variant="outline" :loading="refreshingCache" @click="refreshConfigCache">
            <template #icon><RefreshIcon /></template>
            刷新缓存
          </t-button>
          <t-button variant="outline" @click="openCreateDrawer">
            <template #icon><AddIcon /></template>
            新增参数
          </t-button>
          <t-button theme="primary" :loading="savingConfigs" @click="saveAllConfigs">
            保存全部参数
          </t-button>
        </div>
      </div>

      <template v-if="activeTab === 'system'">
        <t-alert
          v-if="!authStore.isAdmin"
          theme="info"
          class="mb-14"
          message="您当前处于只读视图，修改安全策略、文件限制、RAG 参数或差旅报销阈值需使用管理员账号。"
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
                  <div class="config-title-line">
                    <span class="config-title">{{ cfg.description || cfg.configKey }}</span>
                    <t-popconfirm
                      v-if="authStore.isAdmin && cfg.configGroup === 'CUSTOM'"
                      :content="`确认删除自定义参数「${cfg.configKey}」？`"
                      @confirm="deleteConfig(cfg)"
                    >
                      <t-link theme="danger" size="small" hover="color">删除</t-link>
                    </t-popconfirm>
                  </div>
                  <div class="mono config-key">{{ cfg.configKey }}</div>
                </div>
                <div class="config-control">
                  <t-textarea
                    v-if="cfg.configKey.includes('prompt') || (draftValues[cfg.configKey] || '').length > 90"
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

    <t-drawer
      v-model:visible="createDrawerVisible"
      header="新增系统参数"
      size="440px"
      :close-btn="true"
    >
      <t-form label-align="top" class="drawer-form">
        <t-form-item label="参数分组">
          <t-select v-model="newConfigForm.configGroup">
            <t-option value="CUSTOM" label="自定义扩展 (CUSTOM)" />
            <t-option value="SECURITY" label="安全与认证策略 (SECURITY)" />
            <t-option value="FILE" label="文件与存储限制 (FILE)" />
            <t-option value="RAG" label="RAG 检索与切片 (RAG)" />
            <t-option value="AI" label="AI 模型推理 (AI)" />
            <t-option value="POLICY" label="OA 合规制度阈值 (POLICY)" />
          </t-select>
        </t-form-item>
        <t-form-item label="参数键名 (Key)">
          <t-input v-model="newConfigForm.configKey" placeholder="如 custom.feature.timeout_ms" />
        </t-form-item>
        <t-form-item label="参数值 (Value)">
          <t-textarea v-model="newConfigForm.configValue" :autosize="{ minRows: 2, maxRows: 5 }" placeholder="请输入参数值" />
        </t-form-item>
        <t-form-item label="参数说明">
          <t-input v-model="newConfigForm.description" placeholder="简述该参数的业务含义" />
        </t-form-item>
      </t-form>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="createDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="creatingConfig" @click="createConfig">创建参数</t-button>
        </div>
      </template>
    </t-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin } from 'tdesign-vue-next'
import { AddIcon, RefreshIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { SysConfig, UserVO } from '@/types/api'

const authStore = useAuthStore()

const activeTab = ref('system')
const loadingConfigs = ref(false)
const savingConfigs = ref(false)
const refreshingCache = ref(false)
const configs = ref<SysConfig[]>([])
const draftValues = reactive<Record<string, string>>({})

const createDrawerVisible = ref(false)
const creatingConfig = ref(false)
const newConfigForm = reactive({
  configGroup: 'CUSTOM',
  configKey: '',
  configValue: '',
  description: ''
})

const savingProfile = ref(false)
const savingPwd = ref(false)
const profileForm = reactive({ nickname: '', email: '', phone: '' })
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

const groupMeta: Record<string, { title: string; desc: string; order: number }> = {
  SECURITY: { title: '安全与认证策略', desc: '登录失败锁定阈值、锁定时长、密码复杂度与会话有效期', order: 1 },
  FILE: { title: '文件与存储限制', desc: '单文件上传上限、允许扩展名白名单与归档策略', order: 2 },
  RAG: { title: 'RAG 检索与切片引擎', desc: '控制召回数量、默认切片窗口与上下文重叠长度', order: 3 },
  AI: { title: 'AI 模型推理配置', desc: '控制大模型生成温度与企业问答系统提示词', order: 4 },
  POLICY: { title: 'OA 合规预审制度阈值', desc: '动态生效于 Flowable AI 合规预审与规则兜底引擎', order: 5 },
  CUSTOM: { title: '自定义扩展参数', desc: '管理员按需添加的业务扩展键值配置', order: 6 }
}

const groupedConfigs = computed(() => {
  const map = new Map<string, SysConfig[]>()
  for (const cfg of configs.value) {
    const g = cfg.configGroup || 'CUSTOM'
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

async function refreshConfigCache() {
  refreshingCache.value = true
  try {
    await request.post('/admin/configs/refresh-cache')
    await loadConfigs()
    MessagePlugin.success('系统参数缓存已刷新')
  } finally {
    refreshingCache.value = false
  }
}

function openCreateDrawer() {
  newConfigForm.configGroup = 'CUSTOM'
  newConfigForm.configKey = ''
  newConfigForm.configValue = ''
  newConfigForm.description = ''
  createDrawerVisible.value = true
}

async function createConfig() {
  if (!newConfigForm.configKey.trim()) {
    MessagePlugin.warning('请填写参数键名')
    return
  }
  creatingConfig.value = true
  try {
    await request.post('/admin/configs', {
      configGroup: newConfigForm.configGroup,
      configKey: newConfigForm.configKey.trim(),
      configValue: newConfigForm.configValue,
      description: newConfigForm.description.trim()
    })
    MessagePlugin.success('参数已新增')
    createDrawerVisible.value = false
    await loadConfigs()
  } finally {
    creatingConfig.value = false
  }
}

async function deleteConfig(cfg: SysConfig) {
  await request.delete(`/admin/configs/${cfg.id}`)
  MessagePlugin.success(`参数「${cfg.configKey}」已删除`)
  await loadConfigs()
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
  gap: 20px;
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

.config-title-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 3px;
}

.config-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ys-ink-primary);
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

.drawer-form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 820px) {
  .config-row,
  .account-grid {
    grid-template-columns: 1fr;
  }
}
</style>
