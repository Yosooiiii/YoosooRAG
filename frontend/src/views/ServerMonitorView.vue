<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="ys-toolbar mon-toolbar">
        <div class="ys-toolbar-group">
          <t-tag size="small" variant="light" :theme="m?.status === 'UP' ? 'success' : 'warning'">{{ m?.status || '-' }}</t-tag>
          <span class="mon-muted tabular-nums">采集于 {{ m ? formatDateTime(m.collectedAt) : '-' }}</span>
          <t-switch v-model="auto" size="small" />
          <span class="mon-muted">自动刷新 (5s)</span>
        </div>
        <div class="ys-toolbar-group">
          <t-button variant="outline" :loading="testingAlert" @click="sendTestAlert">
            <template #icon><NotificationIcon /></template>
            发送测试告警
          </t-button>
          <t-button variant="outline" :loading="loading" @click="load">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>
      </div>

      <t-skeleton v-if="!m" animation="flashed" :row-col="[{ height: '64px' }, { height: '160px' }, { height: '160px' }]" />

      <template v-else>
        <div class="mon-strip">
          <div class="mon-kpi wide">
            <span class="mon-kpi-label">JVM 堆内存</span>
            <span class="mon-kpi-value">{{ m.jvm.heapUsedMb }} <small>/ {{ m.jvm.heapMaxMb }} MB</small></span>
            <t-progress :percentage="pct(m.jvm.heapUsedMb, m.jvm.heapMaxMb)" size="small" :label="false" :status="pctStatus(pct(m.jvm.heapUsedMb, m.jvm.heapMaxMb))" />
            <span class="mon-kpi-sub">非堆 {{ m.jvm.nonHeapUsedMb }} MB</span>
          </div>
          <div class="mon-kpi">
            <span class="mon-kpi-label">进程 CPU</span>
            <span class="mon-kpi-value">{{ fmtPct(m.cpu.processCpuLoad) }}</span>
            <span class="mon-kpi-sub">系统 {{ fmtPct(m.cpu.systemCpuLoad) }} · {{ m.cpu.availableProcessors }} 核 · 负载 {{ m.cpu.systemLoadAverage >= 0 ? m.cpu.systemLoadAverage.toFixed(2) : '-' }}</span>
          </div>
          <div class="mon-kpi">
            <span class="mon-kpi-label">线程</span>
            <div class="thread-head">
              <span class="mon-kpi-value">{{ m.threads.live }}</span>
              <t-tag size="small" variant="light" :theme="m.threads.virtualThreadsEnabled ? 'success' : 'default'">
                {{ m.threads.virtualThreadsEnabled ? '虚拟线程已启用' : '平台线程' }}
              </t-tag>
            </div>
            <span class="mon-kpi-sub">峰值 {{ m.threads.peak }} · 守护 {{ m.threads.daemon }}</span>
          </div>
          <div class="mon-kpi">
            <span class="mon-kpi-label">运行时长</span>
            <span class="mon-kpi-value">{{ formatDuration(m.jvm.uptimeMs) }}</span>
            <span class="mon-kpi-sub">Java {{ m.jvm.javaVersion || '-' }}</span>
          </div>
          <div class="mon-kpi wide">
            <span class="mon-kpi-label">磁盘</span>
            <span class="mon-kpi-value">{{ diskUsed.toFixed(1) }} <small>/ {{ m.disk.totalGb.toFixed(1) }} GB</small></span>
            <t-progress :percentage="pct(diskUsed, m.disk.totalGb)" size="small" :label="false" :status="pctStatus(pct(diskUsed, m.disk.totalGb))" />
            <span class="mon-kpi-sub">剩余 {{ m.disk.freeGb.toFixed(1) }} GB</span>
          </div>
        </div>

        <div class="mon-grid even">
          <div class="mon-panel">
            <div class="mon-panel-title"><span>堆内存 (MB)</span><span class="mon-muted tabular-nums">{{ last('heapUsedMb') }}</span></div>
            <LineChart :series="[spark('heapUsedMb', '#0052d9')]" :height="56" compact />
          </div>
          <div class="mon-panel">
            <div class="mon-panel-title"><span>CPU 负载</span><span class="mon-muted tabular-nums">{{ fmtPct(history.length ? history[history.length - 1].cpuLoad : -1) }}</span></div>
            <LineChart :series="[{ ...spark('cpuLoad', '#c43728'), max: 100 }]" :height="56" compact />
          </div>
          <div class="mon-panel">
            <div class="mon-panel-title"><span>活跃线程</span><span class="mon-muted tabular-nums">{{ last('liveThreads') }}</span></div>
            <LineChart :series="[spark('liveThreads', '#1f8a5b')]" :height="56" compact />
          </div>
          <div class="mon-panel">
            <div class="mon-panel-title"><span>Hikari 活跃连接</span><span class="mon-muted tabular-nums">{{ last('hikariActive') }}</span></div>
            <LineChart :series="[spark('hikariActive', '#b4690e')]" :height="56" compact />
          </div>
        </div>

        <div class="mon-grid even">
          <div class="mon-panel">
            <div class="mon-panel-title">数据库连接池 (Hikari)</div>
            <table class="kv">
              <tbody>
                <tr><td>活跃 / 最大</td><td>{{ m.hikari?.active ?? 0 }} / {{ m.hikari?.maxPoolSize ?? 0 }}</td></tr>
                <tr><td colspan="2"><t-progress :percentage="pct(m.hikari?.active ?? 0, m.hikari?.maxPoolSize ?? 0)" size="small" :label="false" :status="pctStatus(pct(m.hikari?.active ?? 0, m.hikari?.maxPoolSize ?? 0))" /></td></tr>
                <tr><td>空闲</td><td>{{ m.hikari?.idle ?? 0 }}</td></tr>
                <tr><td>总连接</td><td>{{ m.hikari?.total ?? 0 }}</td></tr>
                <tr><td>等待线程</td><td :class="{ danger: (m.hikari?.waiting ?? 0) > 0 }">{{ m.hikari?.waiting ?? 0 }}</td></tr>
              </tbody>
            </table>
          </div>
          <div class="mon-panel">
            <div class="mon-panel-title">流程与限流</div>
            <table class="kv">
              <tbody>
                <tr><td>流程定义</td><td>{{ m.flowable?.deployedDefinitions ?? 0 }}</td></tr>
                <tr><td>运行中实例</td><td>{{ m.flowable?.runningInstances ?? 0 }}</td></tr>
                <tr><td>待办任务</td><td>{{ m.flowable?.openTasks ?? 0 }}</td></tr>
                <tr><td>限流拦截累计</td><td :class="{ danger: (m.rateLimit?.totalBlocked ?? 0) > 0 }">{{ formatNumber(m.rateLimit?.totalBlocked ?? 0) }}</td></tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="mon-panel sect">
          <div class="mon-panel-title">业务数据</div>
          <div class="mon-strip biz">
            <div v-for="b in bizItems" :key="b.key" class="mon-kpi">
              <span class="mon-kpi-label">{{ b.label }}</span>
              <span class="mon-kpi-value">{{ formatNumber(m.business[b.key]) }}</span>
            </div>
          </div>
        </div>

        <div class="mon-grid even">
          <div class="mon-panel">
            <div class="mon-panel-title">垃圾回收 (GC)</div>
            <div class="ys-table-wrap">
              <t-table row-key="name" :data="m.gc" :columns="gcColumns" size="small">
                <template #count="{ row }"><span class="mono">{{ formatNumber(row.count) }}</span></template>
                <template #timeMs="{ row }"><span class="mono">{{ formatNumber(row.timeMs) }} ms</span></template>
              </t-table>
            </div>
          </div>
          <div class="mon-panel">
            <div class="mon-panel-title">Caffeine 缓存</div>
            <div class="ys-table-wrap">
              <t-table row-key="name" :data="m.caches" :columns="cacheColumns" size="small">
                <template #hitRate="{ row }">
                  <t-progress :percentage="clampPct(row.hitRate)" size="small" status="success" />
                </template>
                <template #estimatedSize="{ row }"><span class="mono">{{ formatNumber(row.estimatedSize) }}</span></template>
                <template #evictionCount="{ row }"><span class="mono">{{ formatNumber(row.evictionCount) }}</span></template>
              </t-table>
            </div>
          </div>
        </div>
      </template>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import { NotificationIcon, RefreshIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import LineChart from '@/components/LineChart.vue'
import type { ServerHistoryPoint, ServerMetrics } from '@/types/api'
import { formatDateTime, formatDuration, formatNumber } from '@/utils/format'

const loading = ref(false)
const testingAlert = ref(false)
const auto = ref(true)
const m = ref<ServerMetrics | null>(null)
const history = ref<ServerHistoryPoint[]>([])
let timer: number | undefined

type BizKey = keyof ServerMetrics['business']
const bizItems: { key: BizKey; label: string }[] = [
  { key: 'users', label: '用户' },
  { key: 'documents', label: '文档' },
  { key: 'chunks', label: '知识片段' },
  { key: 'onlineSessions', label: '在线会话' },
  { key: 'orders', label: '审批单' },
  { key: 'unreadNotifications', label: '未读通知' }
]

const gcColumns: PrimaryTableCol[] = [
  { colKey: 'name', title: '收集器', minWidth: 140, ellipsis: true },
  { colKey: 'count', title: '次数', width: 90, align: 'right' },
  { colKey: 'timeMs', title: '累计耗时', width: 120, align: 'right' }
]
const cacheColumns: PrimaryTableCol[] = [
  { colKey: 'name', title: '缓存', minWidth: 120, ellipsis: true },
  { colKey: 'estimatedSize', title: '条目', width: 76, align: 'right' },
  { colKey: 'hitRate', title: '命中率', width: 140 },
  { colKey: 'evictionCount', title: '淘汰', width: 76, align: 'right' }
]

const diskUsed = computed(() => (m.value ? m.value.disk.totalGb - m.value.disk.freeGb : 0))
const pct = (v: number, max: number) => (max > 0 ? Math.min(100, Math.round((v / max) * 100)) : 0)
const pctStatus = (p: number) => (p >= 90 ? 'error' : p >= 75 ? 'warning' : 'success')
const clampPct = (r?: number) => Math.round(Math.min(100, Math.max(0, Number(r) || 0)))
const fmtPct = (v?: number) => (v === undefined || v === null || v < 0 ? '-' : `${Number(v).toFixed(1)}%`)
const last = (k: keyof ServerHistoryPoint) => (history.value.length ? history.value[history.value.length - 1][k] : '-')
const spark = (k: keyof ServerHistoryPoint, color: string) => ({ name: k, color, fill: true, values: history.value.map((p) => Number(p[k]) || 0) })

async function sendTestAlert() {
  testingAlert.value = true
  try {
    const { data } = await request.post<ApiResult<{ delivered: boolean; message: string }>>('/monitor/alerts/test')
    const res = data.data
    if (res?.delivered) {
      MessagePlugin.success(res.message || '测试告警已发送')
    } else {
      MessagePlugin.warning(res?.message || '测试告警未送达，请检查告警通道配置')
    }
  } finally {
    testingAlert.value = false
  }
}

async function load() {
  loading.value = true
  try {
    const [cur, his] = await Promise.all([
      request.get<ApiResult<ServerMetrics>>('/monitor/server'),
      request.get<ApiResult<ServerHistoryPoint[]>>('/monitor/server/history')
    ])
    m.value = cur.data.data
    history.value = his.data.data || []
  } finally {
    loading.value = false
  }
}

function schedule() {
  window.clearInterval(timer)
  if (auto.value) timer = window.setInterval(load, 5000)
}

watch(auto, schedule)
onMounted(() => {
  load()
  schedule()
})
onBeforeUnmount(() => window.clearInterval(timer))
</script>

<style scoped>
.mon-kpi.wide { flex: 2 1 200px; }
.thread-head { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.mon-kpi-value small { font-size: 12px; font-weight: 400; color: var(--ys-ink-muted); }
.sect { margin-bottom: 16px; }
.mon-strip.biz { margin-bottom: 0; background: transparent; }
.kv { width: 100%; border-collapse: collapse; font-size: 13px; }
.kv td { padding: 6px 0; border-bottom: 1px solid var(--ys-border); color: var(--ys-ink-secondary); }
.kv td:last-child:not([colspan]) { text-align: right; color: var(--ys-ink-primary); font-variant-numeric: tabular-nums; }
.danger { color: var(--ys-danger) !important; }
</style>
