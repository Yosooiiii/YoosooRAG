<template>
  <div class="ys-page">
    <div class="ys-toolbar">
      <div class="ys-toolbar-group">
        <span class="welcome-line">
          你好，<strong>{{ authStore.user?.nickname || authStore.user?.username }}</strong>
          <span class="welcome-sep">·</span>
          <span>{{ authStore.user?.deptName }}</span>
        </span>
      </div>
      <div class="ys-toolbar-group">
        <t-button variant="outline" @click="router.push('/knowledge')">
          <template #icon><UploadIcon /></template>
          制度入库
        </t-button>
        <t-button variant="outline" @click="router.push('/chat')">
          <template #icon><ChatMessageIcon /></template>
          AI 制度问答
        </t-button>
        <t-button theme="primary" @click="router.push('/approvals?new=1')">
          <template #icon><AddIcon /></template>
          发起审批
        </t-button>
        <t-button variant="text" shape="square" :loading="loading" @click="loadOverview">
          <template #icon><RefreshIcon /></template>
        </t-button>
      </div>
    </div>

    <div class="ys-surface metric-strip">
      <template v-if="loading && !overview">
        <div v-for="i in 6" :key="i" class="metric-cell">
          <t-skeleton animation="flashed" :row-col="[{ width: '60%', height: '14px' }, { width: '40%', height: '24px' }]" />
        </div>
      </template>
      <template v-else>
        <button type="button" class="metric-cell clickable" @click="router.push('/approvals?tab=todo')">
          <span class="metric-label">我的待办任务</span>
          <span class="metric-val tabular-nums" :class="{ accent: (overview?.myTodoCount || 0) > 0 }">
            {{ overview?.myTodoCount ?? 0 }}
          </span>
          <span class="metric-sub">需当前角色处理</span>
        </button>

        <button type="button" class="metric-cell clickable" @click="router.push('/approvals?tab=all')">
          <span class="metric-label">流转中单据</span>
          <span class="metric-val tabular-nums">{{ overview?.pendingOrderCount ?? 0 }}</span>
          <span class="metric-sub tabular-nums">已通过 {{ overview?.approvedOrderCount ?? 0 }} · 驳回 {{ overview?.rejectedOrderCount ?? 0 }}</span>
        </button>

        <button type="button" class="metric-cell clickable" @click="router.push('/approvals?tab=all&risk=HIGH')">
          <span class="metric-label">高风险 AI 拦截</span>
          <span class="metric-val tabular-nums" :class="{ danger: (overview?.highRiskCount || 0) > 0 }">
            {{ overview?.highRiskCount ?? 0 }}
          </span>
          <span class="metric-sub">触发制度超标或异常</span>
        </button>

        <button type="button" class="metric-cell clickable" @click="router.push('/knowledge')">
          <span class="metric-label">知识库文档</span>
          <span class="metric-val tabular-nums">{{ overview?.docCount ?? 0 }}</span>
          <span class="metric-sub tabular-nums">已切分 {{ overview?.chunkCount ?? 0 }} 个切片</span>
        </button>

        <button type="button" class="metric-cell clickable" @click="router.push('/chat')">
          <span class="metric-label">制度问答会话</span>
          <span class="metric-val tabular-nums">{{ overview?.sessionCount ?? 0 }}</span>
          <span class="metric-sub tabular-nums">累计消息 {{ overview?.messageCount ?? 0 }} 条</span>
        </button>

        <div class="metric-cell">
          <span class="metric-label">AI 合规通过率</span>
          <span class="metric-val tabular-nums">{{ passRate }}</span>
          <span class="metric-sub">非高风险单据占比</span>
        </div>
      </template>
    </div>

    <div class="dashboard-grid">
      <section class="ys-surface-pad">
        <div class="ys-section-head">
          <div>
            <h2 class="ys-section-title">近 7 日协同趋势</h2>
            <span class="ys-section-sub">制度问答消息量与 OA 审批发起量对比</span>
          </div>
          <div class="chart-legend">
            <span class="legend-item"><i class="dot brand" />制度问答</span>
            <span class="legend-item"><i class="dot warn" />OA 审批</span>
          </div>
        </div>

        <t-skeleton v-if="loading && !overview" animation="flashed" :row-col="[{ height: '210px' }]" />
        <div v-else class="svg-chart-wrap">
          <svg viewBox="0 0 640 220" class="trend-svg" role="img" aria-label="近7日制度问答与OA审批趋势图">
            <g v-for="tick in yTicks" :key="tick.y">
              <line x1="40" :y1="tick.y" x2="620" :y2="tick.y" stroke="#eceff5" stroke-width="1" />
              <text x="32" :y="tick.y + 4" text-anchor="end" class="axis-text">{{ tick.label }}</text>
            </g>

            <polyline
              v-if="chatPoints"
              :points="chatPoints"
              fill="none"
              stroke="#0052d9"
              stroke-width="2.2"
              stroke-linecap="round"
              stroke-linejoin="round"
            />
            <polyline
              v-if="approvalPoints"
              :points="approvalPoints"
              fill="none"
              stroke="#d99b1e"
              stroke-width="2.2"
              stroke-linecap="round"
              stroke-linejoin="round"
            />

            <g v-for="(pt, idx) in trendCoords" :key="pt.date">
              <text :x="pt.x" y="206" text-anchor="middle" class="axis-text">{{ pt.date }}</text>
              <circle
                :cx="pt.x"
                :cy="pt.chatY"
                r="4"
                fill="#ffffff"
                stroke="#0052d9"
                stroke-width="2"
                @mouseenter="hoverIdx = idx"
                @mouseleave="hoverIdx = null"
              />
              <circle
                :cx="pt.x"
                :cy="pt.approvalY"
                r="4"
                fill="#ffffff"
                stroke="#d99b1e"
                stroke-width="2"
                @mouseenter="hoverIdx = idx"
                @mouseleave="hoverIdx = null"
              />
            </g>
          </svg>

          <div v-if="hoveredPoint" class="chart-tooltip tabular-nums">
            <strong>{{ hoveredPoint.date }}</strong>
            <span>问答 {{ hoveredPoint.chats }} 条</span>
            <span>审批 {{ hoveredPoint.approvals }} 单</span>
          </div>
        </div>
      </section>

      <section class="ys-surface-pad status-panel">
        <div class="ys-section-head">
          <div>
            <h2 class="ys-section-title">审批处置分布</h2>
            <span class="ys-section-sub">当前库内全部审批单据状态汇总</span>
          </div>
        </div>

        <div class="status-bars">
          <div v-for="item in statusBreakdown" :key="item.key" class="bar-row">
            <div class="bar-head">
              <span>{{ item.label }}</span>
              <span class="tabular-nums bar-num">{{ item.count }} 单 ({{ item.pct }}%)</span>
            </div>
            <div class="bar-track">
              <div class="bar-fill" :style="{ width: `${item.pct}%`, backgroundColor: item.color }" />
            </div>
          </div>
        </div>

        <div class="shortcut-list">
          <div class="shortcut-row" @click="router.push('/admin/org')">
            <span>组织架构与角色权限</span>
            <ChevronRightIcon />
          </div>
          <div class="shortcut-row" @click="router.push('/settings')">
            <span>RAG 切片与差旅阈值参数</span>
            <ChevronRightIcon />
          </div>
          <div class="shortcut-row" @click="router.push('/admin/audit')">
            <span>系统操作审计日志</span>
            <ChevronRightIcon />
          </div>
        </div>
      </section>
    </div>

    <section class="ys-surface-pad">
      <div class="ys-section-head">
        <div>
          <h2 class="ys-section-title">近期高风险 AI 预审拦截</h2>
          <span class="ys-section-sub">点击任一行跳转至 OA 审批中心查看完整流程时间轴与制度条款</span>
        </div>
        <t-button variant="text" theme="primary" @click="router.push('/approvals?tab=all&risk=HIGH')">
          查看全部
          <template #suffix><ArrowRightIcon /></template>
        </t-button>
      </div>

      <t-skeleton v-if="loading && !overview" animation="flashed" :row-col="[{ height: '140px' }]" />
      <div v-else-if="highRiskRows.length > 0" class="ys-table-wrap">
        <t-table
          row-key="id"
          :data="highRiskRows"
          :columns="riskColumns"
          hover
          size="medium"
          @row-click="onRiskRowClick"
        >
          <template #orderNo="{ row }">
            <span class="mono">{{ row.orderNo }}</span>
          </template>
          <template #bizType="{ row }">
            <t-tag variant="light" size="small">{{ bizTypeLabel(row.bizType) }}</t-tag>
          </template>
          <template #amount="{ row }">
            <span class="tabular-nums">{{ formatMoney(row.amount) }}</span>
          </template>
          <template #aiRiskLevel="{ row }">
            <span class="ys-risk-pill" :class="riskMeta(row.aiRiskLevel).cls">
              <span class="dot" />{{ riskMeta(row.aiRiskLevel).label }}
            </span>
          </template>
          <template #status="{ row }">
            <t-tag :theme="orderStatusMeta(row.status).theme" variant="light" size="small">
              {{ orderStatusMeta(row.status).label }}
            </t-tag>
          </template>
          <template #createdAt="{ row }">
            <span class="mono time-cell">{{ formatDateTime(row.createdAt) }}</span>
          </template>
        </t-table>
      </div>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><SecuredIcon size="20px" /></div>
        <p class="ys-empty-title">暂无高风险拦截记录</p>
        <p class="ys-empty-desc">发起报销、请假或采购审批后，AI 预审节点会自动比对企业制度并在此处标记超标或异常单据。</p>
        <t-button size="small" variant="outline" @click="router.push('/approvals?new=1')">去发起测试审批</t-button>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  AddIcon,
  ArrowRightIcon,
  ChatMessageIcon,
  ChevronRightIcon,
  RefreshIcon,
  SecuredIcon,
  UploadIcon
} from 'tdesign-icons-vue-next'
import type { PrimaryTableCol, RowEventContext } from 'tdesign-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { DashboardHighRiskOrder, DashboardOverviewVO } from '@/types/api'
import { bizTypeLabel, formatDateTime, formatMoney, orderStatusMeta, riskMeta } from '@/utils/format'

