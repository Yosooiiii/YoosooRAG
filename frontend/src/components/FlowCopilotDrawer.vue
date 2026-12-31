<template>
  <t-drawer
    :visible="visible"
    header="AI 流程管家（Flow Copilot · Tool Calling）"
    size="560px"
    :footer="false"
    @update:visible="(v: boolean) => emit('update:visible', v)"
  >
    <div class="fc-shell">
      <div class="fc-banner">
        <div class="fc-banner-title">
          <SecuredIcon size="16px" />
          <span>零信任权限继承 + Human-in-the-Loop 动作确认</span>
        </div>
        <p class="fc-banner-desc">
          L1 只读查询自动执行并透明展示 Tool 轨迹；L2/L3 审批、退回、转交、催办、提单均生成确认卡片，由您二次点击确认后才真正落库。
        </p>
      </div>

      <div v-if="starterPrompts.length > 0 && messages.length === 0" class="fc-starters">
        <div class="fc-section-label">快捷流程指令（按当前角色自动适配）</div>
        <div class="fc-starter-list">
          <button
            v-for="(p, idx) in starterPrompts"
            :key="idx"
            type="button"
            class="fc-starter-chip"
            @click="sendMessage(p)"
          >
            {{ p }}
          </button>
        </div>
      </div>

      <div ref="scrollRef" class="fc-messages">
        <div
          v-for="(msg, idx) in messages"
          :key="idx"
          class="fc-msg"
          :class="msg.role === 'user' ? 'is-user' : 'is-ai'"
        >
          <div class="fc-bubble">
            <div v-if="msg.toolTraces && msg.toolTraces.length > 0" class="fc-traces">
              <div class="fc-traces-head">
                <span>Tool 执行轨迹（{{ msg.toolTraces.length }} 步 · {{ msg.latencyMs ?? 0 }}ms）</span>
              </div>
              <div v-for="(tr, tIdx) in msg.toolTraces" :key="tIdx" class="fc-trace-row">
                <t-tag
                  size="small"
                  variant="light"
                  :theme="tr.level === 'L1_READ' ? 'primary' : tr.level === 'L2_PROPOSE' ? 'warning' : 'danger'"
                >
                  {{ tr.level }}
                </t-tag>
                <span class="fc-trace-name">{{ tr.label }}</span>
                <span class="fc-trace-sum">{{ tr.summary }}</span>
                <span class="fc-trace-ms">{{ tr.durationMs }}ms</span>
              </div>
            </div>

            <div class="fc-text">{{ msg.content }}</div>

            <div v-if="msg.actionCard" class="fc-action-card" :class="{ 'is-done': msg.cardState !== 'PENDING' }">
              <div class="fc-card-head">
                <div class="fc-card-title">
                  <t-tag
                    size="small"
                    variant="dark"
                    :theme="msg.actionCard.riskLevel === 'L3_HIGH' ? 'danger' : 'warning'"
                  >
                    {{ msg.actionCard.riskLevel === 'L3_HIGH' ? 'L3 高风险确认' : 'L2 操作确认' }}
                  </t-tag>
                  <strong>{{ msg.actionCard.title }}</strong>
                </div>
                <span class="fc-card-exp">有效期至 {{ msg.actionCard.expiresAt }}</span>
              </div>

              <p class="fc-card-desc">{{ msg.actionCard.description }}</p>

              <div v-if="msg.actionCard.targetItems?.length" class="fc-card-targets">
                <div
                  v-for="(item, iIdx) in msg.actionCard.targetItems"
                  :key="iIdx"
                  class="fc-target-row"
                >
                  <span class="mono">{{ item.orderNo || item.bizType }}</span>
                  <span class="fc-target-title">{{ item.title }}</span>
                  <span v-if="item.amount !== undefined && item.amount !== null" class="fc-target-amt">
                    ¥{{ item.amount }}
                  </span>
                  <t-tag v-if="item.aiRiskLevel" size="small" variant="light">
                    {{ item.aiRiskLevel }}
                  </t-tag>
                </div>
              </div>

              <div v-if="msg.cardState === 'PENDING'" class="fc-card-actions">
                <t-button
                  theme="primary"
                  size="small"
                  :loading="confirmingToken === msg.actionCard.actionToken"
                  @click="confirmCard(msg)"
                >
                  <template #icon><CheckCircleIcon /></template>
                  确认执行
                </t-button>
                <t-button
                  variant="outline"
                  size="small"
                  :disabled="confirmingToken === msg.actionCard.actionToken"
                  @click="cancelCard(msg)"
                >
                  取消
                </t-button>
              </div>
              <div v-else class="fc-card-result" :class="msg.cardState === 'CONFIRMED' ? 'ok' : 'cancelled'">
                {{ msg.cardResultText }}
              </div>
            </div>
          </div>
        </div>

        <div v-if="sending" class="fc-msg is-ai">
          <div class="fc-bubble fc-loading">
            <t-loading size="small" text="AI 正在调用流程工具并校验权限..." />
          </div>
        </div>
      </div>

      <div class="fc-composer">
        <t-textarea
          v-model="inputText"
          :autosize="{ minRows: 2, maxRows: 4 }"
          placeholder="输入指令，例如：诊断超时高风险单据 / 把 5000 以内低风险待办批量同意 / 帮我催办在途审批..."
          @keydown.enter.exact.prevent="sendMessage()"
        />
        <div class="fc-composer-bar">
          <t-button size="small" variant="text" @click="messages = []">清空会话</t-button>
          <t-button theme="primary" size="small" :loading="sending" @click="sendMessage()">
            <template #icon><SendIcon /></template>
            发送指令
          </t-button>
        </div>
      </div>
    </div>
  </t-drawer>
