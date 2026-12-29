<template>
  <div class="chat-shell">
    <aside class="ys-surface session-rail">
      <div class="rail-top">
        <t-button theme="primary" block @click="startNewSession">
          <template #icon><AddIcon /></template>
          新建制度对话
        </t-button>

        <div class="scope-box">
          <label class="scope-label">检索范围</label>
          <t-select
            v-model="selectedCategoryId"
            size="small"
            clearable
            placeholder="全部授权分类"
          >
            <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </t-select>
        </div>
      </div>

      <div class="session-list">
        <t-skeleton v-if="loadingSessions" animation="flashed" :row-col="[{ height: '36px' }, { height: '36px' }, { height: '36px' }]" />
        <template v-else-if="sessions.length > 0">
          <div
            v-for="s in sessions"
            :key="s.id"
            class="session-row"
            :class="{ active: activeSessionId === s.id }"
            @click="selectSession(s)"
          >
            <template v-if="renamingId === s.id">
              <t-input
                v-model="renameTitle"
                size="small"
                autofocus
                @enter="commitRename(s)"
                @blur="commitRename(s)"
                @click.stop
              />
            </template>
            <template v-else>
              <ChatMessageIcon size="15px" class="session-icon" />
              <span class="session-title">{{ s.title }}</span>
              <div class="session-ops" @click.stop>
                <t-button size="small" variant="text" shape="square" @click="beginRename(s)">
                  <template #icon><EditIcon size="13px" /></template>
                </t-button>
                <t-popconfirm content="确认删除该对话及其历史消息？" @confirm="removeSession(s.id)">
                  <t-button size="small" variant="text" theme="danger" shape="square">
                    <template #icon><DeleteIcon size="13px" /></template>
                  </t-button>
                </t-popconfirm>
              </div>
            </template>
          </div>
        </template>
        <div v-else class="rail-empty">
          暂无历史对话，提问后将自动创建并保留多轮上下文。
        </div>
      </div>
    </aside>

    <section class="ys-surface chat-main">
      <header class="chat-head">
        <div class="chat-head-left">
          <t-button size="small" variant="outline" class="mobile-session-btn" @click="mobileSessionDrawer = true">
            <template #icon><ViewListIcon /></template>
            会话 ({{ sessions.length }})
          </t-button>
          <h2 class="chat-head-title">{{ activeSessionTitle }}</h2>
          <div v-if="agents.length > 0" class="agent-switcher">
            <t-select
              v-model="activeAgentId"
              size="small"
              class="agent-select"
              placeholder="选择智能体"
              @change="onAgentChange"
            >
              <template #prefixIcon>
                <span
                  class="agent-dot"
                  :style="{ backgroundColor: activeAgent?.avatarColor || '#0052d9' }"
                />
              </template>
              <t-option
                v-for="a in agents"
                :key="a.id"
                :value="a.id"
                :label="a.name"
              >
                <div class="agent-opt">
                  <span class="agent-dot" :style="{ backgroundColor: a.avatarColor || '#0052d9' }" />
                  <span class="agent-opt-name">{{ a.name }}</span>
                  <t-tag v-if="a.isDefault" size="small" variant="light" theme="primary">默认</t-tag>
                </div>
              </t-option>
            </t-select>
            <t-tag v-if="activeAgent?.strictRagOnly" size="small" variant="light" theme="warning">严格溯源</t-tag>
            <t-tag v-if="activeAgent?.enablePiiMask" size="small" variant="light" theme="success">PII脱敏</t-tag>
          </div>
          <t-select
            v-if="modelOptions.length > 0"
            v-model="selectedModelKey"
            size="small"
            style="width: 210px"
            clearable
            placeholder="默认模型"
          >
            <t-option-group
              v-for="group in modelGroups"
              :key="group.providerId"
              :label="group.providerName"
              divider
            >
              <t-option
                v-for="opt in group.options"
                :key="opt.value"
                :value="opt.value"
                :label="opt.label"
              />
            </t-option-group>
          </t-select>
          <t-tag v-if="selectedCategoryId" size="small" variant="light" theme="primary">
            限定：{{ categoryName(selectedCategoryId) }}
          </t-tag>
          <t-tag v-else-if="agents.length === 0" size="small" variant="light">ACL 全授权制度库</t-tag>
        </div>

        <div class="chat-head-right">
          <t-tooltip content="开启后：命中制度先严谨引用原文，同时由 AI 补充实操建议与优化；关闭则仅严格依据知识库原文拒答">
            <label class="enhance-toggle">
              <t-switch v-model="aiEnhanceMode" size="small" />
              <span>{{ aiEnhanceMode ? 'AI 增强' : '严格制度' }}</span>
            </label>
          </t-tooltip>
          <t-button size="small" variant="outline" @click="openPromptDrawer">
            <template #icon><CatalogIcon /></template>
            Prompt 模板库
          </t-button>
          <t-button
            v-if="activeSessionId"
            size="small"
            variant="outline"
            :loading="exportingMd"
            @click="exportSessionMd"
          >
            <template #icon><DownloadIcon /></template>
            导出 Markdown
          </t-button>
          <span class="chat-acl-note">
            权限：{{ authStore.user?.deptName }} · {{ roleLabel(authStore.user?.roleCode) }}
          </span>
        </div>
      </header>

      <div ref="msgScrollRef" class="chat-messages">
        <t-skeleton v-if="loadingMessages" animation="flashed" :row-col="[{ height: '64px' }, { height: '96px' }]" />

        <div v-else-if="messages.length === 0" class="chat-welcome">
          <div
            class="ys-empty-icon"
            :style="activeAgent?.avatarColor ? { backgroundColor: `${activeAgent.avatarColor}18`, color: activeAgent.avatarColor } : undefined"
          >
            <ChatMessageIcon size="20px" />
          </div>
          <h3 class="welcome-title">{{ activeAgent ? activeAgent.name : '开始企业制度问答或对话发起审批' }}</h3>
          <p class="welcome-desc">
            {{ activeWelcomeMessage }}
          </p>
          <div class="prompt-chips">
            <button
              v-for="q in activeStarterPrompts"
              :key="q"
              type="button"
              class="prompt-chip"
              @click="usePrompt(q)"
            >
              {{ q }}
            </button>
          </div>
        </div>

        <div v-else class="msg-stack">
          <article
            v-for="(msg, idx) in messages"
            :key="msg.id ?? idx"
            class="msg-row"
            :class="msg.role"
          >
            <div class="msg-bubble">
              <div v-if="msg.role === 'user'" class="user-text">{{ msg.content }}</div>
              <template v-else>
                <div class="md-prose" v-html="renderMarkdown(msg.content || (msg.streaming ? '正在检索授权制度并生成回答...' : ''))" />

                <div v-if="msg.citations && msg.citations.length > 0" class="citation-row">
                  <button
                    v-for="(cit, cIdx) in msg.citations"
                    :key="`${cit.docId}-${cIdx}`"
                    type="button"
                    class="citation-pill"
                    @click="openCitation(cit)"
                  >
                    <BookOpenIcon size="13px" />
                    <span class="cit-title">{{ cit.title }}</span>
                    <span class="cit-score tabular-nums">{{ Math.round((cit.score || 0) * 100) }}%</span>
                  </button>
                </div>

                <div v-if="!msg.streaming" class="msg-tools">
                  <t-button size="small" variant="text" @click="copyText(msg.content)">
                    <template #icon><CopyIcon size="14px" /></template>
                    复制
                  </t-button>
                  <t-button size="small" variant="text" theme="primary" @click="extractDraftFromText(msg.content)">
                    <template #icon><FilePasteIcon size="14px" /></template>
                    按此生成审批单
                  </t-button>

                  <template v-if="msg.id">
                    <t-button
                      size="small"
                      variant="text"
                      :theme="msg.feedback === 'UP' ? 'primary' : 'default'"
                      aria-label="点赞"
                      @click="toggleFeedback(msg, 'UP')"
                    >
                      <template #icon><ThumbUpIcon size="14px" /></template>
                      有帮助
                    </t-button>
                    <t-button
                      size="small"
                      variant="text"
                      :theme="msg.feedback === 'DOWN' ? 'danger' : 'default'"
                      aria-label="点踩"
                      @click="toggleFeedback(msg, 'DOWN')"
                    >
                      <template #icon><ThumbDownIcon size="14px" /></template>
                      待改进
                    </t-button>
                  </template>
                </div>
              </template>
            </div>
          </article>
        </div>
      </div>

      <div v-if="draftVisible" class="draft-panel">
        <div class="draft-head">
          <div class="draft-head-left">
            <TaskCheckedIcon size="16px" class="draft-icon" />
            <strong>AI 识别审批草稿</strong>
            <span class="draft-sub">核对无误后可直接发起 Flowable 审批并触发 AI 合规预审</span>
          </div>
          <t-button size="small" variant="text" @click="draftVisible = false">收起</t-button>
        </div>

        <div class="draft-grid">
          <t-select v-model="draftForm.bizType" size="small" label="类型：">
            <t-option value="EXPENSE" label="差旅报销" />
            <t-option value="LEAVE" label="考勤请假" />
            <t-option value="PURCHASE" label="物资采购" />
            <t-option value="CONTRACT" label="合同用印" />
          </t-select>
          <t-input v-model="draftForm.title" size="small" placeholder="审批标题" />
          <t-input-number
            v-if="draftForm.bizType !== 'LEAVE'"
            v-model="draftForm.amount"
            theme="normal"
            size="small"
            :min="0"
            :decimal-places="2"
            placeholder="金额（元）"
            style="width: 100%"
          />
          <t-select v-else v-model="draftForm.leaveType" size="small" placeholder="请假类型">
            <t-option value="ANNUAL" label="年假" />
            <t-option value="SICK" label="病假" />
            <t-option value="PERSONAL" label="事假" />
            <t-option value="COMPENSATORY" label="调休" />
          </t-select>

          <t-input
            v-if="draftForm.bizType === 'EXPENSE'"
            v-model="draftForm.city"
            size="small"
            placeholder="出差城市（如 上海）"
          />
          <t-input
            v-else-if="draftForm.bizType === 'PURCHASE' || draftForm.bizType === 'CONTRACT'"
            v-model="draftForm.itemSpec"
            size="small"
            :placeholder="draftForm.bizType === 'CONTRACT' ? '合同对方与付款条款' : '采购规格数量'"
          />
          <t-input-number
            v-if="draftForm.bizType === 'EXPENSE' || draftForm.bizType === 'LEAVE'"
            v-model="draftForm.days"
            theme="normal"
            size="small"
            :min="1"
            suffix="天"
            style="width: 100%"
          />
        </div>

        <div class="draft-bottom">
          <t-input v-model="draftForm.reason" size="small" placeholder="申请事由说明" class="draft-reason" />
          <t-button size="small" theme="primary" :loading="submittingDraft" @click="submitDraftOrder">
            确认发起审批
          </t-button>
        </div>
      </div>

      <div class="composer">
        <t-textarea
          v-model="question"
          placeholder="输入制度问题（如：一线城市住宿标准是多少？），或输入报销/请假描述后点击「AI 识别为审批单」..."
          :autosize="{ minRows: 2, maxRows: 5 }"
          @keydown="onKeydown"
        />
        <div class="composer-bar">
          <t-button
            size="small"
            variant="outline"
            :loading="extractingDraft"
            :disabled="!question.trim() || streaming"
            @click="extractDraftFromText(question)"
          >
            <template #icon><FilePasteIcon /></template>
            AI 识别为审批单
          </t-button>

          <div class="composer-right">
            <span class="composer-hint">Enter 发送 · Shift+Enter 换行</span>
            <t-button v-if="streaming" size="small" theme="danger" variant="outline" @click="stopStream">
              <template #icon><StopCircleIcon /></template>
              停止生成
            </t-button>
            <t-button v-else size="small" theme="primary" :disabled="!question.trim()" @click="sendStream">
              <template #icon><SendIcon /></template>
              发送提问
            </t-button>
          </div>
        </div>
      </div>
    </section>

    <t-drawer
      v-model:visible="mobileSessionDrawer"
      header="历史对话与检索范围"
      placement="left"
      size="300px"
      :close-btn="true"
      :footer="false"
    >
      <div class="mobile-rail-body">
        <t-button theme="primary" block @click="startNewSession(); mobileSessionDrawer = false">
          <template #icon><AddIcon /></template>
          新建制度对话
        </t-button>

        <div class="scope-box">
          <label class="scope-label">检索范围</label>
          <t-select v-model="selectedCategoryId" size="small" clearable placeholder="全部授权分类">
            <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </t-select>
        </div>

        <div class="mobile-session-list">
          <div
            v-for="s in sessions"
            :key="s.id"
            class="session-row"
            :class="{ active: activeSessionId === s.id }"
            @click="selectSession(s); mobileSessionDrawer = false"
          >
            <ChatMessageIcon size="15px" class="session-icon" />
            <span class="session-title">{{ s.title }}</span>
            <t-popconfirm content="确认删除该对话？" @confirm="removeSession(s.id)">
              <t-button size="small" variant="text" theme="danger" shape="square" @click.stop>
                <template #icon><DeleteIcon size="13px" /></template>
              </t-button>
            </t-popconfirm>
          </div>
        </div>
      </div>
    </t-drawer>

    <t-dialog
      v-model:visible="promptDrawerVisible"
      header="企业 Prompt 模板库"
      width="580px"
      placement="center"
      :close-btn="true"
      :footer="false"
    >
      <div class="ys-dialog-scroll prompt-lib">
        <div class="prompt-lib-head">
          <span class="prompt-lib-desc">点击任意模板即可一键填充到输入框，支持自定义常用合规问询模板。</span>
          <t-button size="small" theme="primary" variant="outline" @click="showPromptForm = !showPromptForm">
            <template #icon><AddIcon /></template>
            {{ showPromptForm ? '收起表单' : '新增模板' }}
          </t-button>
        </div>

        <div v-if="showPromptForm" class="prompt-create-box">
          <t-input v-model="promptForm.name" size="small" placeholder="模板名称，如：合同付款风险自检" />
          <div class="form-row-2">
            <t-input v-model="promptForm.category" size="small" placeholder="分类标签，如：财务 / 法务" />
            <t-input v-model="promptForm.description" size="small" placeholder="适用场景说明（可选）" />
          </div>
          <t-textarea
            v-model="promptForm.promptTemplate"
            :autosize="{ minRows: 3, maxRows: 6 }"
            placeholder="请输入提示词正文..."
          />
          <div class="prompt-form-ops">
            <t-button size="small" variant="outline" @click="showPromptForm = false">取消</t-button>
            <t-button size="small" theme="primary" :loading="savingPrompt" @click="createPrompt">保存模板</t-button>
          </div>
        </div>

        <t-skeleton v-if="loadingPrompts" animation="flashed" :row-col="[{ height: '64px' }, { height: '64px' }]" />

        <div v-else-if="prompts.length > 0" class="prompt-cards">
          <div v-for="p in prompts" :key="p.id" class="prompt-card" @click="applyPromptTemplate(p)">
            <div class="prompt-card-top">
              <div class="prompt-card-title">
                <strong>{{ p.name }}</strong>
                <t-tag v-if="p.category" size="small" variant="light" theme="primary">{{ p.category }}</t-tag>
                <t-tag v-if="p.isSystem" size="small" variant="outline">系统内置</t-tag>
              </div>
              <div class="prompt-card-right" @click.stop>
                <span class="tabular-nums prompt-use-cnt">{{ p.usageCount ?? 0 }} 次</span>
                <t-popconfirm
                  v-if="!p.isSystem || authStore.isAdmin"
                  content="确认删除该 Prompt 模板？"
                  @confirm="deletePrompt(p.id)"
                >
                  <t-button size="small" variant="text" theme="danger" shape="square">
                    <template #icon><DeleteIcon size="13px" /></template>
                  </t-button>
                </t-popconfirm>
              </div>
            </div>
            <p v-if="p.description" class="prompt-card-desc">{{ p.description }}</p>
            <p class="prompt-card-text">{{ p.promptTemplate }}</p>
          </div>
        </div>

        <div v-else class="ys-empty">
          <p class="ys-empty-title">暂无 Prompt 模板</p>
          <p class="ys-empty-desc">点击右上角「新增模板」创建常用企业制度查询指令。</p>
        </div>
      </div>
    </t-dialog>

    <t-drawer
      v-model:visible="citationDrawerVisible"
      header="引用依据原文"
      size="460px"
      :close-btn="true"
      :footer="false"
    >
      <div v-if="activeCitation" class="evidence-body">
        <div class="evidence-head">
          <h3>{{ activeCitation.title }}</h3>
          <div class="evidence-tags">
            <t-tag size="small" variant="light" theme="primary">{{ visibilityLabel(activeCitation.visibility) }}</t-tag>
            <t-tag size="small" variant="light" theme="warning" class="tabular-nums">
              相似度 {{ Math.round((activeCitation.score || 0) * 100) }}%
            </t-tag>
            <t-tag v-if="activeCitation.chunkId" size="small" variant="outline" class="mono">
              Chunk #{{ activeCitation.chunkId }}
            </t-tag>
          </div>
        </div>

        <div class="evidence-snippet">{{ activeCitation.snippet }}</div>

        <div class="evidence-actions">
          <t-button size="small" variant="outline" @click="copyText(activeCitation.snippet)">
            <template #icon><CopyIcon /></template>
            复制原文条款
          </t-button>
          <t-button size="small" variant="text" theme="primary" @click="router.push('/knowledge')">
            前往知识库管理
          </t-button>
        </div>
      </div>
    </t-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import {
  AddIcon,
  BookOpenIcon,
  CatalogIcon,
  ChatMessageIcon,
  CopyIcon,
  DeleteIcon,
  DownloadIcon,
  EditIcon,
  FilePasteIcon,
  SendIcon,
  StopCircleIcon,
  TaskCheckedIcon,
  ThumbDownIcon,
  ThumbUpIcon,
  ViewListIcon
} from 'tdesign-icons-vue-next'
import request, { API_BASE_URL, type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type {
  AiAgent,
  KbCategory,
  LlmProvider,
  OaApprovalOrder,
  OaDraftExtractVO,
  RagCitation,
  RagMessageVO,
  RagPromptTemplate,
  RagSession
} from '@/types/api'
import { roleLabel, visibilityLabel } from '@/utils/format'
import { renderSafeMarkdown } from '@/utils/markdown'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const agents = ref<AiAgent[]>([])
const activeAgentId = ref<number | undefined>(undefined)
const aiEnhanceMode = ref(true)
const llmProviders = ref<LlmProvider[]>([])
const selectedModelKey = ref<string | undefined>(undefined)
const categories = ref<KbCategory[]>([])
const sessions = ref<RagSession[]>([])
const activeSessionId = ref<number | null>(null)
const selectedCategoryId = ref<number | undefined>(undefined)
const messages = ref<RagMessageVO[]>([])

const loadingSessions = ref(false)
const loadingMessages = ref(false)
const streaming = ref(false)
const exportingMd = ref(false)
const question = ref('')
const msgScrollRef = ref<HTMLElement | null>(null)
const mobileSessionDrawer = ref(false)

const renamingId = ref<number | null>(null)
const renameTitle = ref('')

const citationDrawerVisible = ref(false)
const activeCitation = ref<RagCitation | null>(null)

const promptDrawerVisible = ref(false)
const loadingPrompts = ref(false)
const showPromptForm = ref(false)
const savingPrompt = ref(false)
const prompts = ref<RagPromptTemplate[]>([])
const promptForm = reactive({
  name: '',
  category: '通用问答',
  description: '',
  promptTemplate: ''
})

const draftVisible = ref(false)
const extractingDraft = ref(false)
const submittingDraft = ref(false)
const draftForm = reactive({
  bizType: 'EXPENSE',
  title: '',
  amount: 0,
  city: '',
  days: 1,
  leaveType: 'ANNUAL',
  itemSpec: '',
  reason: ''
})

let abortController: AbortController | null = null

const defaultStarterPrompts = [
  '普通员工去北京和青岛出差的住宿费上限分别是多少？',
  '连续请假 4 天和病假 3 天分别需要哪些审批与证明？',
  '我上周去上海出差住了 3 晚，报销住宿费 2400 元，帮我发起报销审批'
]

const activeAgent = computed(() => agents.value.find((a) => a.id === activeAgentId.value) || null)

const modelGroups = computed(() => {
  return llmProviders.value
    .map((p) => {
      const raw = (p.availableModels || '')
        .split(',')
        .map((m) => m.trim())
        .filter(Boolean)
      const models = raw.length > 0 ? Array.from(new Set(raw)) : p.chatModel ? [p.chatModel] : []
      return {
        providerId: p.id,
        providerName: p.isDefault ? `${p.name}（默认）` : p.name,
        options: models.map((m) => ({
          value: `${p.id}::${m}`,
          label: `${p.name} · ${m}`,
          providerId: p.id,
          modelName: m
        }))
      }
    })
    .filter((g) => g.options.length > 0)
})

const modelOptions = computed(() => modelGroups.value.flatMap((g) => g.options))

const selectedModelMeta = computed(() => {
  if (!selectedModelKey.value) return null
  return modelOptions.value.find((o) => o.value === selectedModelKey.value) || null
})

const activeWelcomeMessage = computed(
  () =>
    activeAgent.value?.welcomeMessage?.trim() ||
    '每次回答均严格按您的部门与角色权限检索制度原文，可点击引用角标核验依据，或直接将需求识别为结构化 OA 审批单。'
)

const activeStarterPrompts = computed<string[]>(() => {
  const raw = activeAgent.value?.starterPromptsJson
  if (raw) {
    try {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed) && parsed.length > 0) {
        return parsed.map((item) => String(item).trim()).filter(Boolean)
      }
    } catch {
      // fallback to defaults
    }
  }
  return defaultStarterPrompts
})

