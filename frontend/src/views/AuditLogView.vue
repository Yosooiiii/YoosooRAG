<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="ys-toolbar filter-bar">
        <div class="ys-toolbar-group">
          <t-select v-model="filters.module" clearable placeholder="全部模块" style="width: 140px" @change="loadLogs">
            <t-option value="AUTH" label="认证安全" />
            <t-option value="RAG" label="知识库 RAG" />
            <t-option value="DOC_STUDIO" label="AI 公文工作台" />
            <t-option value="OA" label="OA 审批" />
            <t-option value="ADMIN" label="系统管理" />
          </t-select>

          <t-input
            v-model="filters.keyword"
            clearable
            placeholder="搜索操作人、动作或详情..."
            style="width: 260px"
            @enter="loadLogs"
            @clear="loadLogs"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>

          <t-select v-model="filters.limit" style="width: 118px" @change="loadLogs">
            <t-option :value="50" label="近 50 条" />
            <t-option :value="100" label="近 100 条" />
            <t-option :value="200" label="近 200 条" />
          </t-select>
        </div>

        <t-button variant="outline" :loading="loading" @click="loadLogs">
          <template #icon><RefreshIcon /></template>
          刷新日志
        </t-button>
      </div>

      <t-skeleton v-if="loading && !logs.length" animation="flashed" :row-col="[{ height: '40px' }, { height: '40px' }, { height: '40px' }, { height: '40px' }]" />

      <template v-else-if="logs.length > 0">
        <div class="ys-table-wrap">
          <t-table
            row-key="id"
            :data="pagedLogs"
            :columns="columns"
            :loading="loading"
            hover
            size="medium"
          >
            <template #createdAt="{ row }">
              <span class="mono time-cell">{{ formatDateTime(row.createdAt) }}</span>
            </template>
            <template #roleCode="{ row }">
              <t-tag size="small" variant="light">{{ roleLabel(row.roleCode) }}</t-tag>
            </template>
            <template #module="{ row }">
              <t-tag size="small" variant="light" :theme="moduleTheme(row.module)">
                {{ row.module }}
              </t-tag>
            </template>
            <template #action="{ row }">
              <span class="mono action-code">{{ row.action }}</span>
            </template>
            <template #status="{ row }">
              <t-tag size="small" variant="light" :theme="row.status === 'SUCCESS' ? 'success' : 'danger'">
                {{ row.status }}
              </t-tag>
            </template>
          </t-table>
        </div>

        <div class="ys-pagination-bar">
          <t-pagination
            v-model="pagination.current"
            v-model:page-size="pagination.pageSize"
            :total="logs.length"
            :page-size-options="[10, 20, 50]"
            size="small"
            show-jumper
          />
        </div>
      </template>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><HistoryIcon size="20px" /></div>
        <p class="ys-empty-title">暂无匹配的审计日志</p>
        <p class="ys-empty-desc">系统会自动记录登录认证、文档入库与切片修订、审批流转、成员与参数变更等关键操作轨迹。</p>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import type { PrimaryTableCol } from 'tdesign-vue-next'
import { HistoryIcon, RefreshIcon, SearchIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import type { SysAuditLog } from '@/types/api'
import { formatDateTime, roleLabel } from '@/utils/format'

const loading = ref(false)
const logs = ref<SysAuditLog[]>([])

const filters = reactive({
  module: '',
  keyword: '',
  limit: 100
})

const pagination = reactive({
  current: 1,
  pageSize: 10
})

const pagedLogs = computed(() => {
  const start = (pagination.current - 1) * pagination.pageSize
  return logs.value.slice(start, start + pagination.pageSize)
})

const columns: PrimaryTableCol<SysAuditLog>[] = [
  { colKey: 'createdAt', title: '时间', width: 160, ellipsis: true },
  { colKey: 'operator', title: '操作人', width: 120, ellipsis: true },
  { colKey: 'roleCode', title: '角色', width: 112 },
  { colKey: 'module', title: '模块', width: 104 },
  { colKey: 'action', title: '动作标识', width: 184, ellipsis: true },
  { colKey: 'detail', title: '操作详情', minWidth: 260, ellipsis: true },
  { colKey: 'status', title: '结果', width: 92 }
]

function moduleTheme(mod?: string): 'primary' | 'success' | 'warning' | 'danger' | 'default' {
  if (mod === 'OA') return 'warning'
  if (mod === 'RAG') return 'primary'
  if (mod === 'DOC_STUDIO') return 'primary'
  if (mod === 'ADMIN') return 'danger'
  if (mod === 'AUTH') return 'success'
  return 'default'
}

async function loadLogs() {
  loading.value = true
  try {
    const params: Record<string, unknown> = { limit: filters.limit }
    if (filters.module) params.module = filters.module
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    const { data } = await request.get<ApiResult<SysAuditLog[]>>('/admin/audit-logs', { params })
    logs.value = data.data || []
    pagination.current = 1
  } finally {
    loading.value = false
  }
}

onMounted(loadLogs)
</script>

<style scoped>
.filter-bar {
  margin-bottom: 14px;
}

.time-cell {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.action-code {
  font-size: 12.5px;
  color: var(--ys-ink-primary);
}
</style>
