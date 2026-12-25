<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="mon-strip">
        <div class="mon-kpi">
          <span class="mon-kpi-label">近 7 日成功</span>
          <span class="mon-kpi-value success">{{ formatNumber(stats?.successCount ?? 0) }}</span>
        </div>
        <div class="mon-kpi">
          <span class="mon-kpi-label">近 7 日失败</span>
          <span class="mon-kpi-value danger">{{ formatNumber(stats?.failCount ?? 0) }}</span>
        </div>
        <div class="mon-kpi">
          <span class="mon-kpi-label">成功率</span>
          <span class="mon-kpi-value">{{ successRate }}</span>
        </div>
      </div>

      <div class="mon-grid">
        <div class="mon-panel">
          <div class="mon-panel-title">
            <span>7 日登录趋势</span>
            <span class="mon-legend">
              <span><i style="background: var(--ys-success)" />成功</span>
              <span><i style="background: var(--ys-danger)" />失败</span>
            </span>
          </div>
          <LineChart :series="trendSeries" :labels="trendLabels" :height="150" />
        </div>
        <div class="mon-panel">
          <div class="mon-panel-title">失败来源 IP Top</div>
          <ul v-if="stats?.topFailIps?.length" class="mon-rank">
            <li v-for="it in stats.topFailIps" :key="it.ip">
              <span class="name mono">{{ it.ip }}</span>
              <span class="num">{{ it.count }}</span>
              <span class="bar"><b :style="{ width: `${(it.count / maxFail) * 100}%`, background: 'var(--ys-danger)' }" /></span>
            </li>
          </ul>
          <span v-else class="mon-muted">暂无失败记录</span>
        </div>
      </div>

      <div class="ys-toolbar filter-bar">
        <div class="ys-toolbar-group">
          <t-select v-model="filters.status" clearable placeholder="登录结果" style="width: 120px" @change="resetAndLoad">
            <t-option value="SUCCESS" label="成功" />
            <t-option value="FAIL" label="失败" />
          </t-select>
          <t-input v-model="filters.keyword" clearable placeholder="搜索账号或 IP..." style="width: 240px" @enter="resetAndLoad" @clear="resetAndLoad">
            <template #prefix-icon><SearchIcon /></template>
          </t-input>
        </div>
        <t-button variant="outline" :loading="loading" @click="refresh">
          <template #icon><RefreshIcon /></template>
          刷新
        </t-button>
      </div>

      <t-skeleton v-if="loading && logs.length === 0" animation="flashed" :row-col="[{ height: '40px' }, { height: '40px' }, { height: '40px' }]" />

      <template v-else-if="logs.length > 0">
        <div class="ys-table-wrap">
          <t-table row-key="id" :data="logs" :columns="columns" :loading="loading" hover size="medium">
            <template #createdAt="{ row }"><span class="mono">{{ formatDateTime(row.createdAt) }}</span></template>
            <template #clientIp="{ row }"><span class="mono">{{ row.clientIp || '-' }}</span></template>
            <template #client="{ row }">{{ [row.browser, row.os].filter(Boolean).join(' / ') || '-' }}</template>
            <template #status="{ row }">
              <t-tag size="small" variant="light" :theme="isOk(row.status) ? 'success' : 'danger'">{{ isOk(row.status) ? '成功' : '失败' }}</t-tag>
            </template>
            <template #costMs="{ row }"><span class="mono">{{ row.costMs ?? '-' }} ms</span></template>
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
        <div class="ys-empty-icon"><LoginIcon size="20px" /></div>
        <p class="ys-empty-title">暂无匹配的登录日志</p>
        <p class="ys-empty-desc">每次登录成功或失败都会记录账号、来源 IP 与终端信息。</p>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import type { PrimaryTableCol } from 'tdesign-vue-next'
import { LoginIcon, RefreshIcon, SearchIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import LineChart from '@/components/LineChart.vue'
import type { LoginLog, LoginLogStats, PageResult } from '@/types/api'
import { formatDateTime, formatNumber } from '@/utils/format'

const loading = ref(false)
const logs = ref<LoginLog[]>([])
const stats = ref<LoginLogStats | null>(null)
const filters = reactive({ status: '', keyword: '' })
const pagination = reactive({ pageNum: 1, pageSize: 15, total: 0 })

const columns: PrimaryTableCol<LoginLog>[] = [
  { colKey: 'createdAt', title: '时间', width: 152, ellipsis: true },
  { colKey: 'username', title: '账号', width: 120, ellipsis: true },
  { colKey: 'clientIp', title: '来源 IP', width: 124, ellipsis: true },
  { colKey: 'client', title: '浏览器 / 系统', width: 180, ellipsis: true },
  { colKey: 'status', title: '结果', width: 80 },
  { colKey: 'message', title: '说明', minWidth: 200, ellipsis: true },
  { colKey: 'costMs', title: '耗时', width: 88, align: 'right' }
]

const isOk = (s: string) => s === 'SUCCESS'
const maxFail = computed(() => Math.max(1, ...(stats.value?.topFailIps || []).map((i) => i.count)))
const successRate = computed(() => {
  const total = (stats.value?.successCount ?? 0) + (stats.value?.failCount ?? 0)
  return total ? `${(((stats.value?.successCount ?? 0) / total) * 100).toFixed(1)}%` : '-'
})
const trendLabels = computed(() => (stats.value?.perDay || []).map((d) => d.date.slice(5)))
const trendSeries = computed(() => {
  const max = Math.max(1, ...(stats.value?.perDay || []).flatMap((d) => [d.success, d.fail]))
  const days = stats.value?.perDay || []
  return [
    { name: '成功', color: '#1f8a5b', values: days.map((d) => d.success), fill: true, max },
    { name: '失败', color: '#c43728', values: days.map((d) => d.fail), max }
  ]
})

async function loadStats() {
  const { data } = await request.get<ApiResult<LoginLogStats>>('/monitor/login-logs/stats', { params: { days: 7 } })
  stats.value = data.data
}

async function loadLogs() {
  loading.value = true
  try {
    const params: Record<string, unknown> = { pageNum: pagination.pageNum, pageSize: pagination.pageSize }
    if (filters.status) params.status = filters.status
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    const { data } = await request.get<ApiResult<PageResult<LoginLog>>>('/monitor/login-logs', { params })
    logs.value = data.data?.records || []
    pagination.total = data.data?.total || 0
  } finally {
    loading.value = false
  }
}

function resetAndLoad() {
  pagination.pageNum = 1
  loadLogs()
}

function refresh() {
  loadStats()
  loadLogs()
}

onMounted(refresh)
</script>