const activeSessionTitle = computed(() => {
  if (!activeSessionId.value) return '新制度对话'
  return sessions.value.find((s) => s.id === activeSessionId.value)?.title || '制度问答'
})

function categoryName(id?: number) {
  return categories.value.find((c) => c.id === id)?.name || ''
}

function renderMarkdown(text: string): string {
  return renderSafeMarkdown(text || '')
}

function onAgentChange() {
  if (activeAgent.value) {
    MessagePlugin.info(`已切换智能体：${activeAgent.value.name}`)
  }
}

async function loadAgents() {
  try {
    const { data } = await request.get<ApiResult<AiAgent[]>>('/agents/available')
    agents.value = data.data || []
    const queryAgentId = route.query.agentId ? Number(route.query.agentId) : NaN
    if (!Number.isNaN(queryAgentId) && agents.value.some((a) => a.id === queryAgentId)) {
      activeAgentId.value = queryAgentId
    } else {
      const def = agents.value.find((a) => a.isDefault) || agents.value[0]
      activeAgentId.value = def?.id
    }
  } catch {
    agents.value = []
  }
}

function scrollToBottom() {
  nextTick(() => {
    if (msgScrollRef.value) {
      msgScrollRef.value.scrollTop = msgScrollRef.value.scrollHeight
    }
  })
}

