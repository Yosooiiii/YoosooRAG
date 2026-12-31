<template>
  <div class="ys-page">
    <section class="ys-surface-pad ec-hero">
      <div>
        <h2 style="margin: 0 0 6px; color: #0c4a6e">🔌 开放嵌入与模块化集成中心</h2>
        <p style="margin: 0; font-size: 13px; color: #475569; line-height: 1.6">
          YoosooRAG 已完成<strong>前后端模块化可插拔解耦</strong>：任意功能模块均支持通过 <code>?embed=1&amp;token=JWT</code> 无壳免登嵌入外部 ERP / CRM / OA 系统，并支持 <code>postMessage</code> 双向通信；后端支持通过 <code>YOSOO_MODULE_*</code> 环境变量按需裁剪或物理抽取为独立微服务。
        </p>
      </div>
      <div class="ec-hero-actions">
        <t-button variant="outline" @click="copyHostSdk">📋 复制宿主 postMessage 监听代码</t-button>
      </div>
    </section>

    <section class="ec-grid">
      <div v-for="m in modules" :key="m.code" class="ec-card">
        <div class="ec-card-head">
          <div style="display: flex; align-items: center; gap: 8px">
            <strong>{{ m.name }}</strong>
            <t-tag size="small" variant="light" :theme="m.enabled ? 'primary' : 'default'">
              {{ m.enabled ? '模块已启用' : '已关闭' }}
            </t-tag>
          </div>
          <code class="ec-pkg">module/{{ m.backendModule }}</code>
        </div>

        <p class="ec-desc">{{ m.description }}</p>

        <div class="ec-meta">
          <span>独立数据表：</span>
          <code v-for="tb in m.tables" :key="tb" class="ec-tb-pill">{{ tb }}</code>
        </div>

        <div class="ec-url-box">
          <code>{{ fullEmbedUrl(m.embedPath) }}</code>
        </div>

        <div class="ec-ops">
          <t-button size="small" theme="primary" @click="openLiveEmbedPreview(m)">▶ 实时 iframe 预览</t-button>
          <t-button size="small" variant="outline" @click="copyText(fullEmbedUrl(m.embedPath), '已复制纯净嵌入 URL')">复制 URL</t-button>
          <t-button size="small" variant="outline" @click="copyIframe(m)">复制 iframe</t-button>
        </div>
      </div>
    </section>

    <!-- 实时 iframe 无壳嵌入体验弹窗 -->
    <t-dialog
      v-model:visible="previewVisible"
      :header="`实时第三方系统 iframe 嵌入预览：${previewModule?.name || ''}`"
      width="92vw"
      top="3vh"
      :footer="false"
    >
      <div v-if="previewModule" class="ec-preview-wrap">
        <div class="ec-preview-bar">
          <span>模拟外部 ERP/OA 系统容器 → <code>{{ fullEmbedUrl(previewModule.embedPath) }}</code></span>
          <span v-if="lastEmbedEvent" class="ec-evt-pill">最近收到子模块事件：{{ lastEmbedEvent }}</span>
        </div>
        <iframe
          :src="fullEmbedUrl(previewModule.embedPath)"
          class="ec-iframe"
          frameborder="0"
        />
      </div>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { MessagePlugin } from 'tdesign-vue-next'
import request, { type ApiResult } from '@/api/request'

interface EmbedModuleItem {
  code: string
  name: string
  backendModule: string
  enabled: boolean
  embedPath: string
  description: string
  tables: string[]
  events: string[]
}

const modules = ref<EmbedModuleItem[]>([])
const previewVisible = ref(false)
const previewModule = ref<EmbedModuleItem | null>(null)
const lastEmbedEvent = ref('')

function fullEmbedUrl(path: string): string {
  return `${window.location.origin}${path}`
}

async function copyText(text: string, msg: string) {
  try {
    await navigator.clipboard.writeText(text)
    MessagePlugin.success(msg)
  } catch {
    MessagePlugin.info(text)
  }
}

function copyIframe(m: EmbedModuleItem) {
  const token = localStorage.getItem('yosoo_token') || 'YOUR_JWT_TOKEN'
  const sep = m.embedPath.includes('?') ? '&' : '?'
  const code = `<iframe src="${fullEmbedUrl(m.embedPath)}${sep}token=${token}" width="100%" height="860" frameborder="0" allow="clipboard-write"></iframe>`
  copyText(code, `已复制「${m.name}」的免登 iframe 嵌入代码`)
}

function copyHostSdk() {
  const code = `window.addEventListener('message', (ev) => {
  if (ev.data?.source !== 'yosoo-embed') return;
  const { event, payload } = ev.data;
  if (event === 'CONTRACT_SAVED') {
    console.log('合同模板已保存:', payload.templateId, payload.viewUrl);
  }
});`
  copyText(code, '已复制宿主系统 postMessage 监听代码示例')
}

function openLiveEmbedPreview(m: EmbedModuleItem) {
  previewModule.value = m
  lastEmbedEvent.value = ''
  previewVisible.value = true
}

function onHostMessage(ev: MessageEvent) {
  if (ev.data?.source === 'yosoo-embed') {
    lastEmbedEvent.value = `${ev.data.event} (${new Date().toLocaleTimeString('zh-CN')})`
  }
}

async function loadCatalog() {
  const { data } = await request.get<ApiResult<{ modules: EmbedModuleItem[] }>>('/system/embed/catalog')
  modules.value = data.data?.modules || []
}

onMounted(() => {
  window.addEventListener('message', onHostMessage)
  loadCatalog()
})

onBeforeUnmount(() => {
  window.removeEventListener('message', onHostMessage)
})
</script>

<style scoped>
.ec-hero { display: flex; justify-content: space-between; align-items: center; gap: 16px; flex-wrap: wrap; background: linear-gradient(135deg, #f0f9ff, #ffffff); border: 1px solid #bae6fd; }
.ec-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.ec-card { background: #fff; border: 1px solid #e2e8f0; border-radius: 10px; padding: 16px; display: flex; flex-direction: column; gap: 10px; }
.ec-card-head { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.ec-pkg { font-size: 11px; background: #f1f5f9; color: #334155; padding: 2px 7px; border-radius: 4px; }
.ec-desc { margin: 0; font-size: 12.5px; color: #475569; line-height: 1.5; min-height: 36px; }
.ec-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; font-size: 11.5px; color: #64748b; }
.ec-tb-pill { background: #eff6ff; color: #1d4ed8; padding: 1px 6px; border-radius: 4px; font-size: 11px; }
.ec-url-box { background: #f8fafc; border: 1px dashed #cbd5e1; border-radius: 6px; padding: 6px 9px; font-size: 11.5px; color: #0284c7; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ec-ops { display: flex; gap: 8px; flex-wrap: wrap; }
.ec-preview-wrap { display: flex; flex-direction: column; gap: 8px; }
.ec-preview-bar { display: flex; justify-content: space-between; align-items: center; font-size: 12px; color: #475569; background: #f0f9ff; padding: 6px 10px; border-radius: 6px; }
.ec-evt-pill { background: #dbeafe; color: #1d4ed8; padding: 2px 8px; border-radius: 999px; font-weight: 600; }
.ec-iframe { width: 100%; height: 76vh; border: 1px solid #cbd5e1; border-radius: 8px; background: #fff; }
@media (max-width: 960px) { .ec-grid { grid-template-columns: 1fr; } }
</style>
