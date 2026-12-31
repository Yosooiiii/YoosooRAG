<template>
  <div class="cv-shell" :class="{ 'is-embed': isEmbed }">
    <header v-if="!isEmbed" class="cv-bar no-print">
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
        <t-button size="small" variant="outline" @click="printNow">
          <template #icon><PrintIcon /></template>
          打印预览
        </t-button>
        <t-button size="small" theme="primary" :loading="exportingPdf" @click="downloadPdfNow">
          直接下载 PDF
        </t-button>
      </div>
    </header>

    <div v-else class="cv-embed-float no-print">
      <t-button size="small" variant="outline" @click="printNow">打印</t-button>
      <t-button size="small" theme="primary" :loading="exportingPdf" @click="downloadPdfNow">下载 PDF</t-button>
    </div>

    <main class="cv-stage">
      <t-loading v-if="loading" text="正在按模板与业务参数实时渲染合同..." />
      <div
        v-else
        ref="cvPaperRef"
        class="cv-paper"
        :style="{
          padding: `${pageSettings.padding || 44}px`,
          fontSize: `${pageSettings.fontSize || 13.5}px`,
          fontFamily: (!pageSettings.fontFamily || pageSettings.fontFamily.includes('SimSun')) ? `'Microsoft YaHei','PingFang SC','Hiragino Sans GB',sans-serif` : pageSettings.fontFamily,
          lineHeight: pageSettings.lineHeight || 1.75
        }"
      >
        <component :is="'style'" v-if="pageSettings.globalCustomCss">{{ pageSettings.globalCustomCss }}</component>
        <template v-for="blk in blocks" :key="blk.id">
          <div
            v-if="evaluateShowWhen(blk.style?.showWhen)"
            class="cv-blk"
            :class="{ 'is-keep': blk.style?.keepTogether !== false, 'is-break-before': Boolean(blk.style?.pageBreakBefore) }"
            :style="blkInlineStyle(blk)"
          >
            <!-- 超细原子 1: 多栏嵌套容器 -->
            <div
              v-if="blk.type === 'row_container'"
              class="cv-row-container"
              :class="{ 'has-outer-border': blk.outerBorder, 'has-inner-divider': blk.innerDivider }"
              :style="{ gridTemplateColumns: blk.colWidths || '1fr 1fr' }"
            >
              <div v-for="(col, cIdx) in blk.nestedCols || []" :key="cIdx" class="cv-row-col">
                <div v-for="(ch, chIdx) in col.items || []" :key="chIdx">
                  <div v-if="ch.kind === 'title'" style="font-weight: 700; margin-bottom: 4px" :style="{ textAlign: ch.align || 'left' }">{{ renderText(ch.text) }}</div>
                  <div v-else-if="ch.kind === 'kv'" class="cv-na-kv">
                    <span>{{ renderText(ch.label) }}</span>
                    <span :class="{ 'cv-na-ul': ch.underline }">{{ renderText(ch.text) }}</span>
                  </div>
                  <div v-else-if="ch.kind === 'text'">{{ renderText(ch.text) }}</div>
                </div>
              </div>
            </div>

            <!-- 超细原子 2: 合并单元格网格表 -->
            <div v-else-if="blk.type === 'rich_grid_table'" style="margin: 10px 0">
              <div v-if="blk.title" style="font-weight: 600; margin-bottom: 4px">{{ renderText(blk.title) }}</div>
              <table class="cv-table">
                <tbody>
                  <tr v-for="(row, rIdx) in blk.gridRows || []" :key="rIdx">
                    <td
                      v-for="(c, cIdx) in row"
                      :key="cIdx"
                      :colspan="c.colspan || 1"
                      :style="{ textAlign: c.align || 'left', fontWeight: c.bold ? 700 : 400, background: c.bg || undefined }"
                    >
                      {{ renderText(c.text) }}
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>

            <!-- 超细原子 3: 行内文字+下划线流 -->
            <div v-else-if="blk.type === 'inline_flow'" style="line-height: 2; margin: 6px 0">
              <template v-for="(seg, sIdx) in blk.segments || []" :key="sIdx">
                <span v-if="seg.kind === 'text'" :style="{ fontWeight: seg.bold ? 700 : 400 }">{{ renderText(seg.text) }}</span>
                <span v-else class="cv-inline-slot" :style="{ minWidth: `${seg.minWidth || 90}px` }">{{ renderText(seg.text) }}</span>
              </template>
            </div>

            <!-- 标题头 -->
            <div v-else-if="blk.type === 'header'" :style="{ textAlign: blk.align || 'center', marginBottom: '16px' }">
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
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { PrintIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { parseCustomCssString, resolveVariableMap, type ContractVariable } from '@/utils/contractEngine'
import { exportPaperToPdf } from '@/utils/pdfExporter'

const route = useRoute()
const router = useRouter()
const isEmbed = computed(() => route.query.embed === '1' || route.query.embed === 'true')
const loading = ref(true)
const exportingPdf = ref(false)
const cvPaperRef = ref<HTMLElement | null>(null)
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

function evaluateShowWhen(expr?: string): boolean {
  if (!expr || !expr.trim()) return true
  const m = expr.trim().match(/^([a-zA-Z0-9_]+)\s*(>=|<=|>|<|==|!=)\s*(.+)$/)
  if (!m) return true
  const [, key, op, rawTarget] = m
  const rawActual = (varsMap.value[key] ?? '').replace(/[,¥￥\s]/g, '')
  const cleanTarget = rawTarget.trim().replace(/^['"]|['"]$/g, '')
  const numA = Number(rawActual)
  const numB = Number(cleanTarget)
  if (!Number.isNaN(numA) && !Number.isNaN(numB)) {
    if (op === '>') return numA > numB
    if (op === '>=') return numA >= numB
    if (op === '<') return numA < numB
    if (op === '<=') return numA <= numB
    if (op === '==') return numA === numB
    if (op === '!=') return numA !== numB
  }
  if (op === '==') return rawActual === cleanTarget
  if (op === '!=') return rawActual !== cleanTarget
  return true
}

function blkInlineStyle(blk: any) {
  const s = blk.style || {}
  return {
    fontFamily: s.fontFamily || undefined,
    textAlign: s.textAlign || undefined,
    color: s.color || undefined,
    backgroundColor: s.backgroundColor && s.backgroundColor !== '#ffffff' ? s.backgroundColor : undefined,
    marginTop: s.marginTop ? `${s.marginTop}px` : undefined,
    marginBottom: s.marginBottom !== undefined ? `${s.marginBottom}px` : undefined,
    ...parseCustomCssString(s.customCss)
  }
}

function printNow() {
  window.print()
}

async function downloadPdfNow() {
  if (!cvPaperRef.value) return
  exportingPdf.value = true
  try {
    await exportPaperToPdf(cvPaperRef.value, {
      filename: tpl.value?.name || `contract-${route.params.id}`,
      orientation: pageSettings.value?.orientation === 'landscape' ? 'landscape' : 'portrait'
    })
  } finally {
    exportingPdf.value = false
  }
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
    const baseVars = data.data?.resolvedVariables || {}
    if (tpl.value?.blocksJson) blocks.value = JSON.parse(tpl.value.blocksJson)
    if (tpl.value?.pageSettingsJson) pageSettings.value = JSON.parse(tpl.value.pageSettingsJson)
    // 支持 FORMULA 公式变量求值
    let varDefs: ContractVariable[] = []
    try {
      if (tpl.value?.variablesJson) varDefs = JSON.parse(tpl.value.variablesJson)
    } catch { /* ignore */ }
    const mergedDefs: ContractVariable[] = varDefs.map((vd) => ({
      ...vd,
      defaultValue: baseVars[vd.key] ?? vd.defaultValue ?? ''
    }))
    for (const [k, v] of Object.entries(baseVars)) {
      if (!mergedDefs.some((d) => d.key === k)) {
        mergedDefs.push({ key: k, label: k, defaultValue: v, sourceType: 'MANUAL' })
      }
    }
    varsMap.value = { ...baseVars, ...resolveVariableMap(mergedDefs) }
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.cv-shell { min-height: 100vh; background: #e2e8f0; display: flex; flex-direction: column; }
.cv-shell.is-embed { background: #ffffff; }
.cv-shell.is-embed .cv-stage { padding: 12px; }
.cv-embed-float { position: fixed; top: 10px; right: 14px; z-index: 50; display: flex; gap: 6px; background: rgba(255, 255, 255, 0.92); padding: 4px 6px; border-radius: 6px; box-shadow: 0 2px 8px rgba(0, 0, 0, 0.12); }
.cv-bar { display: flex; justify-content: space-between; align-items: center; padding: 10px 20px; background: #fff; border-bottom: 1px solid #cbd5e1; }
.cv-bar-left, .cv-bar-right { display: flex; align-items: center; gap: 10px; }
.cv-title { font-size: 15px; color: #000000; }
.cv-stage { flex: 1; padding: 24px; display: flex; justify-content: center; }
.cv-paper { width: 794px; min-height: 1120px; background: #ffffff; box-shadow: 0 10px 30px rgba(0, 0, 0, 0.14); color: #000000; -webkit-font-smoothing: grayscale; text-rendering: optimizeLegibility; }
.cv-paper h1, .cv-paper h2, .cv-paper h3, .cv-paper h4, .cv-paper p, .cv-paper td, .cv-paper th, .cv-paper strong { color: #000000 !important; }
.cv-trade-meta { display: flex; justify-content: space-between; gap: 20px; margin-bottom: 14px; font-size: 13px; color: #000000; }
.cv-tm-right { min-width: 260px; display: flex; flex-direction: column; gap: 4px; }
.cv-table { width: 100%; border-collapse: collapse; font-size: 12.5px; color: #000000; }
.cv-table th, .cv-table td { border: 1px solid #000000; padding: 6px 8px; text-align: center; color: #000000; }
.cv-trade-sig-table td { text-align: left; vertical-align: top; line-height: 2; padding: 10px 12px; color: #000000; }
.cv-underline-row { display: flex; align-items: baseline; gap: 8px; margin: 7px 0; line-height: 1.9; color: #000000; }
.cv-ul-label { white-space: nowrap; color: #000000; }
.cv-ul-val { flex: 1; border-bottom: 1px solid #000000; padding: 0 6px; min-height: 22px; color: #000000; }
.cv-sub-item { padding-left: 1.5em; margin: 4px 0; border-bottom: 1px solid #cbd5e1; padding-bottom: 3px; color: #000000; }
.cv-valid-bar { display: flex; justify-content: flex-end; align-items: baseline; gap: 8px; margin-top: 10px; font-size: 13px; color: #000000; }
.cv-valid-line { display: inline-block; min-width: 140px; text-align: center; border-bottom: 1px solid #000000; color: #000000; }
.cv-parties { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; }
.cv-party-box { border: 1px solid #000000; padding: 10px; }
.cv-row-container { display: grid; margin: 10px 0; color: #000000; }
.cv-row-container.has-outer-border { border: 1px solid #000000; }
.cv-row-col { padding: 8px 10px; line-height: 1.9; }
.cv-row-container.has-inner-divider .cv-row-col + .cv-row-col { border-left: 1px solid #000000; }
.cv-na-kv { display: flex; align-items: baseline; gap: 4px; }
.cv-na-ul { flex: 1; border-bottom: 1px solid #000000; padding: 0 6px; }
.cv-inline-slot { display: inline-block; border-bottom: 1px solid #000000; text-align: center; padding: 0 6px; margin: 0 3px; }
.cv-blk.is-keep { break-inside: avoid; page-break-inside: avoid; }
.cv-blk.is-break-before { break-before: page; page-break-before: always; }
@media print {
  @page { size: A4; margin: 16mm; }
  .no-print { display: none !important; }
  .cv-shell { background: #fff; }
  .cv-stage { padding: 0; }
  .cv-paper { box-shadow: none; width: 100%; padding: 0 !important; min-height: auto; }
  thead { display: table-header-group; }
  tr, table, .cv-blk.is-keep { break-inside: avoid; page-break-inside: avoid; }
  h1, h2, h3 { break-after: avoid; page-break-after: avoid; }
}
</style>