async function loadLlmProviders() {
  try {
    const { data } = await request.get<ApiResult<LlmProvider[]>>('/llm/providers/available')
    llmProviders.value = data.data || []
  } catch {
    llmProviders.value = []
  }
}

async function loadCategories() {
  const { data } = await request.get<ApiResult<KbCategory[]>>('/rag/categories')
  categories.value = data.data || []
}

async function loadSessions(selectFirst = false) {
  loadingSessions.value = true
  try {
    const { data } = await request.get<ApiResult<RagSession[]>>('/rag/sessions')
    sessions.value = data.data || []
    if (selectFirst && sessions.value.length > 0 && !activeSessionId.value) {
      await selectSession(sessions.value[0])
    }
  } finally {
    loadingSessions.value = false
  }
}

async function selectSession(session: RagSession) {
  if (streaming.value) stopStream()
  activeSessionId.value = session.id
  selectedCategoryId.value = session.categoryId ?? undefined
  loadingMessages.value = true
  try {
    const { data } = await request.get<ApiResult<RagMessageVO[]>>(`/rag/sessions/${session.id}/messages`)
    messages.value = data.data || []
    scrollToBottom()
  } finally {
    loadingMessages.value = false
  }
}

async function syncMessagesQuietly(sessionId: number) {
  try {
    const { data } = await request.get<ApiResult<RagMessageVO[]>>(`/rag/sessions/${sessionId}/messages`)
    if (activeSessionId.value === sessionId && data.data && data.data.length > 0) {
      messages.value = data.data
      scrollToBottom()
    }
  } catch {
    // ignore
  }
}

