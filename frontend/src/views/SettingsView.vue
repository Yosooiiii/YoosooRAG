<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="ys-toolbar tab-bar">
        <t-tabs v-model="activeTab" class="clean-tabs">
          <t-tab-panel value="llm" label="大模型与密钥配置" />
          <t-tab-panel value="system" label="系统参数与 AI 配置" />
          <t-tab-panel value="account" label="个人资料与密码" />
        </t-tabs>

        <div v-if="activeTab === 'llm'" class="ys-toolbar-group">
          <t-button variant="outline" :loading="loadingProviders" @click="loadProviders">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
          <t-button v-perm="'sys:config:edit'" theme="primary" @click="openCreateProvider">
            <template #icon><AddIcon /></template>
            新增模型供应商
          </t-button>
        </div>

        <div v-else-if="activeTab === 'system' && authStore.isAdmin" class="ys-toolbar-group">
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

      <template v-if="activeTab === 'llm'">
        <t-alert
          v-if="!authStore.isAdmin"
          theme="info"
          class="mb-14"
          message="您当前处于只读视图，新增、编辑或测试模型供应商及 API Key 需使用管理员账号。"
        />

        <div class="ys-table-wrap">
          <t-table
            row-key="id"
            :data="providers"
            :columns="providerColumns"
            :loading="loadingProviders"
            hover
            size="medium"
          >
            <template #name="{ row }">
              <div class="provider-name-cell">
                <span class="provider-name">{{ row.name }}</span>
                <t-tag v-if="row.isDefault" size="small" theme="primary" variant="light">默认</t-tag>
              </div>
              <div class="mono provider-code">{{ row.providerCode }}</div>
            </template>

            <template #providerType="{ row }">
              <t-tag
                size="small"
                variant="light"
                :theme="row.providerType === 'OLLAMA' ? 'warning' : 'default'"
              >
                {{ row.providerType }}
              </t-tag>
            </template>

            <template #baseUrl="{ row }">
              <span class="mono url-ellipsis" :title="row.baseUrl">{{ row.baseUrl }}</span>
            </template>

            <template #chatModel="{ row }">
              <span class="mono">{{ row.chatModel }}</span>
            </template>

            <template #apiKey="{ row }">
              <span class="mono key-masked">{{ row.apiKey || '-' }}</span>
            </template>

            <template #enabled="{ row }">
              <t-switch
                :value="row.enabled"
                :disabled="!authStore.isAdmin || togglingId === row.id"
                @change="(val: unknown) => toggleProvider(row, Boolean(val))"
              />
            </template>

            <template #op="{ row }">
              <div class="table-ops">
                <t-button
                  v-perm="'sys:config:edit'"
                  size="small"
                  variant="text"
                  theme="primary"
                  :loading="testingId === row.id"
                  @click="testProvider(row)"
                >
                  测试连通
                </t-button>
                <t-button
                  v-if="!row.isDefault"
                  v-perm="'sys:config:edit'"
                  size="small"
                  variant="text"
                  :loading="defaultingId === row.id"
                  @click="setDefaultProvider(row)"
                >
                  设为默认
                </t-button>
                <t-button
                  v-perm="'sys:config:edit'"
                  size="small"
                  variant="text"
                  @click="openEditProvider(row)"
                >
                  编辑
                </t-button>
                <t-popconfirm
                  v-perm="'sys:config:edit'"
                  :content="`确认删除模型供应商「${row.name}」？`"
                  @confirm="deleteProvider(row)"
                >
                  <t-button size="small" variant="text" theme="danger">删除</t-button>
                </t-popconfirm>
              </div>
            </template>
          </t-table>
        </div>
      </template>

      <template v-else-if="activeTab === 'system'">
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

    <t-dialog
      v-model:visible="createDrawerVisible"
      header="新增系统参数"
      width="520px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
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
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="createDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="creatingConfig" @click="createConfig">创建参数</t-button>
        </div>
      </template>
    </t-dialog>

    <t-dialog
      v-model:visible="providerDrawerVisible"
      :header="editingProviderId ? '编辑模型供应商' : '新增模型供应商'"
      width="620px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <div class="preset-bar">
        <span class="preset-label">快捷预设</span>
        <div class="preset-btns">
          <t-button
            v-for="preset in providerPresets"
            :key="preset.providerCode"
            size="small"
            variant="outline"
            @click="applyProviderPreset(preset)"
          >
            {{ preset.label }}
          </t-button>
        </div>
      </div>

      <t-form label-align="top" class="drawer-form">
        <div class="form-row-2">
          <t-form-item label="供应商名称" required-mark>
            <t-input v-model="providerForm.name" placeholder="如 DeepSeek 官方" />
          </t-form-item>
          <t-form-item label="供应商编码 (providerCode)" required-mark>
            <t-input
              v-model="providerForm.providerCode"
              :disabled="Boolean(editingProviderId)"
              placeholder="如 deepseek"
            />
          </t-form-item>
        </div>

        <t-form-item label="协议类型">
          <t-select v-model="providerForm.providerType">
            <t-option value="OPENAI_COMPATIBLE" label="OpenAI 兼容协议 (OPENAI_COMPATIBLE)" />
            <t-option value="OLLAMA" label="本地 Ollama (OLLAMA)" />
            <t-option value="AZURE_OPENAI" label="Azure OpenAI (AZURE_OPENAI)" />
          </t-select>
        </t-form-item>

        <t-form-item label="接口地址 (Base URL)" required-mark>
          <t-input v-model="providerForm.baseUrl" placeholder="https://api.deepseek.com/v1" class="mono" />
        </t-form-item>

        <t-form-item label="API Key" help="留空或保持脱敏串则不修改原密钥">
          <t-input
            v-model="providerForm.apiKey"
            type="password"
            placeholder="请输入 API Key（本地 Ollama 可留空）"
          />
        </t-form-item>

        <t-form-item label="默认对话模型 (chatModel)" required-mark>
          <t-input v-model="providerForm.chatModel" placeholder="如 deepseek-chat" class="mono" />
        </t-form-item>

        <t-form-item label="可选模型列表 (availableModels)" help="多个模型使用英文逗号分隔，将展示在对话页模型切换器中">
          <t-input
            v-model="providerForm.availableModels"
            placeholder="deepseek-chat,deepseek-reasoner"
            class="mono"
          />
        </t-form-item>

        <t-form-item label="备注">
          <t-input v-model="providerForm.remark" placeholder="用途说明或计费备注（可选）" />
        </t-form-item>

        <div class="switch-row">
          <t-form-item label="启用状态">
            <t-switch v-model="providerForm.enabled" />
          </t-form-item>
          <t-form-item label="设为默认供应商">
            <t-switch v-model="providerForm.isDefault" />
          </t-form-item>
        </div>
      </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="providerDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingProvider" @click="saveProvider">
            {{ editingProviderId ? '保存修改' : '确认创建' }}
          </t-button>
        </div>
      </template>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import { AddIcon, RefreshIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { LlmProvider, LlmProviderTestResult, SysConfig, UserVO } from '@/types/api'

const authStore = useAuthStore()

const activeTab = ref('llm')
const loadingProviders = ref(false)
const providers = ref<LlmProvider[]>([])
const testingId = ref<number | null>(null)
const togglingId = ref<number | null>(null)
const defaultingId = ref<number | null>(null)

const providerDrawerVisible = ref(false)
const editingProviderId = ref<number | null>(null)
const savingProvider = ref(false)
const providerForm = reactive({
  providerCode: '',
  name: '',
  providerType: 'OPENAI_COMPATIBLE',
  baseUrl: '',
  apiKey: '',
  chatModel: '',
  availableModels: '',
  isDefault: false,
  enabled: true,
  remark: ''
})

interface ProviderPreset {
  label: string
  providerCode: string
  name: string
  providerType: string
  baseUrl: string
  chatModel: string
  availableModels: string
}

const providerPresets: ProviderPreset[] = [
  {
    label: 'DeepSeek',
    providerCode: 'deepseek',
    name: 'DeepSeek 官方',
    providerType: 'OPENAI_COMPATIBLE',
    baseUrl: 'https://api.deepseek.com/v1',
    chatModel: 'deepseek-chat',
    availableModels: 'deepseek-chat,deepseek-reasoner'
  },
  {
    label: '硅基流动',
    providerCode: 'siliconflow',
    name: '硅基流动 SiliconFlow',
    providerType: 'OPENAI_COMPATIBLE',
    baseUrl: 'https://api.siliconflow.cn/v1',
    chatModel: 'deepseek-ai/DeepSeek-V3',
    availableModels: 'deepseek-ai/DeepSeek-V3,deepseek-ai/DeepSeek-R1,Qwen/Qwen2.5-72B-Instruct'
  },
  {
    label: '阿里云百炼',
    providerCode: 'dashscope',
    name: '阿里云百炼 DashScope',
    providerType: 'OPENAI_COMPATIBLE',
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    chatModel: 'qwen-plus',
    availableModels: 'qwen-plus,qwen-max,qwen-turbo,deepseek-r1'
  },
  {
    label: 'OpenAI',
    providerCode: 'openai',
    name: 'OpenAI 官方',
    providerType: 'OPENAI_COMPATIBLE',
    baseUrl: 'https://api.openai.com/v1',
    chatModel: 'gpt-4o-mini',
    availableModels: 'gpt-4o-mini,gpt-4o,o3-mini'
  },
  {
    label: '本地 Ollama',
    providerCode: 'ollama',
    name: '本地 Ollama',
    providerType: 'OLLAMA',
    baseUrl: 'http://localhost:11434/v1',
    chatModel: 'qwen2.5:7b',
    availableModels: 'qwen2.5:7b,llama3.1:8b,deepseek-r1:8b'
  }
]

const providerColumns: PrimaryTableCol[] = [
  { colKey: 'name', title: '供应商', minWidth: 180 },
  { colKey: 'providerType', title: '协议类型', width: 150 },
  { colKey: 'baseUrl', title: 'Base URL', minWidth: 210 },
  { colKey: 'chatModel', title: '默认模型', minWidth: 150 },
  { colKey: 'apiKey', title: 'API Key', minWidth: 160 },
  { colKey: 'enabled', title: '启用', width: 84 },
  { colKey: 'op', title: '操作', width: 250, fixed: 'right' }
]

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

async function loadProviders() {
  loadingProviders.value = true
  try {
    const endpoint = authStore.isAdmin ? '/llm/providers' : '/llm/providers/available'
    const { data } = await request.get<ApiResult<LlmProvider[]>>(endpoint)
    providers.value = data.data || []
  } finally {
    loadingProviders.value = false
  }
}

function applyProviderPreset(preset: ProviderPreset) {
  if (!editingProviderId.value) {
    providerForm.providerCode = preset.providerCode
  }
  providerForm.name = preset.name
  providerForm.providerType = preset.providerType
  providerForm.baseUrl = preset.baseUrl
  providerForm.chatModel = preset.chatModel
  providerForm.availableModels = preset.availableModels
}

function openCreateProvider() {
  editingProviderId.value = null
  providerForm.providerCode = ''
  providerForm.name = ''
  providerForm.providerType = 'OPENAI_COMPATIBLE'
  providerForm.baseUrl = ''
  providerForm.apiKey = ''
  providerForm.chatModel = ''
  providerForm.availableModels = ''
  providerForm.isDefault = false
  providerForm.enabled = true
  providerForm.remark = ''
  providerDrawerVisible.value = true
}

function openEditProvider(row: LlmProvider) {
  editingProviderId.value = row.id
  providerForm.providerCode = row.providerCode
  providerForm.name = row.name
  providerForm.providerType = row.providerType || 'OPENAI_COMPATIBLE'
  providerForm.baseUrl = row.baseUrl
  providerForm.apiKey = row.apiKey || ''
  providerForm.chatModel = row.chatModel
  providerForm.availableModels = row.availableModels || ''
  providerForm.isDefault = Boolean(row.isDefault)
  providerForm.enabled = Boolean(row.enabled)
  providerForm.remark = row.remark || ''
  providerDrawerVisible.value = true
}

async function saveProvider() {
  if (!providerForm.name.trim() || !providerForm.providerCode.trim() || !providerForm.baseUrl.trim() || !providerForm.chatModel.trim()) {
    MessagePlugin.warning('请完善供应商名称、编码、接口地址与默认模型')
    return
  }
  savingProvider.value = true
  try {
    const payload = {
      providerCode: providerForm.providerCode.trim(),
      name: providerForm.name.trim(),
      providerType: providerForm.providerType,
      baseUrl: providerForm.baseUrl.trim(),
      apiKey: providerForm.apiKey.trim(),
      chatModel: providerForm.chatModel.trim(),
      availableModels: providerForm.availableModels.trim(),
      isDefault: providerForm.isDefault,
      enabled: providerForm.enabled,
      remark: providerForm.remark.trim()
    }
    if (editingProviderId.value) {
      await request.put(`/llm/providers/${editingProviderId.value}`, payload)
      MessagePlugin.success('模型供应商已更新')
    } else {
      await request.post('/llm/providers', payload)
      MessagePlugin.success('模型供应商已新增')
    }
    providerDrawerVisible.value = false
    await loadProviders()
  } finally {
    savingProvider.value = false
  }
}

async function deleteProvider(row: LlmProvider) {
  await request.delete(`/llm/providers/${row.id}`)
  MessagePlugin.success(`供应商「${row.name}」已删除`)
  await loadProviders()
}

async function setDefaultProvider(row: LlmProvider) {
  defaultingId.value = row.id
  try {
    await request.post(`/llm/providers/${row.id}/set-default`)
    MessagePlugin.success(`已将「${row.name}」设为默认模型供应商`)
    await loadProviders()
  } finally {
    defaultingId.value = null
  }
}

async function toggleProvider(row: LlmProvider, enabled: boolean) {
  togglingId.value = row.id
  try {
    await request.post(`/llm/providers/${row.id}/toggle`, null, { params: { enabled } })
    row.enabled = enabled
    MessagePlugin.success(enabled ? `已启用「${row.name}」` : `已停用「${row.name}」`)
  } finally {
    togglingId.value = null
  }
}

async function testProvider(row: LlmProvider) {
  testingId.value = row.id
  try {
    const { data } = await request.post<ApiResult<LlmProviderTestResult>>(`/llm/providers/${row.id}/test`)
    const res = data.data
    if (res?.ok) {
      MessagePlugin.success(`连通测试成功（${res.latencyMs}ms${res.model ? ` · ${res.model}` : ''}）`)
    } else {
      MessagePlugin.error(`连通测试失败（${res?.latencyMs ?? 0}ms）：${res?.error || '未知错误'}`)
    }
  } finally {
    testingId.value = null
  }
}

onMounted(async () => {
  await Promise.all([loadProviders(), loadConfigs(), loadMe()])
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

.provider-name-cell {
  display: flex;
  align-items: center;
  gap: 6px;
}

.provider-name {
  font-weight: 500;
  color: var(--ys-ink-primary);
}

.provider-code {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

.url-ellipsis {
  display: inline-block;
  max-width: 240px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12.5px;
}

.key-masked {
  font-size: 12px;
  color: var(--ys-ink-secondary);
}

.table-ops {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  flex-wrap: nowrap;
}

.preset-bar {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px;
  margin-bottom: 14px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
}

.preset-label {
  font-size: 12px;
  font-weight: 500;
  color: var(--ys-ink-secondary);
}

.preset-btns {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.form-row-2,
.switch-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

@media (max-width: 820px) {
  .config-row,
  .account-grid,
  .form-row-2,
  .switch-row {
    grid-template-columns: 1fr;
  }
}
</style>