const router = useRouter()
const authStore = useAuthStore()

const loading = ref(false)
const overview = ref<DashboardOverviewVO | null>(null)
const hoverIdx = ref<number | null>(null)

const riskColumns: PrimaryTableCol<DashboardHighRiskOrder>[] = [
  { colKey: 'orderNo', title: '单号', width: 176, ellipsis: true },
  { colKey: 'bizType', title: '类型', width: 100 },
  { colKey: 'title', title: '审批事项', minWidth: 180, ellipsis: true },
  { colKey: 'applicantName', title: '申请人', width: 108, ellipsis: true },
  { colKey: 'amount', title: '金额', width: 120, align: 'right' },
  { colKey: 'aiRiskLevel', title: 'AI 风险', width: 100 },
  { colKey: 'aiAuditSummary', title: '预审结论摘要', minWidth: 220, ellipsis: true },
  { colKey: 'status', title: '状态', width: 92 },
  { colKey: 'createdAt', title: '提交时间', width: 156 }
]

const highRiskRows = computed(() => overview.value?.recentHighRiskOrders || [])

const totalOrders = computed(() => {
  if (!overview.value) return 0
  return overview.value.pendingOrderCount + overview.value.approvedOrderCount + overview.value.rejectedOrderCount
})

const passRate = computed(() => {
  if (!totalOrders.value) return '100%'
  const high = overview.value?.highRiskCount || 0
  const ratio = Math.max(0, Math.round(((totalOrders.value - high) / totalOrders.value) * 100))
  return `${ratio}%`
})