function startNewSession() {
  if (streaming.value) stopStream()
  activeSessionId.value = null
  messages.value = []
  draftVisible.value = false
}

function beginRename(s: RagSession) {
  renamingId.value = s.id
  renameTitle.value = s.title
}

async function commitRename(s: RagSession) {
  if (renamingId.value !== s.id) return
  const next = renameTitle.value.trim()
  renamingId.value = null
  if (!next || next === s.title) return
  const { data } = await request.put<ApiResult<RagSession>>(`/rag/sessions/${s.id}`, {
    title: next,
    categoryId: s.categoryId
  })
  s.title = data.data.title
}

async function removeSession(id: number) {
  await request.delete(`/rag/sessions/${id}`)
  sessions.value = sessions.value.filter((s) => s.id !== id)
  if (activeSessionId.value === id) {
    activeSessionId.value = null
    messages.value = []
  }
  MessagePlugin.success('会话已删除')
}

async function openPromptDrawer() {
  promptDrawerVisible.value = true
  await loadPrompts()
}

async function loadPrompts() {
  loadingPrompts.value = true
  try {
    const { data } = await request.get<ApiResult<RagPromptTemplate[]>>('/rag/prompts')
    prompts.value = data.data || []
  } finally {
    loadingPrompts.value = false
  }
}