</template>

<script setup lang="ts">
import { nextTick, ref, watch } from 'vue'
import { MessagePlugin } from 'tdesign-vue-next'
import { CheckCircleIcon, SecuredIcon, SendIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'

interface ToolTraceItem {
  toolName: string
  label: string
  level: string
  status: string
  summary: string
  durationMs: number
}

interface ActionCardDTO {
  actionToken: string
  actionType: string
  riskLevel: string
  title: string
  description: string
  targetItems: Record<string, any>[]
  payload: Record<string, any>
  expiresAt: string
}

interface FlowCopilotResponse {
  reply: string
  toolTraces: ToolTraceItem[]
  actionCard?: ActionCardDTO | null
  latencyMs: number
}

interface ChatMessage {
  role: 'user' | 'assistant'
  content: string
  toolTraces?: ToolTraceItem[]
  actionCard?: ActionCardDTO | null
  cardState?: 'PENDING' | 'CONFIRMED' | 'CANCELLED'
  cardResultText?: string
  latencyMs?: number
}

const props = defineProps<{ visible: boolean }>()
const emit = defineEmits<{
  (e: 'update:visible', val: boolean): void
  (e: 'action-executed'): void
}>()

const starterPrompts = ref<string[]>([])
const messages = ref<ChatMessage[]>([])
const inputText = ref('')
const sending = ref(false)
const confirmingToken = ref('')
const scrollRef = ref<HTMLElement | null>(null)
const capabilitiesLoaded = ref(false)

watch(
  () => props.visible,
  async (val) => {
    if (val && !capabilitiesLoaded.value) {
      try {
        const { data } = await request.get<ApiResult<{ starterPrompts?: string[] }>>('/agent/flow-copilot/capabilities')
        starterPrompts.value = data.data?.starterPrompts || []
        capabilitiesLoaded.value = true
      } catch {
        // ignore
      }
    }
  }
)

async function scrollToBottom() {
  await nextTick()
  if (scrollRef.value) {
    scrollRef.value.scrollTop = scrollRef.value.scrollHeight
  }
}

async function sendMessage(preset?: string) {
  const text = (preset ?? inputText.value).trim()
  if (!text || sending.value) return
  if (!preset) {
    inputText.value = ''
  }

  messages.value.push({ role: 'user', content: text })
  await scrollToBottom()

  sending.value = true
  try {
    const history = messages.value.slice(-6).map((m) => ({
      role: m.role,
      content: m.content
    }))
    const { data } = await request.post<ApiResult<FlowCopilotResponse>>('/agent/flow-copilot/chat', {
      message: text,
      history
    })
    const res = data.data
    messages.value.push({
      role: 'assistant',
      content: res?.reply || '已完成处理。',
      toolTraces: res?.toolTraces || [],
      actionCard: res?.actionCard || null,
      cardState: res?.actionCard ? 'PENDING' : undefined,
      latencyMs: res?.latencyMs || 0
    })
  } catch (err: any) {
    messages.value.push({
      role: 'assistant',
      content: `调用失败：${err?.message || '请稍后重试'}`
    })
  } finally {
    sending.value = false
    await scrollToBottom()
  }
}

async function confirmCard(msg: ChatMessage) {
  if (!msg.actionCard) return
  const token = msg.actionCard.actionToken
  confirmingToken.value = token
  try {
    const { data } = await request.post<ApiResult<{ summary?: string }>>(`/agent/flow-copilot/confirm/${token}`)
    msg.cardState = 'CONFIRMED'
    msg.cardResultText = `已执行：${data.data?.summary || '操作成功'}`
    MessagePlugin.success(data.data?.summary || '动作已确认执行')
    emit('action-executed')
  } finally {
    confirmingToken.value = ''
  }
}

async function cancelCard(msg: ChatMessage) {
  if (!msg.actionCard) return
  const token = msg.actionCard.actionToken
  try {
    await request.post(`/agent/flow-copilot/cancel/${token}`)
  } catch {
    // ignore
  }
  msg.cardState = 'CANCELLED'
  msg.cardResultText = '已取消本次操作，未对流程数据做任何变更。'
}
</script>

<style scoped>
.fc-shell {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 96px);
  gap: 12px;
}