const statusBreakdown = computed(() => {
  const total = totalOrders.value || 1
  const pending = overview.value?.pendingOrderCount || 0
  const approved = overview.value?.approvedOrderCount || 0
  const rejected = overview.value?.rejectedOrderCount || 0
  return [
    { key: 'pending', label: '审批中', count: pending, pct: Math.round((pending / total) * 100), color: '#d99b1e' },
    { key: 'approved', label: '已通过', count: approved, pct: Math.round((approved / total) * 100), color: '#1f8a5b' },
    { key: 'rejected', label: '已驳回', count: rejected, pct: Math.round((rejected / total) * 100), color: '#c43728' }
  ]
})

const normalizedTrend = computed(() => {
  const raw = overview.value?.dailyTrend || []
  return raw.map((item) => ({
    date: item.date,
    chats: Number(item.chats ?? item.chatCount ?? 0),
    approvals: Number(item.approvals ?? item.approvalCount ?? 0)
  }))
})

const chartMax = computed(() => {
  const vals = normalizedTrend.value.flatMap((d) => [d.chats, d.approvals])
  const peak = Math.max(4, ...vals)
  return Math.ceil(peak / 4) * 4
})

const yTicks = computed(() => {
  const steps = 4
  const max = chartMax.value
  return Array.from({ length: steps + 1 }, (_, i) => {
    const val = Math.round((max / steps) * (steps - i))
    const y = 24 + (156 / steps) * i
    return { y, label: String(val) }
  })
})