async function createPrompt() {
  if (!promptForm.name.trim() || !promptForm.promptTemplate.trim()) {
    MessagePlugin.warning('请填写模板名称和提示词内容')
    return
  }
  savingPrompt.value = true
  try {
    await request.post('/rag/prompts', {
      name: promptForm.name.trim(),
      category: promptForm.category.trim() || '自定义',
      description: promptForm.description.trim(),
      promptTemplate: promptForm.promptTemplate.trim()
    })
    MessagePlugin.success('Prompt 模板已保存')
    promptForm.name = ''
    promptForm.description = ''
    promptForm.promptTemplate = ''
    showPromptForm.value = false
    await loadPrompts()
  } finally {
    savingPrompt.value = false
  }
}

async function deletePrompt(id: number) {
  await request.delete(`/rag/prompts/${id}`)
  MessagePlugin.success('模板已删除')
  await loadPrompts()
}

async function applyPromptTemplate(p: RagPromptTemplate) {
  question.value = p.promptTemplate
  promptDrawerVisible.value = false
  try {
    const { data } = await request.post<ApiResult<RagPromptTemplate>>(`/rag/prompts/${p.id}/use`)
    p.usageCount = data.data.usageCount
  } catch {
    // ignore usage count error
  }
}

async function toggleFeedback(msg: RagMessageVO, next: 'UP' | 'DOWN') {
  if (!msg.id) return
  const target = msg.feedback === next ? null : next
  const { data } = await request.post<ApiResult<RagMessageVO>>(`/rag/messages/${msg.id}/feedback`, {
    feedback: target
  })
  msg.feedback = data.data.feedback
  MessagePlugin.success(target === 'UP' ? '已记录正向反馈' : target === 'DOWN' ? '已记录待改进反馈' : '已取消反馈')
}

