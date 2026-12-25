<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="mon-strip">
        <div class="mon-kpi">
          <span class="mon-kpi-label">提问总数</span>
          <span class="mon-kpi-value">{{ formatNumber(stats?.totalQueries ?? 0) }}</span>
        </div>
        <div class="mon-kpi">
          <span class="mon-kpi-label">成功率</span>
          <span class="mon-kpi-value success">{{ rate }}</span>
        </div>
        <div class="mon-kpi">
          <span class="mon-kpi-label">平均耗时</span>
          <span class="mon-kpi-value">{{ Math.round(stats?.avgCostMs ?? 0) }} <small>ms</small></span>
        </div>
        <div class="mon-kpi">
          <span class="mon-kpi-label">Token 消耗</span>
          <span class="mon-kpi-value">{{ formatNumber(stats?.totalTokens ?? 0) }}</span>
        </div>
        <div class="mon-kpi">
          <span class="mon-kpi-label">ACL 拦截片段</span>
          <span class="mon-kpi-value" :class="{ danger: (stats?.aclBlockedTotal ?? 0) > 0 }">{{ formatNumber(stats?.aclBlockedTotal ?? 0) }}</span>
        </div>
        <div class="mon-kpi">
          <span class="mon-kpi-label">赞 / 踩</span>
          <span class="mon-kpi-value">
            <span class="success">{{ stats?.upvoteCount ?? 0 }}</span>
            <span class="mon-muted"> / </span>
            <span class="danger">{{ stats?.downvoteCount ?? 0 }}</span>
          </span>
        </div>
      </div>

      <div class="mon-grid">
        <div class="mon-panel">
          <div class="mon-panel-title">
            <span>7 日提问趋势</span>
            <span class="mon-legend">
              <span><i style="background: var(--ys-brand)" />提问数</span>
              <span><i style="background: var(--ys-warn-dot)" />Token</span>
            </span>
          </div>
          <LineChart :series="trendSeries" :labels="trendLabels" :height="150" />
        </div>
        <div class="mon-panel">
          <div class="mon-panel-title">提问用户 Top</div>
          <ul v-if="stats?.topUsers?.length" class="mon-rank">
            <li v-for="u in stats.topUsers" :key="u.username">
              <span class="name">{{ u.username }}</span>
              <span class="num">{{ u.count }}</span>
              <span class="bar"><b :style="{ width: `${(u.count / maxUser) * 100}%` }" /></span>
            </li>
          </ul>
          <span v-else class="mon-muted">暂无数据</span>
          <div class="mon-panel-title scene-title">场景分布</div>
          <ul v-if="stats?.byScene?.length" class="mon-rank">
            <li v-for="s in stats.byScene" :key="s.scene">
              <span class="name">{{ sceneLabel(s.scene) }}</span>
              <span class="num">{{ s.count }}</span>
              <span class="bar"><b :style="{ width: `${(s.count / maxScene) * 100}%` }" /></span>
            </li>
          </ul>
          <span v-else class="mon-muted">暂无数据</span>
        </div>
      </div>

      <div class="ys-toolbar filter-bar">
        <div class="ys-toolbar-group">
          <t-select v-model="filters.scene" clearable placeholder="全部场景" style="width: 132px" @change="resetAndLoad">
            <t-option v-for="(label, key) in SCENES" :key="key" :value="key" :label="label" />
          </t-select>
          <t-select v-model="filters.status" clearable placeholder="执行结果" style="width: 112px" @change="resetAndLoad">
            <t-option value="SUCCESS" label="成功" />
            <t-option value="FAIL" label="失败" />
          </t-select>
          <t-select v-model="filters.feedback" clearable placeholder="用户反馈" style="width: 112px" @change="resetAndLoad">
            <t-option value="UP" label="点赞" />
            <t-option value="DOWN" label="点踩" />
          </t-select>
          <t-input v-model="filters.keyword" clearable placeholder="搜索问题或用户..." style="width: 240px" @enter="resetAndLoad" @clear="resetAndLoad">
            <template #prefix-icon><SearchIcon /></template>
          </t-input>
        </div>
        <t-button variant="outline" :loading="loading" @click="refresh">
          <template #icon><RefreshIcon /></template>
          刷新
        </t-button>
      </div>

      <t-skeleton v-if="loading && logs.length === 0" animation="flashed" :row-col="[{ height: '40px' }, { height: '40px' }, { height: '40px' }, { height: '40px' }]" />

      <template v-else-if="logs.length > 0">
        <div class="ys-table-wrap">
          <t-table row-key="id" :data="logs" :columns="columns" :loading="loading" hover size="medium" @row-click="onRowClick">
            <template #createdAt="{ row }"><span class="mono">{{ formatDateTime(row.createdAt) }}</span></template>
            <template #scene="{ row }"><t-tag size="small" variant="light" theme="primary">{{ sceneLabel(row.scene) }}</t-tag></template>
            <template #question="{ row }"><span :title="row.question">{{ row.question || '-' }}</span></template>
            <template #totalTokens="{ row }"><span class="mono">{{ row.totalTokens ?? '-' }}</span></template>
            <template #aclFilteredCount="{ row }">
              <span class="mono" :class="{ danger: (row.aclFilteredCount ?? 0) > 0 }">{{ row.aclFilteredCount ?? 0 }}</span>
            </template>
            <template #costMs="{ row }"><span class="mono">{{ row.costMs ?? '-' }} ms</span></template>
            <template #feedback="{ row }">
              <ThumbUpIcon v-if="row.feedback === 'UP'" class="success" />
              <ThumbDownIcon v-else-if="row.feedback === 'DOWN'" class="danger" />
              <span v-else class="mon-muted">-</span>
            </template>
            <template #status="{ row }">
              <t-tag size="small" variant="light" :theme="row.status === 'SUCCESS' ? 'success' : 'danger'">{{ row.status === 'SUCCESS' ? '成功' : '失败' }}</t-tag>
            </template>
          </t-table>
        </div>
        <div class="ys-pagination-bar">
          <t-pagination
            v-model="pagination.pageNum"
            v-model:page-size="pagination.pageSize"
            :total="pagination.total"
            :page-size-options="[15, 30, 50, 100]"
            size="small"
            show-jumper
            @change="loadLogs"
          />
        </div>
      </template>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><ChartLineIcon size="20px" /></div>
        <p class="ys-empty-title">暂无匹配的 AI 提问记录</p>
        <p class="ys-empty-desc">所有 AI 调用都会记录问题、Token 消耗、ACL 拦截与用户反馈。</p>
      </div>
    </section>

    <t-drawer v-model:visible="detailVisible" header="AI 提问详情" size="560px" :close-btn="true" :footer="false">
      <div v-if="active" class="detail-stack">
        <div class="detail-grid">
          <div class="meta-item span-2">
            <span class="meta-label">TraceId</span>
            <div class="trace-copy-row">
              <span class="mono meta-value">{{ active.traceId || '-' }}</span>
              <t-button v-if="active.traceId" size="small" variant="text" theme="primary" @click="copy(active.traceId)">
                <template #icon><CopyIcon /></template>
                复制
              </t-button>
            </div>
          </div>
          <div class="meta-item">
            <span class="meta-label">用户 / 角色</span>
            <span class="meta-value">{{ active.username }} · {{ roleLabel(active.roleCode) }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">时间</span>
            <span class="mono meta-value">{{ formatDateTime(active.createdAt) }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">场景 / 结果</span>
            <span class="meta-value">
              {{ sceneLabel(active.scene) }}
              <t-tag size="small" variant="light" :theme="active.status === 'SUCCESS' ? 'success' : 'danger'">{{ active.status === 'SUCCESS' ? '成功' : '失败' }}</t-tag>
            </span>
          </div>
          <div class="meta-item">
            <span class="meta-label">耗时</span>
            <span class="mono meta-value">{{ active.costMs ?? '-' }} ms</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">Token（输入 / 输出 / 合计）</span>
            <span class="mono meta-value">{{ active.promptTokens ?? 0 }} / {{ active.completionTokens ?? 0 }} / {{ active.totalTokens ?? 0 }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">命中文档 / ACL 过滤</span>
            <span class="mono meta-value">{{ active.matchedDocCount ?? 0 }} / {{ active.aclFilteredCount ?? 0 }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">用户反馈</span>
            <span class="meta-value">{{ active.feedback === 'UP' ? '点赞' : active.feedback === 'DOWN' ? '点踩' : '无' }}</span>
          </div>
        </div>
        <div class="detail-block">
          <span class="block-label">完整问题</span>
          <pre class="code-box">{{ active.question || '-' }}</pre>
        </div>
        <div class="detail-block">
          <span class="block-label">回答摘要</span>
          <pre class="code-box">{{ active.answerPreview || '-' }}</pre>
        </div>
        <div v-if="active.errorMsg" class="detail-block">
          <span class="block-label error-label">错误信息</span>
          <pre class="error-box mono">{{ active.errorMsg }}</pre>
        </div>
      </div>
    </t-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol, type RowEventContext } from 'tdesign-vue-next'
import { ChartLineIcon, CopyIcon, RefreshIcon, SearchIcon, ThumbDownIcon, ThumbUpIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import LineChart from '@/components/LineChart.vue'
import type { AiQueryLog, AiQueryStats, PageResult } from '@/types/api'
import { formatDateTime, formatNumber, roleLabel } from '@/utils/format'

const SCENES: Record<string, string> = { RAG_CHAT: '制度问答', DOC_DRAFT: '公文起草', DOC_REVIEW: '合规审查', OA_AUDIT: '审批预审' }
const sceneLabel = (s?: string) => (s && SCENES[s]) || s || '-'

const loading = ref(false)
const logs = ref<AiQueryLog[]>([])
const stats = ref<AiQueryStats | null>(null)
const filters = reactive({ scene: '', status: '', feedback: '', keyword: '' })
const pagination = reactive({ pageNum: 1, pageSize: 15, total: 0 })
const detailVisible = ref(false)
const active = ref<AiQueryLog | null>(null)

const columns: PrimaryTableCol<AiQueryLog>[] = [
  { colKey: 'createdAt', title: '时间', width: 152, ellipsis: true },
  { colKey: 'username', title: '用户', width: 100, ellipsis: true },
  { colKey: 'scene', title: '场景', width: 96 },
  { colKey: 'question', title: '问题', minWidth: 220, ellipsis: true },
  { colKey: 'totalTokens', title: 'Token', width: 80, align: 'right' },
  { colKey: 'aclFilteredCount', title: 'ACL 拦截', width: 92, align: 'right' },
  { colKey: 'costMs', title: '耗时', width: 90, align: 'right' },
  { colKey: 'feedback', title: '反馈', width: 64 },
  { colKey: 'status', title: '结果', width: 80 }
]

const rate = computed(() => {
  const r = stats.value?.successRate
  if (r === undefined || r === null) return '-'
  return `${Number(r).toFixed(1)}%`
})
const maxUser = computed(() => Math.max(1, ...(stats.value?.topUsers || []).map((u) => u.count)))
const maxScene = computed(() => Math.max(1, ...(stats.value?.byScene || []).map((s) => s.count)))
const trendLabels = computed(() => (stats.value?.perDay || []).map((d) => d.date.slice(5)))
const trendSeries = computed(() => {
  const days = stats.value?.perDay || []
  return [
    { name: '提问数', color: '#0052d9', values: days.map((d) => d.count), fill: true },
    { name: 'Token', color: '#d99b1e', values: days.map((d) => d.tokens) }
  ]
})

async function loadStats() {
  const { data } = await request.get<ApiResult<AiQueryStats>>('/monitor/ai-logs/stats', { params: { days: 7 } })
  stats.value = data.data
}

async function loadLogs() {
  loading.value = true
  try {
    const params: Record<string, unknown> = { pageNum: pagination.pageNum, pageSize: pagination.pageSize }
    if (filters.scene) params.scene = filters.scene
    if (filters.status) params.status = filters.status
    if (filters.feedback) params.feedback = filters.feedback
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    const { data } = await request.get<ApiResult<PageResult<AiQueryLog>>>('/monitor/ai-logs', { params })
    logs.value = data.data?.records || []
    pagination.total = data.data?.total || 0
  } finally {
    loading.value = false
  }
}

function onRowClick(ctx: RowEventContext<AiQueryLog>) {
  open(ctx.row)
}

function resetAndLoad() {
  pagination.pageNum = 1
  loadLogs()
}

function refresh() {
  loadStats()
  loadLogs()
}

async function open(row: AiQueryLog) {
  active.value = row
  detailVisible.value = true
  try {
    const { data } = await request.get<ApiResult<AiQueryLog>>(`/monitor/ai-logs/${row.id}`)
    if (data.data) active.value = data.data
  } catch {
    /* keep row data */
  }
}

async function copy(val: string) {
  try {
    await navigator.clipboard.writeText(val)
    MessagePlugin.success('TraceId 已复制')
  } catch {
    MessagePlugin.info(val)
  }
}

onMounted(refresh)
</script>

<style scoped>
.success { color: var(--ys-success); }
.danger { color: var(--ys-danger); }
.mon-kpi-value small { font-size: 12px; font-weight: 400; color: var(--ys-ink-muted); }
.scene-title { margin-top: 16px; }
.detail-stack { display: flex; flex-direction: column; gap: 16px; }
.detail-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px 16px; padding: 14px 16px; background: var(--ys-bg-subtle); border: 1px solid var(--ys-border); border-radius: 8px; }
.meta-item { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.span-2 { grid-column: span 2; }
.meta-label { font-size: 12px; color: var(--ys-ink-muted); }
.meta-value { font-size: 13px; font-weight: 500; color: var(--ys-ink-primary); word-break: break-all; }
.trace-copy-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.detail-block { display: flex; flex-direction: column; gap: 6px; }
.block-label { font-size: 13px; font-weight: 600; color: var(--ys-ink-primary); }
.error-label { color: var(--ys-danger); }
.code-box, .error-box { margin: 0; padding: 12px 14px; border-radius: 8px; font-size: 13px; line-height: 1.6; white-space: pre-wrap; word-break: break-word; max-height: 280px; overflow-y: auto; font-family: inherit; }
.code-box { background: var(--ys-bg-subtle); border: 1px solid var(--ys-border); color: var(--ys-ink-primary); }
.error-box { background: var(--ys-danger-soft); border: 1px solid #f5c2be; color: var(--ys-danger); font-size: 12px; }
@media (max-width: 540px) {
  .detail-grid { grid-template-columns: 1fr; }
  .span-2 { grid-column: span 1; }
}
</style>
