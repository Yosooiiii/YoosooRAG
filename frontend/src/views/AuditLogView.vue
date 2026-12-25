<template>
  <div class="ys-page">
    <section class="ys-surface-pad">
      <div class="ys-toolbar filter-bar">
        <div class="ys-toolbar-group">
          <t-select v-model="filters.module" clearable placeholder="全部模块" style="width: 144px" @change="resetAndLoad">
            <t-option value="AUTH" label="认证安全 (AUTH)" />
            <t-option value="RAG" label="知识库 (RAG)" />
            <t-option value="DOC_STUDIO" label="公文工作台" />
            <t-option value="OA" label="OA 审批" />
            <t-option value="ADMIN" label="系统管理" />
            <t-option value="RBAC" label="角色菜单 (RBAC)" />
            <t-option value="DICT" label="数据字典" />
            <t-option value="STORAGE" label="存储配置" />
            <t-option value="FILE" label="文件库" />
          </t-select>

          <t-select v-model="filters.status" clearable placeholder="执行结果" style="width: 120px" @change="resetAndLoad">
            <t-option value="SUCCESS" label="SUCCESS" />
            <t-option value="FAILED" label="FAILED" />
          </t-select>

          <t-input
            v-model="filters.keyword"
            clearable
            placeholder="搜索 TraceId、操作人、URI 或动作..."
            style="width: 260px"
            @enter="resetAndLoad"
            @clear="resetAndLoad"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>
        </div>

        <t-button variant="outline" :loading="loading" @click="loadLogs">
          <template #icon><RefreshIcon /></template>
          刷新日志
        </t-button>
      </div>

      <t-skeleton
        v-if="loading && logs.length === 0"
        animation="flashed"
        :row-col="[{ height: '40px' }, { height: '40px' }, { height: '40px' }, { height: '40px' }]"
      />

      <template v-else-if="logs.length > 0">
        <div class="ys-table-wrap">
          <t-table
            row-key="id"
            :data="logs"
            :columns="columns"
            :loading="loading"
            hover
            size="medium"
            @row-click="onRowClick"
          >
            <template #createdAt="{ row }">
              <span class="mono time-cell">{{ formatDateTime(row.createdAt) }}</span>
            </template>

            <template #traceId="{ row }">
              <span class="mono trace-cell" :title="row.traceId || ''">
                {{ row.traceId ? row.traceId.slice(0, 12) : '-' }}
              </span>
            </template>

            <template #operator="{ row }">
              <div class="op-user-cell">
                <span>{{ row.operator }}</span>
                <span v-if="row.roleCode" class="role-sub">{{ roleLabel(row.roleCode) }}</span>
              </div>
            </template>

            <template #module="{ row }">
              <t-tag size="small" variant="light" :theme="moduleTheme(row.module)">
                {{ row.module }}
              </t-tag>
            </template>

            <template #action="{ row }">
              <span class="mono action-code">{{ row.action }}</span>
            </template>

            <template #request="{ row }">
              <div v-if="row.requestUri" class="req-cell" :title="`${row.httpMethod || ''} ${row.requestUri}`">
                <span v-if="row.httpMethod" class="method-pill mono" :class="methodClass(row.httpMethod)">
                  {{ row.httpMethod }}
                </span>
                <span class="mono uri-text">{{ row.requestUri }}</span>
              </div>
              <span v-else class="muted-cell">{{ row.detail || '-' }}</span>
            </template>

            <template #clientIp="{ row }">
              <span class="mono time-cell">{{ row.clientIp || '-' }}</span>
            </template>

            <template #costMs="{ row }">
              <span class="mono tabular-nums" :class="{ 'slow-ms': (row.costMs ?? 0) >= 1000 }">
                {{ row.costMs !== undefined && row.costMs !== null ? `${row.costMs} ms` : '-' }}
              </span>
            </template>

            <template #status="{ row }">
              <t-tag size="small" variant="light" :theme="row.status === 'SUCCESS' ? 'success' : 'danger'">
                {{ row.status }}
              </t-tag>
            </template>

            <template #op="{ row }">
              <t-link theme="primary" hover="color" @click.stop="openDetail(row)">详情</t-link>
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
        <div class="ys-empty-icon"><HistoryIcon size="20px" /></div>
        <p class="ys-empty-title">暂无匹配的审计日志</p>
        <p class="ys-empty-desc">系统自动记录全链路 TraceId、HTTP 请求、耗时、客户端 IP 及脱敏参数轨迹。</p>
      </div>
    </section>

    <t-drawer
      v-model:visible="detailVisible"
      header="审计日志全链路详情"
      size="560px"
      :close-btn="true"
      :footer="false"
    >
      <div v-if="activeLog" class="detail-stack">
        <div class="detail-grid">
          <div class="meta-item span-2">
            <span class="meta-label">TraceId</span>
            <div class="trace-copy-row">
              <span class="mono meta-value">{{ activeLog.traceId || '-' }}</span>
              <t-button
                v-if="activeLog.traceId"
                size="small"
                variant="text"
                theme="primary"
                @click="copyTraceId(activeLog.traceId)"
              >
                <template #icon><CopyIcon /></template>
                复制
              </t-button>
            </div>
          </div>

          <div class="meta-item">
            <span class="meta-label">操作人 / 角色</span>
            <span class="meta-value">{{ activeLog.operator }} · {{ roleLabel(activeLog.roleCode) }}</span>
          </div>

          <div class="meta-item">
            <span class="meta-label">记录时间</span>
            <span class="mono meta-value">{{ formatDateTime(activeLog.createdAt) }}</span>
          </div>

          <div class="meta-item">
            <span class="meta-label">模块 / 动作</span>
            <span class="meta-value">
              <t-tag size="small" variant="light" :theme="moduleTheme(activeLog.module)">{{ activeLog.module }}</t-tag>
              <span class="mono ml-6">{{ activeLog.action }}</span>
            </span>
          </div>

          <div class="meta-item">
            <span class="meta-label">结果 / 耗时</span>
            <span class="meta-value">
              <t-tag size="small" variant="light" :theme="activeLog.status === 'SUCCESS' ? 'success' : 'danger'">
                {{ activeLog.status }}
              </t-tag>
              <span class="mono tabular-nums ml-6">
                {{ activeLog.costMs !== undefined && activeLog.costMs !== null ? `${activeLog.costMs} ms` : '-' }}
              </span>
            </span>
          </div>

          <div class="meta-item span-2">
            <span class="meta-label">请求端点</span>
            <span class="mono meta-value">
              {{ activeLog.httpMethod ? `${activeLog.httpMethod} ` : '' }}{{ activeLog.requestUri || '-' }}
            </span>
          </div>

          <div class="meta-item">
            <span class="meta-label">客户端 IP</span>
            <span class="mono meta-value">{{ activeLog.clientIp || '-' }}</span>
          </div>

          <div class="meta-item">
            <span class="meta-label">目标对象 ID</span>
            <span class="mono meta-value">{{ activeLog.targetId || '-' }}</span>
          </div>
        </div>

        <div v-if="activeLog.detail" class="detail-block">
          <span class="block-label">业务操作摘要</span>
          <p class="summary-text">{{ activeLog.detail }}</p>
        </div>

        <div class="detail-block">
          <span class="block-label">请求参数（已自动脱敏）</span>
          <pre class="code-box mono">{{ formatParams(activeLog.requestParams) }}</pre>
        </div>

        <div v-if="activeLog.errorMsg" class="detail-block">
          <span class="block-label error-label">异常 / 错误信息</span>
          <pre class="error-box mono">{{ activeLog.errorMsg }}</pre>
        </div>
      </div>
    </t-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol, type RowEventContext } from 'tdesign-vue-next'