.fc-banner {
  background: linear-gradient(135deg, #eff6ff 0%, #f8fafc 100%);
  border: 1px solid #bfdbfe;
  border-radius: 10px;
  padding: 10px 12px;
}

.fc-banner-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 600;
  color: #1d4ed8;
}

.fc-banner-desc {
  margin: 4px 0 0;
  font-size: 12px;
  color: #475569;
  line-height: 1.5;
}

.fc-section-label {
  font-size: 12px;
  color: #64748b;
  margin-bottom: 8px;
}

.fc-starter-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.fc-starter-chip {
  border: 1px solid #cbd5e1;
  background: #ffffff;
  color: #1e293b;
  border-radius: 999px;
  padding: 6px 12px;
  font-size: 12px;
  cursor: pointer;
  transition: all 0.15s ease;
  text-align: left;
}

.fc-starter-chip:hover {
  border-color: #0052d9;
  color: #0052d9;
  background: #eff6ff;
}

.fc-messages {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-right: 4px;
}

.fc-msg {
  display: flex;
}

.fc-msg.is-user {
  justify-content: flex-end;
}

.fc-msg.is-ai {
  justify-content: flex-start;
}

.fc-bubble {
  max-width: 92%;
  border-radius: 10px;
  padding: 10px 12px;
  font-size: 13px;
  line-height: 1.6;
}

.fc-msg.is-user .fc-bubble {
  background: #0052d9;
  color: #ffffff;
}

.fc-msg.is-ai .fc-bubble {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  color: #0f172a;
  width: 100%;
}

.fc-text {
  white-space: pre-wrap;
  word-break: break-word;
}

.fc-traces {
  background: #ffffff;
  border: 1px dashed #cbd5e1;
  border-radius: 8px;
  padding: 8px 10px;
  margin-bottom: 10px;
}

.fc-traces-head {
  font-size: 11px;
  font-weight: 600;
  color: #64748b;
  margin-bottom: 6px;
}

.fc-trace-row {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  padding: 3px 0;
  flex-wrap: wrap;
}

.fc-trace-name {
  font-weight: 600;
  color: #1e293b;
}

.fc-trace-sum {
  color: #475569;
  flex: 1;
}

.fc-trace-ms {
  font-family: monospace;
  font-size: 11px;
  color: #94a3b8;
}

.fc-action-card {
  margin-top: 10px;
  background: #ffffff;
  border: 1.5px solid #f59e0b;
  border-radius: 10px;
  padding: 12px;
}

.fc-action-card.is-done {
  border-color: #cbd5e1;
  opacity: 0.92;
}

.fc-card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.fc-card-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}

.fc-card-exp {
  font-size: 11px;
  color: #94a3b8;
}

.fc-card-desc {
  margin: 6px 0 8px;
  font-size: 12px;
  color: #475569;
}

.fc-card-targets {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 10px;
}

.fc-target-row {
  display: flex;
  align-items: center;
  gap: 8px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 6px 8px;
  font-size: 12px;
}

.fc-target-title {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.fc-target-amt {
  font-weight: 600;
  color: #0f172a;
}

.fc-card-actions {
  display: flex;
  gap: 8px;
}

.fc-card-result {
  font-size: 12px;
  font-weight: 500;
  padding: 6px 8px;
  border-radius: 6px;
}

.fc-card-result.ok {
  background: #f0fdf4;
  color: #15803d;
}

.fc-card-result.cancelled {
  background: #f1f5f9;
  color: #64748b;
}

.fc-composer {
  border-top: 1px solid #e2e8f0;
  padding-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.fc-composer-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}
</style>