async function exportSessionMd() {
  if (!activeSessionId.value) return
  exportingMd.value = true
  try {
    const res = await request.get(`/rag/sessions/${activeSessionId.value}/export`, { responseType: 'blob' })
    const blob = new Blob([res.data], { type: 'text/markdown;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${activeSessionTitle.value || 'rag-session'}.md`
    a.click()
    URL.revokeObjectURL(url)
    MessagePlugin.success('会话 Markdown 导出已开始')
  } finally {
    exportingMd.value = false
  }
}

function usePrompt(prompt: string) {
  question.value = prompt
}

function onKeydown(_val: string, ctx: { e: KeyboardEvent }) {
  if (ctx.e.key === 'Enter' && !ctx.e.shiftKey) {
    ctx.e.preventDefault()
    if (!streaming.value && question.value.trim()) {
      sendStream()
    }
  }
}

function stopStream() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  streaming.value = false
  const last = messages.value[messages.value.length - 1]
  if (last && last.streaming) {
    last.streaming = false
  }
}

async function sendStream() {
  const q = question.value.trim()
  if (!q || streaming.value) return

  question.value = ''
  messages.value.push({ role: 'user', content: q })
  const assistantMsg = reactive<RagMessageVO>({
    role: 'assistant',
    content: '',
    citations: [],
    streaming: true
  })
  messages.value.push(assistantMsg)
  scrollToBottom()

  streaming.value = true
  abortController = new AbortController()

  try {
    const token = localStorage.getItem('yosoo_token') || ''
    const res = await fetch(`${API_BASE_URL}/rag/chat/stream`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        Authorization: token ? `Bearer ${token}` : ''
      },
      body: JSON.stringify({
        question: q,
        sessionId: activeSessionId.value,
        categoryId: selectedCategoryId.value || null,
        agentId: activeAgentId.value ?? null,
        providerId: selectedModelMeta.value?.providerId ?? null,
        modelName: selectedModelMeta.value?.modelName ?? null,
        aiEnhance: aiEnhanceMode.value
      }),
      signal: abortController.signal
    })

    if (!res.ok || !res.body) {
      throw new Error(`流式请求失败 (HTTP ${res.status})`)
    }

    const reader = res.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    let streamDone = false

    const handleEventBlock = (rawBlock: string) => {
      const lines = rawBlock.split(/\r?\n/)
      let eventName = 'message'
      const dataLines: string[] = []
      for (const line of lines) {
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).trimStart())
        }
      }
      const dataStr = dataLines.join('\n')
      if (!dataStr) return

      if (eventName === 'session') {
        try {
          const parsed = JSON.parse(dataStr) as { sessionId: number }
          if (parsed.sessionId && activeSessionId.value !== parsed.sessionId) {
            activeSessionId.value = parsed.sessionId
            loadSessions(false)
          }
        } catch {
          // ignore
        }
      } else if (eventName === 'citations') {
        try {
          assistantMsg.citations = JSON.parse(dataStr) as RagCitation[]
        } catch {
          // ignore
        }
      } else if (eventName === 'message') {
        if (dataStr === '[DONE]') {
          streamDone = true
          assistantMsg.streaming = false
          return
        }
        try {
          const parsed = JSON.parse(dataStr) as { token?: string }
          assistantMsg.content += parsed.token ?? dataStr
        } catch {
          assistantMsg.content += dataStr
        }
        scrollToBottom()
      } else if (eventName === 'error') {
        streamDone = true
        assistantMsg.streaming = false
        try {
          const parsed = JSON.parse(dataStr) as { message?: string }
          MessagePlugin.error(parsed.message || '流式回答中断')
        } catch {
          MessagePlugin.error('流式回答中断')
        }
      } else if (eventName === 'done') {
        streamDone = true
        assistantMsg.streaming = false
      }
    }

    while (!streamDone) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      const blocks = buffer.split(/\r?\n\r?\n/)
      buffer = blocks.pop() || ''
      for (const block of blocks) {
        if (block.trim()) handleEventBlock(block)
        if (streamDone) break
      }
      if (streamDone) {
        await reader.cancel().catch(() => {})
        break
      }
    }
    if (!streamDone && buffer.trim()) handleEventBlock(buffer)
  } catch (err: unknown) {
    if (!(err instanceof DOMException && err.name === 'AbortError')) {
      const msg = err instanceof Error ? err.message : '问答请求失败'
      MessagePlugin.error(msg)
      if (!assistantMsg.content) {
        assistantMsg.content = `请求异常：${msg}`
      }
    }
  } finally {
    assistantMsg.streaming = false
    streaming.value = false
    abortController = null
    loadSessions(false)
    if (activeSessionId.value) {
      syncMessagesQuietly(activeSessionId.value)
    }
    scrollToBottom()
  }
}

