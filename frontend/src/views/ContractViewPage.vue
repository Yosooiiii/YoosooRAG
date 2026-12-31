<template>
  <div class="cv-shell">
    <header class="cv-bar no-print">
      <div class="cv-bar-left">
        <t-button size="small" variant="outline" @click="router.push('/contracts')">← 返回模板管理</t-button>
        <strong class="cv-title">{{ tpl?.name || '合同在线渲染视图' }}</strong>
        <t-tag v-if="route.query.orderId" size="small" theme="success" variant="light">
          已联动业务单 #{{ route.query.orderId }}
        </t-tag>
      </div>
      <div class="cv-bar-right">
        <t-button size="small" variant="outline" @click="router.push(`/contract-studio/${route.params.id}`)">
          进入设计器修改
        </t-button>
        <t-button size="small" theme="primary" @click="printNow">
          <template #icon><PrintIcon /></template>
          打印 / 导出 PDF
        </t-button>
      </div>
    </header>

    <main class="cv-stage">
      <t-loading v-if="loading" text="正在按模板与业务参数实时渲染合同..." />
      <div
        v-else
        class="cv-paper"
        :style="{
          padding: `${pageSettings.padding || 44}px`,
          fontSize: `${pageSettings.fontSize || 13.5}px`,
          fontFamily: pageSettings.fontFamily || `'Songti SC','SimSun',serif`,
          lineHeight: pageSettings.lineHeight || 1.75
        }"
      >
        <template v-for="blk in blocks" :key="blk.id">
          <div class="cv-blk" :style="blkInlineStyle(blk)">
            <!-- 标题头 -->
            <div v-if="blk.type === 'header'" :style="{ textAlign: blk.align || 'center', marginBottom: '16px' }">
              <h1 style="margin: 0 0 6px; font-size: 24px; letter-spacing: 3px">{{ renderText(blk.title) }}</h1>
              <p v-if="blk.subtitle" style="margin: 0; font-size: 13px; color: #475569">{{ renderText(blk.subtitle) }}</p>
            </div>

            <!-- 贸易无边框买卖方抬头 -->
            <div v-else-if="blk.type === 'trade_meta'" class="cv-trade-meta">
              <div class="cv-tm-left">
                <div><strong>{{ renderText(blk.partyALabel || '卖方') }}：</strong>{{ renderText(blk.partyAName) }}</div>
                <div style="margin-top: 18px"><strong>{{ renderText(blk.partyBLabel || '买方') }}：</strong>{{ renderText(blk.partyBName) }}</div>
              </div>
              <div class="cv-tm-right">
                <div><strong>合同编号：</strong>{{ renderText(blk.contractNo) }}</div>
                <div><strong>签订地点：</strong>{{ renderText(blk.signCity) }}</div>
                <div><strong>签订时间：</strong>{{ renderText(blk.signDate) }}</div>
              </div>
            </div>

            <!-- 大宗贸易商品明细表（含合并合计行） -->
            <div v-else-if="blk.type === 'trade_table'" style="margin: 10px 0">
              <div v-if="blk.title" style="margin-bottom: 6px; font-weight: 600">{{ renderText(blk.title) }}</div>
              <table class="cv-table">
                <thead>
                  <tr>
                    <th v-for="(h, i) in blk.tableHeaders || []" :key="i">{{ renderText(h) }}</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="(row, rIdx) in blk.tableCells || []" :key="rIdx">
                    <td v-for="(cell, cIdx) in row" :key="cIdx">{{ renderText(cell) }}</td>
                  </tr>
                  <tr v-if="blk.totalAmount">
                    <td style="font-weight: 600">总金额（人民币）</td>
                    <td :colspan="Math.max(1, (blk.tableHeaders?.length || 2) - 1)" style="text-align: center; font-weight: 700">
                      ￥{{ renderText(blk.totalAmount) }}
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>

            <!-- 下划线填空条款 -->
            <div v-else-if="blk.type === 'underline_field'" class="cv-underline-row">
              <span class="cv-ul-label">{{ renderText(blk.title) }}</span>
              <span class="cv-ul-val">{{ renderText(blk.content) }}</span>
            </div>

            <!-- 多级编号条款（点价/结算规则） -->
            <div v-else-if="blk.type === 'nested_clause'" style="margin: 10px 0">
              <div style="font-weight: 600; margin-bottom: 4px">{{ renderText(blk.title) }}</div>
              <div v-for="(sub, sIdx) in blk.subItems || []" :key="sIdx" class="cv-sub-item">
                {{ renderText(sub) }}
              </div>
            </div>

            <!-- 贸易标准双栏开户行签章表 + 有效期限 -->
            <div v-else-if="blk.type === 'trade_signature'" style="margin-top: 18px">
              <table class="cv-table cv-trade-sig-table">
                <tbody>
                  <tr>
                    <th style="width: 50%; text-align: center">卖　　　方</th>
                    <th style="width: 50%; text-align: center">买　　　方</th>
                  </tr>
                  <tr>
                    <td>
                      <div>卖方（章）：{{ renderText(blk.sellerName) }}</div>
                      <div>住所：{{ renderText(blk.sellerAddress) }}</div>
                      <div>法定代表人：</div>
                      <div>业务联系人：</div>
                      <div>电话：</div>
                      <div>开户银行：{{ renderText(blk.sellerBank) }}</div>
                      <div>账号：{{ renderText(blk.sellerAccount) }}</div>
                      <div>邮政编码：</div>
                    </td>
                    <td>
                      <div>买方（章）：{{ renderText(blk.buyerName) }}</div>
                      <div>住所：{{ renderText(blk.buyerAddress) }}</div>
                      <div>法定代表人：</div>
                      <div>业务联系人：</div>
                      <div>电话：</div>
                      <div>开户银行：{{ renderText(blk.buyerBank) }}</div>
                      <div>账号：{{ renderText(blk.buyerAccount) }}</div>
                      <div>邮政编码：</div>
                    </td>
                  </tr>
                </tbody>
              </table>
              <div class="cv-valid-bar">
                合同有效期限
                <span class="cv-valid-line">{{ renderText(blk.validFrom) }}</span>
                至
                <span class="cv-valid-line">{{ renderText(blk.validTo) }}</span>
              </div>
            </div>

            <!-- 通用原子与业务组件 -->
            <h3 v-else-if="blk.type === 'heading'" style="margin: 10px 0 4px">{{ renderText(blk.title) }}</h3>
            <p v-else-if="blk.type === 'paragraph'" style="margin: 6px 0; white-space: pre-wrap">{{ renderText(blk.content) }}</p>
            <div v-else-if="blk.type === 'custom_table'" style="margin: 10px 0">
              <div v-if="blk.title" style="margin-bottom: 4px; font-weight: 600">{{ renderText(blk.title) }}</div>
              <table class="cv-table">
                <thead><tr><th v-for="(h, i) in blk.tableHeaders || []" :key="i">{{ renderText(h) }}</th></tr></thead>
                <tbody><tr v-for="(r, ri) in blk.tableCells || []" :key="ri"><td v-for="(c, ci) in r" :key="ci">{{ renderText(c) }}</td></tr></tbody>
              </table>
            </div>
            <div v-else-if="blk.type === 'clause' || blk.type === 'nda_ip' || blk.type === 'dispute'" style="margin: 10px 0">
              <strong>{{ renderText(blk.title) }}</strong>
              <p style="margin: 4px 0 0; text-indent: 2em; white-space: pre-wrap">{{ renderText(blk.content) }}</p>
            </div>
            <div v-else-if="blk.type === 'parties'" class="cv-parties">
              <div class="cv-party-box"><strong>{{ renderText(blk.partyALabel) }}</strong><div>{{ renderText(blk.partyAName) }}</div><div>{{ renderText(blk.partyAContact) }}</div></div>
              <div class="cv-party-box"><strong>{{ renderText(blk.partyBLabel) }}</strong><div>{{ renderText(blk.partyBName) }}</div><div>{{ renderText(blk.partyBContact) }}</div></div>
            </div>
            <div v-else-if="blk.type === 'amount_table' || blk.type === 'attachment_list'" style="margin: 10px 0">
              <strong>{{ renderText(blk.title) }}</strong>
              <div v-if="blk.totalAmount" style="margin: 4px 0">合同总金额：<strong>￥{{ renderText(blk.totalAmount) }}</strong></div>
              <table class="cv-table">
                <tbody><tr v-for="(r, ri) in blk.rows || []" :key="ri"><td>{{ renderText(r.stage) }}</td><td>{{ renderText(r.ratio) }}</td><td>{{ renderText(r.condition) }}</td><td>{{ renderText(r.amount) }}</td></tr></tbody>
              </table>
            </div>
            <div v-else-if="blk.type === 'callout'" style="border-left: 4px solid #d97706; background: #fffbeb; padding: 8px 12px; margin: 10px 0">
              <strong>{{ renderText(blk.title) }}</strong><div>{{ renderText(blk.content) }}</div>
            </div>
            <div v-else-if="blk.type === 'signature'" class="cv-parties" style="margin-top: 28px">
              <div><strong>{{ renderText(blk.partyALabel) }}</strong><div style="margin-top: 28px">签字：_____________</div><div>日期：{{ renderText(blk.signDate) }}</div></div>
              <div><strong>{{ renderText(blk.partyBLabel) }}</strong><div style="margin-top: 28px">签字：_____________</div><div>日期：{{ renderText(blk.signDate) }}</div></div>
            </div>
            <img v-else-if="blk.type === 'hand_sign' && blk.imageDataUrl" :src="blk.imageDataUrl" style="max-height: 110px" />
          </div>
        </template>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PrintIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'

