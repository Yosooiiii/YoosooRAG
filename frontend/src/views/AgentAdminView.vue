<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="ys-toolbar filter-bar">
        <div class="ys-toolbar-group">
          <t-input
            v-model="filters.keyword"
            clearable
            placeholder="搜索智能体名称、编码或说明..."
            style="width: 240px"
            @enter="loadAgents"
            @clear="loadAgents"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>
          <t-select
            v-model="filters.enabled"
            clearable
            placeholder="全部状态"
            style="width: 132px"
            @change="loadAgents"
          >
            <t-option value="true" label="已启用" />
            <t-option value="false" label="已停用" />
          </t-select>
          <t-button variant="outline" :loading="loading" @click="loadAgents">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-button v-perm="'sys:agent:edit'" theme="primary" @click="openDrawer()">
          <template #icon><AddIcon /></template>
          新建智能体
        </t-button>
      </div>

      <t-skeleton
        v-if="loading && agents.length === 0"
        animation="flashed"
        :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }]"
      />

      <div v-else-if="agents.length > 0" class="ys-table-wrap">
        <t-table
          row-key="id"
          :data="agents"
          :columns="columns"
          :loading="loading"
          hover
          size="medium"
        >
          <template #name="{ row }">
            <div class="agent-name-cell">
              <span class="agent-dot" :style="{ backgroundColor: row.avatarColor || '#0052d9' }" />
              <div class="agent-name-info">
                <div class="agent-name-top">
                  <span class="agent-name-text">{{ row.name }}</span>
                  <t-tag v-if="row.isDefault" size="small" variant="light" theme="primary">默认</t-tag>
                </div>
                <span v-if="row.description" class="agent-desc-sub">{{ row.description }}</span>
              </div>
            </div>
          </template>

          <template #agentCode="{ row }">
            <span class="mono">{{ row.agentCode }}</span>
          </template>

          <template #modelName="{ row }">
            <span class="mono">{{ row.modelName }}</span>
          </template>

          <template #capabilities="{ row }">
            <div class="cap-tags">
              <t-tag v-if="row.enableRag" size="small" variant="light" theme="primary">RAG</t-tag>
              <t-tag v-if="row.strictRagOnly" size="small" variant="light" theme="warning">严格拒答</t-tag>
              <t-tag v-if="row.enablePiiMask" size="small" variant="light" theme="success">PII脱敏</t-tag>
              <span v-if="!row.enableRag && !row.strictRagOnly && !row.enablePiiMask" class="muted-cell">-</span>
            </div>
          </template>

          <template #visibility="{ row }">
            <t-tag size="small" variant="light" :theme="visibilityTheme(row.visibility)">
              {{ visibilityLabel(row.visibility) }}
            </t-tag>
          </template>

          <template #usageCount="{ row }">
            <span class="tabular-nums">{{ row.usageCount ?? 0 }}</span>
          </template>

          <template #enabled="{ row }">
            <t-switch
              :value="row.enabled"
              :disabled="!canEdit"
              size="small"
              @change="(v: unknown) => toggleEnabled(row, Boolean(v))"
            />
          </template>

          <template #op="{ row }">
            <div class="op-actions">
              <t-link theme="primary" hover="color" @click="tryChat(row)">体验对话</t-link>
              <t-link
                v-if="canEdit && !row.isDefault"
                theme="primary"
                hover="color"
                @click="setDefault(row)"
              >
                设为默认
              </t-link>
              <t-link v-if="canEdit" theme="primary" hover="color" @click="openDrawer(row)">编辑</t-link>
              <t-popconfirm
                v-if="canEdit && !row.isDefault"
                :content="`确认删除智能体「${row.name}」？`"
                @confirm="deleteAgent(row.id)"
              >
                <t-link theme="danger" hover="color">删除</t-link>
              </t-popconfirm>
            </div>
          </template>
        </t-table>
      </div>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><CpuIcon size="20px" /></div>
        <p class="ys-empty-title">暂无匹配的智能体配置</p>
        <p class="ys-empty-desc">创建面向财务、法务、HR 或部门专属的 AI 智能体，灵活组合知识库范围、合规拒答与脱敏策略。</p>
        <t-button v-perm="'sys:agent:edit'" theme="primary" size="small" @click="openDrawer()">新建智能体</t-button>
      </div>
    </section>

    <t-dialog
      v-model:visible="drawerVisible"
      :header="editingId ? '编辑智能体' : '新建智能体'"
      width="680px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <div class="section-title">基础信息</div>
        <div class="form-row-2">
          <t-form-item label="智能体名称">
            <t-input v-model="form.name" placeholder="如：财务差旅合规官" />
          </t-form-item>
          <t-form-item label="智能体编码">
            <t-input
              v-model="form.agentCode"
              :disabled="Boolean(editingId)"
              placeholder="英文下划线，如 finance_auditor"
            />
          </t-form-item>
        </div>

        <t-form-item label="标识颜色">
          <div class="color-picker-row">
            <button
              v-for="c in colorSwatches"
              :key="c"
              type="button"
              class="color-swatch"
              :class="{ active: form.avatarColor === c }"
              :style="{ backgroundColor: c }"
              @click="form.avatarColor = c"
            />
            <t-input v-model="form.avatarColor" size="small" style="width: 112px" placeholder="#0052d9" />
          </div>
        </t-form-item>

        <t-form-item label="功能说明">
          <t-input v-model="form.description" placeholder="一句话说明适用场景与职责边界" />
        </t-form-item>

        <div class="form-row-2">
          <t-form-item label="可见范围">
            <t-select v-model="form.visibility">
              <t-option value="PUBLIC" label="全员可见 (PUBLIC)" />
              <t-option value="DEPT" label="仅指定部门 (DEPT)" />
              <t-option value="ADMIN_ONLY" label="仅管理员 (ADMIN_ONLY)" />
            </t-select>
          </t-form-item>
          <t-form-item v-if="form.visibility === 'DEPT'" label="所属部门">
            <t-select v-model="form.deptId" clearable placeholder="请选择授权部门">
              <t-option v-for="d in flatDepts" :key="d.id" :value="d.id" :label="d.deptName" />
            </t-select>
          </t-form-item>
        </div>

        <div class="section-title">模型与 RAG 检索策略</div>
        <div class="form-row-2">
          <t-form-item label="大模型">
            <t-select v-model="form.modelName" filterable creatable placeholder="选择或输入模型名">
              <t-option value="deepseek-chat" label="deepseek-chat" />
              <t-option value="deepseek-reasoner" label="deepseek-reasoner" />
            </t-select>
          </t-form-item>
          <t-form-item label="温度 (Temperature)">
            <t-input-number
              v-model="form.temperature"
              theme="normal"
              :min="0"
              :max="2"
              :step="0.1"
              :decimal-places="2"
              style="width: 100%"
            />
          </t-form-item>
        </div>

        <div class="form-row-3">
          <t-form-item label="最大输出 Token">
            <t-input-number
              v-model="form.maxTokens"
              theme="normal"
              :min="256"
              :max="8192"
              :step="256"
              style="width: 100%"
            />
          </t-form-item>
          <t-form-item label="召回 TopK">
            <t-input-number
              v-model="form.topK"
              theme="normal"
              :min="1"
              :max="12"
              style="width: 100%"
            />
          </t-form-item>
          <t-form-item label="相似度阈值">
            <t-input-number
              v-model="form.similarityThreshold"
              theme="normal"
              :min="0"
              :max="1"
              :step="0.05"
              :decimal-places="2"
              style="width: 100%"
            />
          </t-form-item>
        </div>

        <t-form-item label="限定知识库分类（留空表示全部授权分类）">
          <t-select
            v-model="form.categoryIdList"
            multiple
            clearable
            placeholder="不选则默认检索用户全部授权分类"
          >
            <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </t-select>
        </t-form-item>

        <div class="switch-grid">
          <label class="switch-item">
            <t-switch v-model="form.enableRag" size="small" />
            <span>启用 RAG 检索</span>
          </label>
          <label class="switch-item">
            <t-switch v-model="form.strictRagOnly" size="small" />
            <span>严格制度拒答</span>
          </label>
          <label class="switch-item">
            <t-switch v-model="form.enablePiiMask" size="small" />
            <span>PII 隐私脱敏</span>
          </label>
          <label class="switch-item">
            <t-switch v-model="form.enabled" size="small" />
            <span>启用状态</span>
          </label>
          <label class="switch-item">
            <t-switch v-model="form.isDefault" size="small" />
            <span>设为默认</span>
          </label>
        </div>

        <div class="section-title">提示词与对话引导</div>
        <t-form-item label="系统提示词 (System Prompt)">
          <t-textarea
            v-model="form.systemPrompt"
            :autosize="{ minRows: 4, maxRows: 8 }"
            placeholder="定义智能体的角色定位、回答规范与依据要求..."
          />
        </t-form-item>

        <t-form-item label="欢迎语 (Welcome Message)">
          <t-textarea
            v-model="form.welcomeMessage"
            :autosize="{ minRows: 2, maxRows: 4 }"
            placeholder="用户切换至该智能体时展示的开场欢迎说明"
          />
        </t-form-item>

        <t-form-item label="快捷提问引导（每行一条）">
          <t-textarea
            v-model="form.starterPromptsText"
            :autosize="{ minRows: 3, maxRows: 6 }"
            placeholder="每行输入一条推荐提问，系统将自动保存为 JSON 数组"
          />
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="drawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="saving" @click="saveAgent">保存配置</t-button>
        </div>
      </template>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import { AddIcon, CpuIcon, RefreshIcon, SearchIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { AiAgent, DeptTreeVO, KbCategory } from '@/types/api'
import { visibilityLabel } from '@/utils/format'

const router = useRouter()
const authStore = useAuthStore()

const canEdit = computed(() => authStore.hasPerm('sys:agent:edit'))

const loading = ref(false)
const saving = ref(false)
const agents = ref<AiAgent[]>([])
const categories = ref<KbCategory[]>([])
const flatDepts = ref<{ id: number; deptName: string }[]>([])

const filters = reactive({
  keyword: '',
  enabled: ''
})

const colorSwatches = ['#0052d9', '#1f8a5b', '#b4690e', '#c9353f', '#6d28d9', '#0e7490', '#334155']

const drawerVisible = ref(false)
const editingId = ref<number | null>(null)
const form = reactive({
  name: '',
  agentCode: '',
  avatarColor: '#0052d9',
  description: '',
  visibility: 'PUBLIC',
  deptId: undefined as number | undefined,
  modelName: 'deepseek-chat',
  temperature: 0.2,
  maxTokens: 2048,
  topK: 4,
  similarityThreshold: 0.15,
  categoryIdList: [] as number[],
  enableRag: true,
  strictRagOnly: false,
  enablePiiMask: true,
  enabled: true,
  isDefault: false,
  systemPrompt: '',
  welcomeMessage: '',
  starterPromptsText: ''
})

const columns: PrimaryTableCol<AiAgent>[] = [
  { colKey: 'name', title: '智能体', minWidth: 220 },
  { colKey: 'agentCode', title: '编码', width: 150, ellipsis: true },
  { colKey: 'modelName', title: '模型', width: 148, ellipsis: true },
  { colKey: 'capabilities', title: '能力策略', width: 196 },
  { colKey: 'visibility', title: '可见范围', width: 104 },
  { colKey: 'usageCount', title: '使用次数', width: 92, align: 'right' },
  { colKey: 'enabled', title: '状态', width: 76 },
  { colKey: 'op', title: '操作', width: 228, fixed: 'right' }
]

function visibilityTheme(v?: string): 'primary' | 'warning' | 'danger' | 'default' {
  if (v === 'PUBLIC') return 'primary'
  if (v === 'DEPT') return 'warning'
  if (v === 'ADMIN_ONLY') return 'danger'
  return 'default'
}

function flattenDepts(nodes: DeptTreeVO[]): { id: number; deptName: string }[] {
  const result: { id: number; deptName: string }[] = []
  const walk = (list: DeptTreeVO[], depth = 0) => {
    for (const item of list) {
      const prefix = depth > 0 ? `${'　'.repeat(depth)}└ ` : ''
      result.push({ id: item.id, deptName: `${prefix}${item.deptName}` })
      if (item.children?.length) walk(item.children, depth + 1)
    }
  }
  walk(nodes)
  return result
}

async function loadAgents() {
  loading.value = true
  try {
    const params: Record<string, string | boolean> = {}
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    if (filters.enabled === 'true') params.enabled = true
    if (filters.enabled === 'false') params.enabled = false
    const { data } = await request.get<ApiResult<AiAgent[]>>('/agents', { params })
    agents.value = data.data || []
  } finally {
    loading.value = false
  }
}

async function loadOptions() {
  const [catRes, deptRes] = await Promise.allSettled([
    request.get<ApiResult<KbCategory[]>>('/rag/categories'),
    request.get<ApiResult<DeptTreeVO[]>>('/admin/depts/tree')
  ])
  if (catRes.status === 'fulfilled') {
    categories.value = catRes.value.data.data || []
  }
  if (deptRes.status === 'fulfilled') {
    flatDepts.value = flattenDepts(deptRes.value.data.data || [])
  }
}

function parseCategoryIds(raw?: string): number[] {
  if (!raw) return []
  return raw
    .split(',')
    .map((s) => Number(s.trim()))
    .filter((n) => !Number.isNaN(n) && n > 0)
}

function parseStarterPromptsToLines(json?: string): string {
  if (!json) return ''
  try {
    const arr = JSON.parse(json)
    if (Array.isArray(arr)) {
      return arr.map((item) => String(item).trim()).filter(Boolean).join('\n')
    }
  } catch {
    // ignore malformed json
  }
  return ''
}

function openDrawer(row?: AiAgent) {
  if (row) {
    editingId.value = row.id
    form.name = row.name
    form.agentCode = row.agentCode
    form.avatarColor = row.avatarColor || '#0052d9'
    form.description = row.description || ''
    form.visibility = row.visibility || 'PUBLIC'
    form.deptId = row.deptId ?? undefined
    form.modelName = row.modelName || 'deepseek-chat'
    form.temperature = Number(row.temperature ?? 0.2)
    form.maxTokens = Number(row.maxTokens ?? 2048)
    form.topK = Number(row.topK ?? 4)
    form.similarityThreshold = Number(row.similarityThreshold ?? 0.15)
    form.categoryIdList = parseCategoryIds(row.categoryIds)
    form.enableRag = Boolean(row.enableRag)
    form.strictRagOnly = Boolean(row.strictRagOnly)
    form.enablePiiMask = Boolean(row.enablePiiMask)
    form.enabled = Boolean(row.enabled)
    form.isDefault = Boolean(row.isDefault)
    form.systemPrompt = row.systemPrompt || ''
    form.welcomeMessage = row.welcomeMessage || ''
    form.starterPromptsText = parseStarterPromptsToLines(row.starterPromptsJson)
  } else {
    editingId.value = null
    form.name = ''
    form.agentCode = ''
    form.avatarColor = '#0052d9'
    form.description = ''
    form.visibility = 'PUBLIC'
    form.deptId = undefined
    form.modelName = 'deepseek-chat'
    form.temperature = 0.2
    form.maxTokens = 2048
    form.topK = 4
    form.similarityThreshold = 0.15
    form.categoryIdList = []
    form.enableRag = true
    form.strictRagOnly = false
    form.enablePiiMask = true
    form.enabled = true
    form.isDefault = false
    form.systemPrompt = '你是企业专属 AI 助手。请严格依据授权企业制度原文回答问题，并在结尾注明引用制度标题。'
    form.welcomeMessage = ''
    form.starterPromptsText = ''
  }
  drawerVisible.value = true
}

async function saveAgent() {
  if (!form.name.trim()) {
    MessagePlugin.warning('请填写智能体名称')
    return
  }
  if (!form.systemPrompt.trim()) {
    MessagePlugin.warning('请填写系统提示词')
    return
  }
  if (form.visibility === 'DEPT' && !form.deptId) {
    MessagePlugin.warning('部门可见智能体必须选择所属部门')
    return
  }

  const starterList = form.starterPromptsText
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean)

  const payload = {
    agentCode: form.agentCode.trim() || undefined,
    name: form.name.trim(),
    avatarColor: form.avatarColor.trim() || '#0052d9',
    description: form.description.trim(),
    systemPrompt: form.systemPrompt.trim(),
    modelName: form.modelName.trim() || 'deepseek-chat',
    temperature: form.temperature,
    maxTokens: form.maxTokens,
    topK: form.topK,
    similarityThreshold: form.similarityThreshold,
    enableRag: form.enableRag,
    strictRagOnly: form.strictRagOnly,
    enablePiiMask: form.enablePiiMask,
    categoryIds: form.categoryIdList.join(','),
    visibility: form.visibility,
    deptId: form.visibility === 'DEPT' ? form.deptId ?? null : null,
    welcomeMessage: form.welcomeMessage.trim(),
    starterPromptsJson: JSON.stringify(starterList),
    enabled: form.enabled,
    isDefault: form.isDefault
  }

  saving.value = true
  try {
    if (editingId.value) {
      await request.put(`/agents/${editingId.value}`, payload)
      MessagePlugin.success('智能体配置已更新')
    } else {
      await request.post('/agents', payload)
      MessagePlugin.success('智能体已创建')
    }
    drawerVisible.value = false
    await loadAgents()
  } finally {
    saving.value = false
  }
}