const trendCoords = computed(() => {
  const list = normalizedTrend.value
  if (!list.length) return []
  const max = chartMax.value || 1
  const span = list.length > 1 ? 540 / (list.length - 1) : 0
  return list.map((item, idx) => ({
    ...item,
    x: 60 + idx * span,
    chatY: 180 - (item.chats / max) * 156,
    approvalY: 180 - (item.approvals / max) * 156
  }))
})

const chatPoints = computed(() => trendCoords.value.map((p) => `${p.x},${p.chatY}`).join(' '))
const approvalPoints = computed(() => trendCoords.value.map((p) => `${p.x},${p.approvalY}`).join(' '))
const hoveredPoint = computed(() => (hoverIdx.value !== null ? trendCoords.value[hoverIdx.value] : null))

async function loadOverview() {
  loading.value = true
  try {
    const { data } = await request.get<ApiResult<DashboardOverviewVO>>('/dashboard/overview')
    overview.value = data.data
  } finally {
    loading.value = false
  }
}

function onRiskRowClick(ctx: RowEventContext<DashboardHighRiskOrder>) {
  router.push(`/approvals?orderId=${ctx.row.id}`)
}

onMounted(loadOverview)
</script>

<style scoped>
.welcome-line {
  font-size: 14px;
  color: var(--ys-ink-secondary);
}

.welcome-line strong {
  color: var(--ys-ink-primary);
}

.welcome-sep {
  margin: 0 6px;
  color: var(--ys-border-strong);
}

.metric-strip {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  overflow: hidden;
}

.metric-cell {
  border: none;
  border-right: 1px solid var(--ys-border);
  background: transparent;
  padding: 16px 18px;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 4px;
  transition: background-color var(--ys-transition);
}

.metric-cell:last-child {
  border-right: none;
}

.metric-cell.clickable {
  cursor: pointer;
}

.metric-cell.clickable:hover {
  background: var(--ys-bg-subtle);
}

.metric-label {
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
}

.metric-val {
  font-size: 24px;
  font-weight: 700;
  line-height: 1.25;
  color: var(--ys-ink-primary);
  letter-spacing: -0.02em;
}

.metric-val.accent {
  color: var(--ys-brand);
}

.metric-val.danger {
  color: var(--ys-danger);
}

.metric-sub {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.dashboard-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.65fr) minmax(280px, 1fr);
  gap: 16px;
}

.chart-legend {
  display: flex;
  align-items: center;
  gap: 14px;
  font-size: 12px;
  color: var(--ys-ink-secondary);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.legend-item .dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.legend-item .dot.brand {
  background: #0052d9;
}

.legend-item .dot.warn {
  background: #d99b1e;
}

.svg-chart-wrap {
  position: relative;
}

.trend-svg {
  width: 100%;
  height: 215px;
  display: block;
}

.axis-text {
  font-size: 11px;
  fill: #7b8494;
  font-variant-numeric: tabular-nums;
}

.chart-tooltip {
  position: absolute;
  top: 6px;
  right: 8px;
  background: var(--ys-ink-primary);
  color: #ffffff;
  font-size: 12px;
  padding: 5px 10px;
  border-radius: 6px;
  display: flex;
  gap: 10px;
}

.status-panel {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.status-bars {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.bar-head {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
  color: var(--ys-ink-secondary);
  margin-bottom: 6px;
}

.bar-num {
  color: var(--ys-ink-primary);
  font-weight: 500;
}

.bar-track {
  height: 7px;
  border-radius: 999px;
  background: var(--ys-bg-subtle);
  overflow: hidden;
}

.bar-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 240ms ease;
}

.shortcut-list {
  margin-top: 20px;
  padding-top: 12px;
  border-top: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.shortcut-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  border-radius: 6px;
  font-size: 13px;
  color: var(--ys-ink-secondary);
  cursor: pointer;
  transition: background-color var(--ys-transition), color var(--ys-transition);
}

.shortcut-row:hover {
  background: var(--ys-bg-subtle);
  color: var(--ys-brand);
}

.time-cell {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

@media (max-width: 1180px) {
  .metric-strip {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .metric-cell {
    border-bottom: 1px solid var(--ys-border);
  }
  .dashboard-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 680px) {
  .metric-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