function openCitation(cit: RagCitation) {
  activeCitation.value = cit
  citationDrawerVisible.value = true
}

async function copyText(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    MessagePlugin.success('已复制到剪贴板')
  } catch {
    MessagePlugin.warning('复制失败，请手动选中复制')
  }
}

async function extractDraftFromText(sourceText: string) {
  const prompt = sourceText.trim()
  if (!prompt) {
    MessagePlugin.warning('请先输入审批需求描述')
    return
  }
  extractingDraft.value = true
  try {
    const { data } = await request.post<ApiResult<OaDraftExtractVO>>('/rag/chat/extract-oa', { prompt })
    const d = data.data
    draftForm.bizType = d.bizType || 'EXPENSE'
    draftForm.title = d.title || ''
    draftForm.amount = Number(d.amount || 0)
    draftForm.city = d.city || ''
    draftForm.days = Number(d.days || 1)
    draftForm.leaveType = d.leaveType || 'ANNUAL'
    draftForm.itemSpec = d.itemSpec || ''
    draftForm.reason = d.reason || prompt
    draftVisible.value = true
    MessagePlugin.success('已识别结构化审批草稿，请核对后提交')
  } finally {
    extractingDraft.value = false
  }
}

async function submitDraftOrder() {
  if (!draftForm.title.trim() || !draftForm.reason.trim()) {
    MessagePlugin.warning('请完善审批标题与事由')
    return
  }
  submittingDraft.value = true
  try {
    const { data } = await request.post<ApiResult<OaApprovalOrder>>('/oa/approvals', {
      bizType: draftForm.bizType,
      title: draftForm.title.trim(),
      amount: draftForm.bizType === 'LEAVE' ? 0 : draftForm.amount,
      city: draftForm.bizType === 'EXPENSE' ? draftForm.city : null,
      days: draftForm.bizType === 'PURCHASE' || draftForm.bizType === 'CONTRACT' ? 1 : draftForm.days,
      leaveType: draftForm.bizType === 'LEAVE' ? draftForm.leaveType : null,
      itemSpec: draftForm.bizType === 'PURCHASE' || draftForm.bizType === 'CONTRACT' ? draftForm.itemSpec : null,
      reason: draftForm.reason.trim()
    })
    draftVisible.value = false
    MessagePlugin.success(`审批单 ${data.data.orderNo} 已发起，AI 预审评级：${data.data.aiRiskLevel || '已评估'}`)
    router.push(`/approvals?orderId=${data.data.id}`)
  } finally {
    submittingDraft.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadCategories(), loadAgents(), loadLlmProviders()])
  const hasAgentQuery = Boolean(route.query.agentId)
  await loadSessions(!hasAgentQuery)
})

onBeforeUnmount(stopStream)
</script>

<style scoped>
.chat-shell {
  height: calc(100vh - 56px - 32px);
  min-height: 520px;
  display: grid;
  grid-template-columns: 252px minmax(0, 1fr);
  gap: 14px;
}