async function toggleEnabled(row: AiAgent, enabled: boolean) {
  await request.post(`/agents/${row.id}/toggle`, { enabled })
  row.enabled = enabled
  MessagePlugin.success(enabled ? '智能体已启用' : '智能体已停用')
}

async function setDefault(row: AiAgent) {
  await request.post(`/agents/${row.id}/set-default`)
  MessagePlugin.success(`已将「${row.name}」设为默认智能体`)
  await loadAgents()
}

async function deleteAgent(id: number) {
  await request.delete(`/agents/${id}`)
  MessagePlugin.success('智能体已删除')
  await loadAgents()
}

function tryChat(row: AiAgent) {
  router.push(`/chat?agentId=${row.id}`)
}

onMounted(() => {
  loadAgents()
  loadOptions()
})
</script>

<style scoped>
.filter-bar {
  margin-bottom: 14px;
}

.agent-name-cell {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.agent-dot {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  margin-top: 6px;
  flex-shrink: 0;
}

.agent-name-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.agent-name-top {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.agent-name-text {
  font-weight: 500;
  color: var(--ys-ink-primary);
}

.agent-desc-sub {
  font-size: 12px;
  color: var(--ys-ink-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 260px;
}

.cap-tags {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}

.muted-cell {
  color: var(--ys-ink-muted);
}

.op-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.drawer-form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.section-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  padding: 6px 0 4px;
  margin-top: 6px;
  border-bottom: 1px solid var(--ys-border);
}

.section-title:first-child {
  margin-top: 0;
}

.form-row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.form-row-3 {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.color-picker-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.color-swatch {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  border: 2px solid transparent;
  cursor: pointer;
  padding: 0;
  transition: transform var(--ys-transition), border-color var(--ys-transition);
}

.color-swatch:hover {
  transform: scale(1.08);
}

.color-swatch.active {
  border-color: var(--ys-ink-primary);
  box-shadow: 0 0 0 2px #ffffff inset;
}

.switch-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 14px 20px;
  padding: 6px 0 4px;
}

.switch-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--ys-ink-secondary);
  cursor: pointer;
}

.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 540px) {
  .form-row-2,
  .form-row-3 {
    grid-template-columns: 1fr;
  }
}
</style>
