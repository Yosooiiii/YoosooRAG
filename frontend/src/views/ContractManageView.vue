<template>
  <div class="ys-page">
    <section class="cm-kpi-strip">
      <div class="cm-kpi-item">
        <span class="cm-kpi-label">合同模板总数</span>
        <strong class="cm-kpi-val tabular-nums">{{ templates.length }}</strong>
      </div>
      <div class="cm-kpi-item">
        <span class="cm-kpi-label">大宗贸易 / 采购范本</span>
        <strong class="cm-kpi-val tabular-nums">{{ templates.filter(t => t.category === 'PURCHASE').length }}</strong>
      </div>
      <div class="cm-kpi-item">
        <span class="cm-kpi-label">自定义制作模板</span>
        <strong class="cm-kpi-val tabular-nums">{{ templates.filter(t => !t.isBuiltin).length }}</strong>
      </div>
      <div class="cm-kpi-item">
        <span class="cm-kpi-label">累计业务套打/引用次数</span>
        <strong class="cm-kpi-val tabular-nums">{{ totalUsage }}</strong>
      </div>
    </section>

    <section class="ys-surface-pad">
      <div class="cm-toolbar">
        <div class="cm-toolbar-left">
          <t-input v-model="keyword" placeholder="搜索模板名称 / 编码 / 说明..." style="width: 260px" clearable />
          <t-select v-model="category" clearable placeholder="全部分类" style="width: 150px">
            <t-option value="" label="全部分类" />
            <t-option value="PURCHASE" label="大宗贸易 / 采购" />
            <t-option value="TECH_DEV" label="技术开发" />
            <t-option value="SERVICE" label="专业服务" />
            <t-option value="NDA" label="保密协议" />
            <t-option value="LABOR" label="人事劳务" />
          </t-select>
          <t-button variant="outline" :loading="loading" @click="loadAll">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <div class="cm-toolbar-right" style="display: flex; gap: 8px">
          <t-button variant="outline" theme="primary" @click="router.push('/contract-studio?aiImport=1')">
            ✨ AI 导入 PDF/Word 生成合同
          </t-button>
          <t-button theme="primary" @click="router.push('/contract-studio?new=1')">
            <template #icon><AddIcon /></template>
            新建空白合同模板
          </t-button>
        </div>
      </div>

      <div class="cm-hint-banner">
        <strong>积木报表风格业务引用说明：</strong>
        每个合同模板都有唯一的 <code>模板 ID</code> 与独立访问地址 <code>/contract-view/{id}?orderId={业务单ID}</code>。OA 审批、ERP 贸易订单或外部系统只需携带业务参数跳转或 <code>iframe</code> 嵌入该地址，即可实时拉取数据库数值渲染正式 A4 合同并一键套打。
      </div>

      <div class="cm-grid">
        <div v-for="tpl in filteredTemplates" :key="tpl.id" class="cm-card">
          <div class="cm-card-head">
            <div class="cm-card-title-row">
              <t-tag size="small" variant="light" :theme="tpl.isBuiltin ? 'primary' : 'success'">
                {{ tpl.isBuiltin ? '内置范本' : '自定义' }}
              </t-tag>
              <t-tag size="small" variant="outline">{{ categoryLabel(tpl.category) }}</t-tag>
              <span class="cm-id-pill">ID: {{ tpl.id }}</span>
            </div>
            <h3 class="cm-card-title">{{ tpl.name }}</h3>
            <p class="cm-card-desc">{{ tpl.description || '可视化拖拽合同模板' }}</p>
          </div>

          <div class="cm-ref-box">
            <span class="cm-ref-label">业务引用地址：</span>
            <code class="cm-ref-url">{{ buildViewUrl(tpl.id) }}</code>
            <t-link theme="primary" size="small" @click="copyText(buildViewUrl(tpl.id), '已复制业务引用地址')">复制链接</t-link>
            <t-link theme="default" size="small" @click="copyEmbedCode(tpl.id)">复制 iframe</t-link>
          </div>

          <div class="cm-card-meta">
            <span>编码：<code>{{ tpl.templateCode }}</code></span>
            <span>使用：{{ tpl.usageCount || 0 }} 次</span>
            <span>创建人：{{ tpl.createdBy || 'system' }}</span>
          </div>

          <div class="cm-card-actions">
            <t-button size="small" theme="primary" @click="router.push(`/contract-studio/${tpl.id}`)">
              进入设计器
            </t-button>
            <t-button size="small" variant="outline" @click="openBizPreviewDialog(tpl)">
              业务参数预览
            </t-button>
            <t-button size="small" variant="outline" @click="cloneTpl(tpl.id)">
              克隆副本
            </t-button>
            <t-popconfirm content="确认删除该合同模板？" @confirm="deleteTpl(tpl.id)">
              <t-button size="small" theme="danger" variant="text">删除</t-button>
            </t-popconfirm>
          </div>
        </div>
      </div>
    </section>

    <!-- 业务参数引用预览弹窗 -->
    <t-dialog
      v-model:visible="bizPreviewVisible"
      :header="`业务引用与套打预览：${previewTpl?.name || ''}`"
      width="560px"
      @confirm="jumpToBusinessView"
    >
      <t-form label-align="top" size="small">
        <t-form-item label="绑定一条真实 OA 审批单（自动传入 ?orderId=xxx 拉取数据库数值）">
          <t-select v-model="selectedOrderId" clearable placeholder="可选：不选则按模板默认值渲染">
            <t-option
              v-for="o in dbOrders"
              :key="o.id"
              :value="o.id"
              :label="`#${o.id} · ${o.order_no} · ${o.title} (¥${o.amount})`"
            />
          </t-select>
        </t-form-item>
        <t-form-item label="附加 URL 动态覆盖参数（如 buyerName=上海某某公司&totalAmount=500000）">
          <t-input v-model="extraQueryStr" placeholder="key1=val1&key2=val2（可选）" />
        </t-form-item>
        <t-form-item label="最终生成的业务引用地址">
          <t-input :value="computedPreviewUrl" readonly />
        </t-form-item>
      </t-form>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import { AddIcon, RefreshIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'

interface ContractTemplate {
  id: number
  templateCode: string
  name: string
  category: string
  description?: string
  isBuiltin?: boolean
  usageCount?: number
  createdBy?: string
}

const router = useRouter()
const loading = ref(false)
const templates = ref<ContractTemplate[]>([])
const dbOrders = ref<any[]>([])
const keyword = ref('')
const category = ref('')

const bizPreviewVisible = ref(false)
const previewTpl = ref<ContractTemplate | null>(null)
const selectedOrderId = ref<number | undefined>(undefined)
const extraQueryStr = ref('')

const totalUsage = computed(() => templates.value.reduce((acc, t) => acc + (t.usageCount || 0), 0))

const filteredTemplates = computed(() =>
  templates.value.filter((t) => {
    if (category.value && t.category !== category.value) return false
    if (keyword.value.trim()) {
      const kw = keyword.value.trim().toLowerCase()
      return (t.name || '').toLowerCase().includes(kw)
        || (t.templateCode || '').toLowerCase().includes(kw)
        || (t.description || '').toLowerCase().includes(kw)
    }
    return true
  })
)

const computedPreviewUrl = computed(() => {
  if (!previewTpl.value) return ''
  const base = `${window.location.origin}/contract-view/${previewTpl.value.id}`
  const parts: string[] = []
  if (selectedOrderId.value) parts.push(`orderId=${selectedOrderId.value}`)
  if (extraQueryStr.value.trim()) parts.push(extraQueryStr.value.trim().replace(/^\?/, ''))
  return parts.length > 0 ? `${base}?${parts.join('&')}` : base
})

function categoryLabel(cat?: string): string {
  const map: Record<string, string> = {
    PURCHASE: '大宗贸易/采购',
    TECH_DEV: '技术开发',
    SERVICE: '专业服务',
    NDA: '保密协议',
    LABOR: '人事劳务'
  }
  return cat ? map[cat] || cat : '-'
}

function buildViewUrl(id: number): string {
  return `${window.location.origin}/contract-view/${id}?orderId={orderId}`
}

async function copyText(text: string, msg: string) {
  try {
    await navigator.clipboard.writeText(text)
    MessagePlugin.success(msg)
  } catch {
    MessagePlugin.info(text)
  }
}

function copyEmbedCode(id: number) {
  const code = `<iframe src="${window.location.origin}/contract-view/${id}?orderId=1&embed=1" width="100%" height="960" frameborder="0"></iframe>`
  copyText(code, '已复制纯净 iframe 嵌入代码（已带 embed=1 隐藏顶部导航）')
}

function openBizPreviewDialog(tpl: ContractTemplate) {
  previewTpl.value = tpl
  selectedOrderId.value = dbOrders.value[0]?.id
  extraQueryStr.value = ''
  bizPreviewVisible.value = true
}

function jumpToBusinessView() {
  if (!previewTpl.value) return
  const query: Record<string, string> = {}
  if (selectedOrderId.value) query.orderId = String(selectedOrderId.value)
  if (extraQueryStr.value.trim()) {
    new URLSearchParams(extraQueryStr.value.trim().replace(/^\?/, '')).forEach((v, k) => {
      query[k] = v
    })
  }
  bizPreviewVisible.value = false
  router.push({ path: `/contract-view/${previewTpl.value.id}`, query })
}

async function loadAll() {
  loading.value = true
  try {
    const [tplRes, dsRes] = await Promise.all([
      request.get<ApiResult<ContractTemplate[]>>('/doc-studio/contract-templates'),
      request.get<ApiResult<any>>('/doc-studio/contract-templates/data-sources')
    ])
    templates.value = tplRes.data.data || []
    dbOrders.value = dsRes.data.data?.orders || []
  } finally {
    loading.value = false
  }
}

async function cloneTpl(id: number) {
  await request.post(`/doc-studio/contract-templates/${id}/clone`)
  MessagePlugin.success('已克隆模板副本')
  await loadAll()
}

async function deleteTpl(id: number) {
  await request.delete(`/doc-studio/contract-templates/${id}`)
  MessagePlugin.success('模板已删除')
  await loadAll()
}

onMounted(loadAll)
</script>

<style scoped>
.cm-kpi-strip { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 14px; }
.cm-kpi-item { background: #fff; border: 1px solid #e2e8f0; border-radius: 10px; padding: 14px 16px; display: flex; flex-direction: column; gap: 6px; }
.cm-kpi-label { font-size: 12px; color: #64748b; }
.cm-kpi-val { font-size: 24px; color: #0f172a; }
.cm-toolbar { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
.cm-toolbar-left, .cm-toolbar-right { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.cm-hint-banner { background: #eff6ff; border: 1px solid #bfdbfe; border-radius: 8px; padding: 10px 14px; font-size: 12.5px; color: #1e3a8a; margin-bottom: 14px; line-height: 1.6; }
.cm-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.cm-card { border: 1px solid #e2e8f0; border-radius: 10px; padding: 16px; background: #fff; display: flex; flex-direction: column; gap: 10px; transition: box-shadow 0.15s; }
.cm-card:hover { box-shadow: 0 6px 20px rgba(15, 23, 42, 0.06); }
.cm-card-title-row { display: flex; align-items: center; gap: 6px; }
.cm-id-pill { margin-left: auto; font-size: 11px; font-family: monospace; background: #f1f5f9; color: #475569; padding: 2px 7px; border-radius: 999px; }
.cm-card-title { margin: 8px 0 4px; font-size: 16px; color: #0f172a; }
.cm-card-desc { margin: 0; font-size: 12.5px; color: #64748b; line-height: 1.5; min-height: 36px; }
.cm-ref-box { display: flex; align-items: center; gap: 8px; flex-wrap: nowrap; background: #f8fafc; border: 1px dashed #cbd5e1; border-radius: 6px; padding: 7px 10px; font-size: 12px; }
.cm-ref-label { color: #475569; font-weight: 600; white-space: nowrap; flex-shrink: 0; }
.cm-ref-url { font-size: 11.5px; color: #0052d9; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; flex: 1; min-width: 0; }
.cm-card-meta { display: flex; gap: 14px; font-size: 12px; color: #64748b; flex-wrap: wrap; }
.cm-card-actions { display: flex; gap: 8px; flex-wrap: wrap; padding-top: 6px; border-top: 1px solid #f1f5f9; }
@media (max-width: 960px) { .cm-grid, .cm-kpi-strip { grid-template-columns: 1fr; } }
</style>