import { CopyIcon, HistoryIcon, RefreshIcon, SearchIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import type { PageResult, SysAuditLog } from '@/types/api'
import { formatDateTime, roleLabel } from '@/utils/format'

const loading = ref(false)
const logs = ref<SysAuditLog[]>([])

const filters = reactive({
  module: '',
  status: '',
  keyword: ''
})

const pagination = reactive({
  pageNum: 1,
  pageSize: 15,
  total: 0
})

const detailVisible = ref(false)
const activeLog = ref<SysAuditLog | null>(null)

const columns: PrimaryTableCol<SysAuditLog>[] = [
  { colKey: 'createdAt', title: '时间', width: 152, ellipsis: true },
  { colKey: 'traceId', title: 'TraceId', width: 124, ellipsis: true },
  { colKey: 'operator', title: '操作人', width: 120, ellipsis: true },
  { colKey: 'module', title: '模块', width: 100 },
  { colKey: 'action', title: '动作标识', width: 164, ellipsis: true },
  { colKey: 'request', title: '请求路径 / 详情', minWidth: 220, ellipsis: true },
  { colKey: 'clientIp', title: '客户端 IP', width: 124, ellipsis: true },
  { colKey: 'costMs', title: '耗时', width: 84, align: 'right' },
  { colKey: 'status', title: '状态', width: 88 },
  { colKey: 'op', title: '操作', width: 72, fixed: 'right' }
]

function moduleTheme(mod?: string): 'primary' | 'success' | 'warning' | 'danger' | 'default' {
  if (mod === 'OA') return 'warning'
  if (mod === 'RAG' || mod === 'DOC_STUDIO' || mod === 'STORAGE') return 'primary'
  if (mod === 'ADMIN') return 'danger'
  if (mod === 'AUTH') return 'success'
  return 'default'
}

function methodClass(method?: string) {
  const m = (method || '').toUpperCase()
  if (m === 'GET') return 'm-get'
  if (m === 'POST') return 'm-post'
  if (m === 'PUT') return 'm-put'
  if (m === 'DELETE') return 'm-del'
  return ''
}

function formatParams(raw?: string) {
  if (!raw || !raw.trim()) return '无请求参数记录'
  try {
    return JSON.stringify(JSON.parse(raw), null, 2)
  } catch {
    return raw
  }
}

async function copyTraceId(val: string) {
  try {
    await navigator.clipboard.writeText(val)
    MessagePlugin.success('TraceId 已复制')
  } catch {
    MessagePlugin.info(val)
  }
}

function openDetail(row: SysAuditLog) {
  activeLog.value = row
  detailVisible.value = true
}

function onRowClick(ctx: RowEventContext<SysAuditLog>) {
  openDetail(ctx.row)
}

async function loadLogs() {
  loading.value = true
  try {
    const params: Record<string, unknown> = {
      pageNum: pagination.pageNum,
      pageSize: pagination.pageSize
    }
    if (filters.module) params.module = filters.module
    if (filters.status) params.status = filters.status
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()

    const { data } = await request.get<ApiResult<PageResult<SysAuditLog> | SysAuditLog[]>>('/admin/audit-logs', { params })
    const payload = data.data
    if (Array.isArray(payload)) {
      logs.value = payload
      pagination.total = payload.length
    } else {
      logs.value = payload?.records || []
      pagination.total = Number(payload?.total ?? 0)
    }
  } finally {
    loading.value = false
  }
}

function resetAndLoad() {
  pagination.pageNum = 1
  loadLogs()
}

onMounted(loadLogs)
</script>

<style scoped>
.filter-bar {
  margin-bottom: 14px;
}

.time-cell {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.trace-cell {
  font-size: 12px;
  color: var(--ys-brand);
}

.op-user-cell {
  display: flex;
  flex-direction: column;
  line-height: 1.3;
}

.role-sub {
  font-size: 11px;
  color: var(--ys-ink-muted);
}

.action-code {
  font-size: 12px;
  color: var(--ys-ink-primary);
}

.req-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 100%;
  overflow: hidden;
}

.method-pill {
  font-size: 10.5px;
  font-weight: 600;
  padding: 0 5px;
  border-radius: 4px;
  line-height: 18px;
  flex-shrink: 0;
  background: var(--ys-bg-subtle);
  color: var(--ys-ink-secondary);
}

.method-pill.m-get { background: var(--ys-success-soft); color: var(--ys-success); }
.method-pill.m-post { background: var(--ys-brand-soft); color: var(--ys-brand); }
.method-pill.m-put { background: var(--ys-warn-soft); color: var(--ys-warn); }
.method-pill.m-del { background: var(--ys-danger-soft); color: var(--ys-danger); }

.uri-text {
  font-size: 12px;
  color: var(--ys-ink-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.muted-cell {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.slow-ms {
  color: var(--ys-danger);
  font-weight: 600;
}

.detail-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.detail-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 16px;
  padding: 14px 16px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
}

.meta-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.span-2 {
  grid-column: span 2;
}

.meta-label {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.meta-value {
  font-size: 13px;
  font-weight: 500;
  color: var(--ys-ink-primary);
  word-break: break-all;
}

.trace-copy-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ml-6 {
  margin-left: 6px;
}

.detail-block {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.block-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.error-label {
  color: var(--ys-danger);
}

.summary-text {
  margin: 0;
  font-size: 13px;
  color: var(--ys-ink-secondary);
  line-height: 1.6;
}

.code-box {
  margin: 0;
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  font-size: 12px;
  line-height: 1.55;
  color: var(--ys-ink-primary);
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 280px;
  overflow-y: auto;
}

.error-box {
  margin: 0;
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--ys-danger-soft);
  border: 1px solid #f5c2be;
  font-size: 12px;
  line-height: 1.55;
  color: var(--ys-danger);
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 240px;
  overflow-y: auto;
}

@media (max-width: 540px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
  .span-2 {
    grid-column: span 1;
  }
}
</style>