.session-rail {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.rail-top {
  padding: 14px 12px 12px;
  border-bottom: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.scope-box {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.scope-label {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

.session-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.session-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 6px;
  cursor: pointer;
  color: var(--ys-ink-secondary);
  transition: background-color var(--ys-transition), color var(--ys-transition);
}

.session-row:hover {
  background: var(--ys-bg-subtle);
  color: var(--ys-ink-primary);
}

.session-row.active {
  background: var(--ys-brand-soft);
  color: var(--ys-brand);
  font-weight: 500;
}

.session-icon {
  flex-shrink: 0;
}

.session-title {
  flex: 1;
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.session-ops {
  display: flex;
  opacity: 0;
  transition: opacity var(--ys-transition);
}

.session-row:hover .session-ops,
.session-row:focus-within .session-ops {
  opacity: 1;
}

.rail-empty {
  padding: 20px 10px;
  font-size: 12.5px;
  color: var(--ys-ink-muted);
  text-align: center;
  line-height: 1.6;
}

.chat-main {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  min-width: 0;
}

.chat-head {
  padding: 10px 16px;
  border-bottom: 1px solid var(--ys-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  flex-shrink: 0;
}

.chat-head-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex-wrap: wrap;
}

.agent-switcher {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.agent-select {
  width: 196px;
}

.agent-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
  flex-shrink: 0;
}

.agent-opt {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  width: 100%;
}

.agent-opt-name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-head-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.mobile-session-btn {
  display: none;
}

.chat-head-title {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 240px;
}

.chat-acl-note {
  font-size: 12px;
  color: var(--ys-ink-muted);
  white-space: nowrap;
}

.chat-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 22px;
}

.chat-welcome {
  max-width: 560px;
  margin: 36px auto;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
}

.welcome-title {
  margin: 6px 0 6px;
  font-size: 17px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.welcome-desc {
  margin: 0 0 20px;
  font-size: 13.5px;
  color: var(--ys-ink-secondary);
  line-height: 1.6;
}

.prompt-chips {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.prompt-chip {
  border: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  border-radius: 8px;
  padding: 10px 14px;
  text-align: left;
  font-size: 13px;
  color: var(--ys-ink-primary);
  cursor: pointer;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.prompt-chip:hover {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.msg-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 860px;
  margin: 0 auto;
}

.msg-row {
  display: flex;
}

.msg-row.user {
  justify-content: flex-end;
}

.msg-row.assistant {
  justify-content: flex-start;
}

.msg-bubble {
  max-width: 84%;
  border-radius: 10px;
  padding: 12px 16px;
}

.msg-row.user .msg-bubble {
  background: var(--ys-brand);
  color: #ffffff;
}

.user-text {
  white-space: pre-wrap;
  line-height: 1.6;
}

.msg-row.assistant .msg-bubble {
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  width: 100%;
  max-width: 100%;
}

.citation-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid var(--ys-border);
}

.citation-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 1px solid var(--ys-border-strong);
  background: #ffffff;
  border-radius: 999px;
  padding: 3px 10px;
  font-size: 12px;
  color: var(--ys-ink-primary);
  cursor: pointer;
  transition: border-color var(--ys-transition), color var(--ys-transition);
}

.citation-pill:hover {
  border-color: var(--ys-brand);
  color: var(--ys-brand);
}

.cit-title {
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cit-score {
  color: var(--ys-ink-muted);
  font-size: 11px;
}

.msg-tools {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 8px;
}

.draft-panel {
  margin: 0 16px 10px;
  padding: 12px 14px;
  background: var(--ys-brand-soft);
  border: 1px solid #c6dcff;
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  flex-shrink: 0;
}

.draft-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.draft-head-left {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  flex-wrap: wrap;
}

.draft-icon {
  color: var(--ys-brand);
}

.draft-sub {
  font-size: 12px;
  color: var(--ys-ink-secondary);
}

.draft-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 8px;
}

.draft-bottom {
  display: flex;
  gap: 8px;
  align-items: center;
}

.draft-reason {
  flex: 1;
}

.composer {
  padding: 12px 16px 14px;
  border-top: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
  background: var(--ys-bg-surface);
  flex-shrink: 0;
}

.composer-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.composer-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.composer-hint {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.mobile-rail-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.mobile-session-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.prompt-lib {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.prompt-lib-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.prompt-lib-desc {
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
}

.prompt-create-box {
  padding: 12px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.form-row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.prompt-form-ops {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
}

.prompt-cards {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.prompt-card {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 12px 14px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.prompt-card:hover {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.prompt-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.prompt-card-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-size: 13.5px;
}

.prompt-card-right {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex-shrink: 0;
}

.prompt-use-cnt {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

.prompt-card-desc {
  margin: 0;
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.prompt-card-text {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--ys-ink-secondary);
  white-space: pre-wrap;
}

.evidence-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.evidence-head h3 {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.evidence-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.evidence-snippet {
  padding: 14px 16px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  font-size: 14px;
  line-height: 1.7;
  color: var(--ys-ink-primary);
  white-space: pre-wrap;
}

.evidence-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.enhance-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
  cursor: pointer;
  user-select: none;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
}

@media (max-width: 1120px) {
  .chat-acl-note {
    display: none;
  }
}

@media (max-width: 960px) {
  .chat-shell {
    grid-template-columns: 1fr;
    height: calc(100vh - 56px - 24px);
    min-height: 460px;
  }
  .session-rail {
    display: none;
  }
  .mobile-session-btn {
    display: inline-flex;
  }
  .draft-grid {
    grid-template-columns: 1fr 1fr;
  }
  .composer-hint {
    display: none;
  }
}

@media (max-width: 540px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
