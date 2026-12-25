<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="ys-toolbar mon-toolbar">
        <div class="ys-toolbar-group">
          <t-switch v-model="auto" size="small" />
          <span class="mon-muted">自动刷新 (10s)</span>
        </div>
        <t-button variant="outline" :loading="loading" @click="load">
          <template #icon><RefreshIcon /></template>
          刷新
        </t-button>
      </div>

      <div class="mon-strip">
        <div class="mon-kpi">
          <span class="mon-kpi-label">在线会话</span>
          <span class="mon-kpi-value">{{ sessions.length }}</span>
        </div>
        <div class="mon-kpi">
          <span class="mon-kpi-label">在线用户</span>
          <span class="mon-kpi-value">{{ distinctUsers }}</span>
        </div>
      </div>

      <t-skeleton v-if="loading && sessions.length === 0" animation="flashed" :row-col="[{ height: '40px' }, { height: '40px' }, { height: '40px' }]" />

      <div v-else-if="sessions.length > 0" class="ys-table-wrap">
        <t-table row-key="tokenId" :data="sessions" :columns="columns" :loading="loading" hover size="medium">
          <template #user="{ row }">
            <span>{{ row.nickname || row.username }}</span>
            <span class="mon-muted"> @{{ row.username }}</span>
            <t-tag v-if="row.current" size="small" variant="light" theme="primary" class="ml-6">当前会话</t-tag>
          </template>
          <template #roleCode="{ row }">{{ roleLabel(row.roleCode) }}</template>
          <template #client="{ row }">{{ [row.browser, row.os].filter(Boolean).join(' / ') || '-' }}</template>
          <template #clientIp="{ row }"><span class="mono">{{ row.clientIp || '-' }}</span></template>
          <template #loginTime="{ row }"><span class="mono">{{ formatDateTime(row.loginTime) }}</span></template>
          <template #lastActiveAt="{ row }">
            <span class="mono" :title="formatDateTime(row.lastActiveAt)">{{ formatRelative(row.lastActiveAt) }}</span>
          </template>
          <template #op="{ row }">
            <t-link v-if="!row.current" theme="danger" hover="color" @click.stop="kick(row)">强制下线</t-link>
            <t-button v-else size="small" variant="text" theme="danger" disabled>强制下线</t-button>
          </template>
        </t-table>
      </div>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><UserListIcon size="20px" /></div>
        <p class="ys-empty-title">暂无在线会话</p>
        <p class="ys-empty-desc">登录后的有效令牌会在此展示，可对异常会话强制下线。</p>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { DialogPlugin, MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import { RefreshIcon, UserListIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import type { OnlineSession } from '@/types/api'
import { formatDateTime, formatRelative, roleLabel } from '@/utils/format'

const loading = ref(false)
const auto = ref(true)
const sessions = ref<OnlineSession[]>([])
let timer: number | undefined

const distinctUsers = computed(() => new Set(sessions.value.map((s) => s.userId)).size)

const columns: PrimaryTableCol<OnlineSession>[] = [
  { colKey: 'user', title: '用户', minWidth: 200, ellipsis: true },
  { colKey: 'deptName', title: '部门', width: 120, ellipsis: true },
  { colKey: 'roleCode', title: '角色', width: 100, ellipsis: true },
  { colKey: 'client', title: '浏览器 / 系统', width: 180, ellipsis: true },
  { colKey: 'clientIp', title: '登录 IP', width: 124, ellipsis: true },
  { colKey: 'loginTime', title: '登录时间', width: 152, ellipsis: true },
  { colKey: 'lastActiveAt', title: '最近活跃', width: 112, ellipsis: true },
  { colKey: 'op', title: '操作', width: 96, fixed: 'right' }
]

async function load() {
  loading.value = true
  try {
    const { data } = await request.get<ApiResult<OnlineSession[]>>('/monitor/online')
    sessions.value = data.data || []
  } finally {
    loading.value = false
  }
}

function kick(row: OnlineSession) {
  const dlg = DialogPlugin.confirm({
    header: '强制下线',
    body: `确认将 ${row.nickname || row.username}（${row.clientIp || '未知 IP'}）的该会话强制下线？`,
    confirmBtn: { content: '强制下线', theme: 'danger' },
    onConfirm: async () => {
      await request.post(`/monitor/online/${row.tokenId}/kick`)
      MessagePlugin.success('已强制下线')
      dlg.destroy()
      load()
    }
  })
}

function schedule() {
  window.clearInterval(timer)
  if (auto.value) timer = window.setInterval(load, 10000)
}

watch(auto, schedule)
onMounted(() => {
  load()
  schedule()
})
onBeforeUnmount(() => window.clearInterval(timer))
</script>

<style scoped>
.ml-6 { margin-left: 6px; }
</style>