const route = useRoute()
const router = useRouter()
const loading = ref(true)
const tpl = ref<any>(null)
const blocks = ref<any[]>([])
const pageSettings = ref<any>({})
const varsMap = ref<Record<string, string>>({})

function renderText(raw?: string): string {
  if (!raw) return ''
  let out = String(raw)
  for (const [k, v] of Object.entries(varsMap.value)) {
    out = out.split(`{{${k}}}`).join(v || '')
  }
  return out
}

function blkInlineStyle(blk: any) {
  const s = blk.style || {}
  return {
    textAlign: s.textAlign || undefined,
    marginTop: s.marginTop ? `${s.marginTop}px` : undefined,
    marginBottom: s.marginBottom !== undefined ? `${s.marginBottom}px` : undefined
  }
}

function printNow() {
  window.print()
}

onMounted(async () => {
  loading.value = true
  try {
    const params: Record<string, string> = {}
    Object.entries(route.query).forEach(([k, v]) => {
      if (v !== undefined && v !== null) params[k] = String(v)
    })
    const { data } = await request.get<ApiResult<{ template: any; resolvedVariables: Record<string, string> }>>(
      `/doc-studio/contract-templates/${route.params.id}/business-view`,
      { params }
    )
    tpl.value = data.data?.template || null
    varsMap.value = data.data?.resolvedVariables || {}
    if (tpl.value?.blocksJson) blocks.value = JSON.parse(tpl.value.blocksJson)
    if (tpl.value?.pageSettingsJson) pageSettings.value = JSON.parse(tpl.value.pageSettingsJson)
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.cv-shell { min-height: 100vh; background: #e2e8f0; display: flex; flex-direction: column; }
.cv-bar { display: flex; justify-content: space-between; align-items: center; padding: 10px 20px; background: #fff; border-bottom: 1px solid #cbd5e1; }
.cv-bar-left, .cv-bar-right { display: flex; align-items: center; gap: 10px; }
.cv-title { font-size: 15px; color: #0f172a; }
.cv-stage { flex: 1; padding: 24px; display: flex; justify-content: center; }
.cv-paper { width: 794px; min-height: 1120px; background: #fff; box-shadow: 0 10px 30px rgba(15, 23, 42, 0.14); color: #0f172a; }
.cv-trade-meta { display: flex; justify-content: space-between; gap: 20px; margin-bottom: 14px; font-size: 13px; }
.cv-tm-right { min-width: 260px; display: flex; flex-direction: column; gap: 4px; }
.cv-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.cv-table th, .cv-table td { border: 1px solid #0f172a; padding: 6px 8px; text-align: center; }
.cv-trade-sig-table td { text-align: left; vertical-align: top; line-height: 2; padding: 10px 12px; }
.cv-underline-row { display: flex; align-items: baseline; gap: 8px; margin: 7px 0; line-height: 1.9; }
.cv-ul-label { white-space: nowrap; }
.cv-ul-val { flex: 1; border-bottom: 1px solid #0f172a; padding: 0 6px; min-height: 22px; }
.cv-sub-item { padding-left: 1.5em; margin: 4px 0; border-bottom: 1px solid #cbd5e1; padding-bottom: 3px; }
.cv-valid-bar { display: flex; justify-content: flex-end; align-items: baseline; gap: 8px; margin-top: 10px; font-size: 13px; }
.cv-valid-line { display: inline-block; min-width: 140px; text-align: center; border-bottom: 1px solid #0f172a; }
.cv-parties { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
.cv-party-box { border: 1px solid #cbd5e1; padding: 10px; }
@media print {
  .no-print { display: none !important; }
  .cv-shell { background: #fff; }
  .cv-stage { padding: 0; }
  .cv-paper { box-shadow: none; width: 100%; padding: 0 !important; }
}
</style>
