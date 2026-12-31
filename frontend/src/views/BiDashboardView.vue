<template>
  <div ref="biRootRef" class="bi-shell" :class="{ 'is-fullscreen': isFullscreen }">
    <!-- 背景光晕装饰（浅蓝科技感） -->
    <div class="bi-bg-glow bi-glow-1" />
    <div class="bi-bg-glow bi-glow-2" />

    <!-- 帆软 FineBI 风格浅蓝顶部驾驶舱指挥条 -->
    <header class="bi-header">
      <div class="bi-header-left">
        <div class="bi-logo-badge">BI</div>
        <div>
          <div class="bi-title-row">
            <h1 class="bi-title">企业级智能 BI 经营驾驶舱</h1>
            <span class="bi-live-pill"><i class="bi-live-dot" /> 实时联动 PostgreSQL</span>
          </div>
          <div class="bi-subtitle">帆软 FineBI 浅蓝分析风格 · OA 审批 · 合同中心 · 知识库 · AI 智能问数</div>
        </div>
      </div>

      <div class="bi-header-right">
        <span class="bi-clock mono">{{ liveClock }}</span>
        <t-radio-group v-model="days" variant="default-filled" size="small" @change="loadOverview">
          <t-radio-button :value="7">近7天</t-radio-button>
          <t-radio-button :value="14">近14天</t-radio-button>
          <t-radio-button :value="3650">全部</t-radio-button>
        </t-radio-group>
        <t-switch v-model="autoRefresh" size="small" />
        <span class="bi-auto-label">自动刷新</span>
        <t-button size="small" variant="outline" :loading="loading" @click="loadOverview">刷新</t-button>
        <t-button size="small" variant="outline" :loading="exportingImg" @click="exportDashboardPng">📸 导出汇报图</t-button>
        <t-button size="small" variant="outline" @click="toggleFullscreen">
          {{ isFullscreen ? '退出全屏' : '⛶ 全屏大屏' }}
        </t-button>
        <t-button size="small" theme="primary" class="bi-ai-cta" @click="scrollToAiPanel">
          ✨ AI 智能问数
        </t-button>
      </div>
    </header>

    <!-- 1. 顶部 6 大核心指标 KPI 卡片 -->
    <section class="bi-kpi-grid">
      <div class="bi-kpi-card">
        <div class="bi-kpi-top">
          <span class="bi-kpi-label">OA 审批总单量</span>
          <span class="bi-kpi-icon">📋</span>
        </div>
        <div class="bi-kpi-num tabular-nums">{{ kpis.oaTotal }}</div>
        <div class="bi-kpi-foot">
          <span class="bi-chip">待审批 {{ kpis.oaPending }} 单</span>
          <span class="bi-link-mini" @click="router.push('/approvals')">进入审批 →</span>
        </div>
      </div>

      <div class="bi-kpi-card is-highlight">
        <div class="bi-kpi-top">
          <span class="bi-kpi-label">审批累计标的金额</span>
          <span class="bi-kpi-icon">💰</span>
        </div>
        <div class="bi-kpi-num tabular-nums">¥{{ formatMoney(kpis.oaAmount) }}</div>
        <div class="bi-kpi-foot">
          <span class="bi-chip">全业务线实时汇总</span>
        </div>
      </div>

      <div class="bi-kpi-card">
        <div class="bi-kpi-top">
          <span class="bi-kpi-label">合同模板 & 累计套打</span>
          <span class="bi-kpi-icon">📄</span>
        </div>
        <div class="bi-kpi-num tabular-nums">{{ kpis.contractTplCount }} <small>套</small></div>
        <div class="bi-kpi-foot">
          <span class="bi-chip">套打 {{ kpis.contractUsageTotal }} 次 · 组件 {{ kpis.componentCount }}</span>
          <span class="bi-link-mini" @click="router.push('/contracts')">管理 →</span>
        </div>
      </div>

      <div class="bi-kpi-card">
        <div class="bi-kpi-top">
          <span class="bi-kpi-label">企业知识库资产</span>
          <span class="bi-kpi-icon">📚</span>
        </div>
        <div class="bi-kpi-num tabular-nums">{{ kpis.kbDocCount }} <small>篇</small></div>
        <div class="bi-kpi-foot">
          <span class="bi-chip">知识切片 {{ kpis.kbChunkCount }} 段</span>
          <span class="bi-link-mini" @click="router.push('/knowledge')">查看 →</span>
        </div>
      </div>

      <div class="bi-kpi-card">
        <div class="bi-kpi-top">
          <span class="bi-kpi-label">AI 智能问答次数</span>
          <span class="bi-kpi-icon">🤖</span>
        </div>
        <div class="bi-kpi-num tabular-nums">{{ kpis.aiQueryCount }}</div>
        <div class="bi-kpi-foot">
          <span class="bi-chip">RAG · Copilot</span>
          <span class="bi-link-mini" @click="router.push('/chat')">问答 →</span>
        </div>
      </div>

      <div class="bi-kpi-card">
        <div class="bi-kpi-top">
          <span class="bi-kpi-label">活跃用户 & 登录人次</span>
          <span class="bi-kpi-icon">👥</span>
        </div>
        <div class="bi-kpi-num tabular-nums">{{ kpis.userCount }} <small>人</small></div>
        <div class="bi-kpi-foot">
          <span class="bi-chip">累计登录 {{ kpis.loginCount }} 次</span>
        </div>
      </div>
    </section>

    <!-- 2. 第一排三大核心可视化图表 -->
    <section class="bi-grid-3">
      <div class="bi-card">
        <div class="bi-card-head">
          <div>
            <h3>业务类型金额与单量分布</h3>
            <span>柱状（金额 ¥）+ 折线（单量）双轴联动</span>
          </div>
          <span class="bi-tag-blue">OA 经营</span>
        </div>
        <div ref="bizChartRef" class="bi-chart-box" />
      </div>

      <div class="bi-card">
        <div class="bi-card-head">
          <div>
            <h3>审批流转状态占比</h3>
            <span>全流程状态实时环形分析</span>
          </div>
          <span class="bi-tag-blue">流程健康</span>
        </div>
        <div ref="statusChartRef" class="bi-chart-box" />
      </div>

      <div class="bi-card">
        <div class="bi-card-head">
          <div>
            <h3>企业数字化成熟度五维评估</h3>
            <span>审批 / 合同 / 知识库 / AI / 合规综合评分</span>
          </div>
          <span class="bi-tag-blue">综合指数</span>
        </div>
        <div ref="radarChartRef" class="bi-chart-box" />
      </div>
    </section>

    <!-- 3. 第二排深度分析与实时榜单 -->
    <section class="bi-grid-3">
      <div class="bi-card">
        <div class="bi-card-head">
          <div>
            <h3>合同模板复用热度排行</h3>
            <span>按业务套打与预览引用次数排名</span>
          </div>
          <span class="bi-tag-blue">合同中心</span>
        </div>
        <div ref="contractChartRef" class="bi-chart-box" />
      </div>

      <div class="bi-card">
        <div class="bi-card-head">
          <div>
            <h3>多维业务活跃趋势</h3>
            <span>OA 审批 / AI 问答 / 系统登录日趋势</span>
          </div>
          <span class="bi-tag-blue">活跃趋势</span>
        </div>
        <div ref="trendChartRef" class="bi-chart-box" />
      </div>

      <div class="bi-card">
        <div class="bi-card-head">
          <div>
            <h3>高额审批单据实时动态榜</h3>
            <span>按标的金额 Top 实时追踪</span>
          </div>
          <span class="bi-tag-blue">重点风控</span>
        </div>
        <div class="bi-rank-list">
          <div v-if="topOrders.length === 0" class="bi-empty-mini">暂无审批单据</div>
          <div
            v-for="(o, idx) in topOrders"
            :key="o.id || idx"
            class="bi-rank-row"
            @click="router.push('/approvals')"
          >
            <span class="bi-rank-idx" :class="{ top: idx < 3 }">{{ idx + 1 }}</span>
            <div class="bi-rank-info">
              <div class="bi-rank-title">{{ o.title || o.order_no }}</div>
              <div class="bi-rank-sub">{{ o.order_no }} · {{ o.applicant_name || '员工' }} · {{ o.biz_type }}</div>
              <div class="bi-rank-bar-track">
                <div class="bi-rank-bar-fill" :style="{ width: `${orderBarWidth(o.amount)}%` }" />
              </div>
            </div>
            <div class="bi-rank-right">
              <strong class="tabular-nums">¥{{ formatMoney(o.amount) }}</strong>
              <span class="bi-status-pill" :class="String(o.status || '').toLowerCase()">{{ statusLabel(o.status) }}</span>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- 3.5 第三排：组织部门规模 + 知识库分类南丁格尔玫瑰图 -->
    <section class="bi-grid-2">
      <div class="bi-card">
        <div class="bi-card-head">
          <div>
            <h3>组织部门人员规模分布</h3>
            <span>点击柱体可联动 AI 问数下钻明细</span>
          </div>
          <span class="bi-tag-blue">组织架构</span>
        </div>
        <div ref="deptChartRef" class="bi-chart-box" />
      </div>

      <div class="bi-card">
        <div class="bi-card-head">
          <div>
            <h3>企业知识库分类资产占比</h3>
            <span>南丁格尔玫瑰图 · RAG 制度覆盖分布</span>
          </div>
          <span class="bi-tag-blue">知识资产</span>
        </div>
        <div ref="kbChartRef" class="bi-chart-box" />
      </div>
    </section>

    <!-- 4. 用户通过 AI 智能问数「固定到看板」的自定义图表区 -->
    <section v-if="pinnedCharts.length > 0" class="bi-pinned-section">
      <div class="bi-section-title">
        <span>📌 我的 AI 自定义固定分析卡片 ({{ pinnedCharts.length }})</span>
        <t-button size="small" variant="text" theme="danger" @click="clearPinnedCharts">清空全部</t-button>
      </div>
      <div class="bi-grid-2">
        <div v-for="(pc, idx) in pinnedCharts" :key="pc.id" class="bi-card">
          <div class="bi-card-head">
            <div>
              <h3>{{ pc.title }}</h3>
              <span>{{ pc.insight }}</span>
            </div>
            <t-button size="small" variant="text" theme="danger" @click="removePinnedChart(idx)">移除</t-button>
          </div>
          <div :id="`pinned-chart-${pc.id}`" class="bi-chart-box" />
        </div>
      </div>
    </section>

    <!-- 5. 帆软 FineBI 风格 · AI 智能问数工作区（Text-to-SQL + 自动出图 + 经营洞察） -->
    <section ref="aiPanelRef" class="bi-ai-panel">
      <div class="bi-ai-head">
        <div>
          <h2>✨ AI 智能问数助手（Text-to-SQL 自动分析与可视化出图）</h2>
          <p>用自然语言直接提问企业经营数据，AI 自动生成安全只读 SQL、实时查询 PostgreSQL 并智能推荐最佳图表</p>
        </div>
        <span class="bi-tag-blue">安全只读沙箱</span>
      </div>

      <div class="bi-ai-input-row">
        <t-input
          v-model="aiQuestion"
          size="large"
          placeholder="例如：按业务类型统计 OA 审批总金额并画柱状图 / 查看使用次数最多的合同模板 / 按角色统计用户分布..."
          clearable
          @enter="runAiQuery"
        />
        <t-button size="large" theme="primary" :loading="aiLoading" @click="runAiQuery">
          ✨ 立即分析出图
        </t-button>
      </div>

      <div class="bi-ai-presets">
        <span class="bi-preset-label">快捷问数：</span>
        <button
          v-for="(q, i) in presetQuestions"
          :key="i"
          type="button"
          class="bi-preset-chip"
          @click="askPreset(q)"
        >
          {{ q }}
        </button>
      </div>

      <div v-if="aiHistory.length > 0" class="bi-ai-history">
        <span class="bi-preset-label">最近问数：</span>
        <button v-for="(h, hi) in aiHistory" :key="hi" type="button" class="bi-history-chip" @click="askPreset(h)">
          🕒 {{ h.length > 18 ? h.slice(0, 18) + '…' : h }}
        </button>
      </div>

      <div v-if="aiResult" class="bi-ai-result">
        <div class="bi-ai-insight-bar">
          <div class="bi-ai-insight-text">
            <strong>💡 AI 经营洞察：</strong>{{ aiResult.insight }}
          </div>
          <div class="bi-ai-result-ops">
            <t-radio-group v-model="aiChartMode" variant="default-filled" size="small" @change="renderAiChart">
              <t-radio-button value="bar">柱状图</t-radio-button>
              <t-radio-button value="line">折线图</t-radio-button>
              <t-radio-button value="pie">饼图</t-radio-button>
              <t-radio-button value="table">数据表</t-radio-button>
            </t-radio-group>
            <t-button size="small" variant="outline" @click="exportAiCsv">⬇ 导出 CSV</t-button>
            <t-button v-if="aiChartMode !== 'table'" size="small" theme="primary" variant="outline" @click="pinCurrentAiChart">
              📌 固定到看板
            </t-button>
          </div>
        </div>

        <div v-show="aiChartMode !== 'table'" ref="aiChartRef" class="bi-ai-chart-canvas" />

        <div v-if="aiChartMode === 'table'" class="bi-ai-table-wrap">
          <table class="bi-data-table">
            <thead>
              <tr>
                <th v-for="col in aiResult.columns || []" :key="col">{{ col }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(r, ri) in aiResult.rows || []" :key="ri">
                <td v-for="col in aiResult.columns || []" :key="col">{{ r[col] }}</td>
              </tr>
            </tbody>
          </table>
        </div>

        <div class="bi-sql-footer">
          <span class="bi-sql-badge">{{ aiResult.engine === 'AI_LLM' ? 'AI 大模型生成' : '智能语义引擎' }} · {{ aiResult.rowCount }} 行 · {{ aiResult.costMs }}ms</span>
          <code class="bi-sql-code">{{ aiResult.sql }}</code>
        </div>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import * as echarts from 'echarts'
import html2canvas from 'html2canvas'
import request, { type ApiResult } from '@/api/request'

const router = useRouter()
const biRootRef = ref<HTMLElement | null>(null)
const aiPanelRef = ref<HTMLElement | null>(null)

const bizChartRef = ref<HTMLElement | null>(null)
const statusChartRef = ref<HTMLElement | null>(null)
const radarChartRef = ref<HTMLElement | null>(null)
const contractChartRef = ref<HTMLElement | null>(null)
const trendChartRef = ref<HTMLElement | null>(null)
const deptChartRef = ref<HTMLElement | null>(null)
const kbChartRef = ref<HTMLElement | null>(null)
const aiChartRef = ref<HTMLElement | null>(null)

const loading = ref(false)
const exportingImg = ref(false)
const days = ref(30)
const autoRefresh = ref(false)
const isFullscreen = ref(false)
const liveClock = ref('')

const kpis = reactive({
  oaTotal: 0,
  oaPending: 0,
  oaAmount: 0,
  contractTplCount: 0,
  contractUsageTotal: 0,
  componentCount: 0,
  kbDocCount: 0,
  kbChunkCount: 0,
  aiQueryCount: 0,
  userCount: 0,
  loginCount: 0
})

const overviewData = ref<any>({})
const topOrders = ref<any[]>([])

// AI 智能问数状态
const aiQuestion = ref('')
const aiLoading = ref(false)
const aiResult = ref<any>(null)
const aiChartMode = ref<'bar' | 'line' | 'pie' | 'table'>('bar')
const aiHistory = ref<string[]>([])

const presetQuestions = [
  '按业务类型统计 OA 审批总金额并画柱状图',
  '按审批状态统计单量占比并画饼图',
  '查看使用次数最多的合同模板排行',
  '按部门统计人员规模分布',
  '查看金额最高的审批单据明细',
  '统计知识库各分类下的文档数量'
]

interface PinnedChartItem {
  id: string
  title: string
  insight: string
  chartType: 'bar' | 'line' | 'pie'
  columns: string[]
  rows: Record<string, any>[]
}

const PINNED_STORAGE_KEY = 'yosoo_bi_pinned_charts_v1'
const pinnedCharts = ref<PinnedChartItem[]>([])

const chartInstances: echarts.ECharts[] = []
let aiChartInstance: echarts.ECharts | null = null
const pinnedChartInstances = new Map<string, echarts.ECharts>()
let clockTimer: ReturnType<typeof setInterval> | null = null
let refreshTimer: ReturnType<typeof setInterval> | null = null

const SKY_PALETTE = ['#0ea5e9', '#3b82f6', '#06b6d4', '#38bdf8', '#60a5fa', '#0284c7', '#7dd3fc', '#2563eb']

function formatMoney(v: any): string {
  const n = Number(v || 0)
  if (!Number.isFinite(n)) return '0.00'
  return n.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

function statusLabel(s?: string): string {
  const map: Record<string, string> = {
    APPROVED: '已通过',
    PENDING: '审批中',
    RUNNING: '审批中',
    IN_PROGRESS: '审批中',
    REJECTED: '已驳回',
    RETURNED: '退回修改',
    CANCELLED: '已撤销'
  }
  return s ? map[s.toUpperCase()] || s : '-'
}

function orderBarWidth(amt: any): number {
  const maxAmt = Math.max(1, ...topOrders.value.map((o) => Number(o.amount || 0)))
  return Math.max(8, Math.min(100, Math.round((Number(amt || 0) / maxAmt) * 100)))
}

function getOrInitChart(el: HTMLElement | null): echarts.ECharts | null {
  if (!el) return null
  const existing = echarts.getInstanceByDom(el)
  if (existing) return existing
  const inst = echarts.init(el)
  chartInstances.push(inst)
  return inst
}

function renderAllOverviewCharts() {
  const d = overviewData.value || {}

  // 1. 业务类型金额 + 单量双轴组合图
  const bizChart = getOrInitChart(bizChartRef.value)
  if (bizChart) {
    const list: any[] = d.bizTypeStats || []
    const names = list.length ? list.map((x) => x.name) : ['暂无数据']
    const amounts = list.length ? list.map((x) => Number(x.total_amount || 0)) : [0]
    const counts = list.length ? list.map((x) => Number(x.cnt || 0)) : [0]
    bizChart.setOption({
      tooltip: { trigger: 'axis', backgroundColor: 'rgba(255,255,255,0.96)', borderColor: '#bae6fd', textStyle: { color: '#0c4a6e' } },
      legend: { top: 2, left: 'center', textStyle: { color: '#475569', fontSize: 11 } },
      grid: { left: 52, right: 44, top: 44, bottom: 24 },
      xAxis: { type: 'category', data: names, axisLine: { lineStyle: { color: '#bae6fd' } }, axisLabel: { color: '#334155', fontSize: 11 } },
      yAxis: [
        { type: 'value', name: '金额(¥)', nameTextStyle: { color: '#64748b', fontSize: 10 }, splitLine: { lineStyle: { color: '#e0f2fe', type: 'dashed' } }, axisLabel: { color: '#64748b', fontSize: 10 } },
        { type: 'value', name: '单量', nameTextStyle: { color: '#64748b', fontSize: 10 }, splitLine: { show: false }, axisLabel: { color: '#64748b', fontSize: 10 } }
      ],
      series: [
        {
          name: '审批金额',
          type: 'bar',
          barMaxWidth: 28,
          data: amounts,
          itemStyle: {
            borderRadius: [6, 6, 0, 0],
            color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
              { offset: 0, color: '#0ea5e9' },
              { offset: 1, color: '#bae6fd' }
            ])
          }
        },
        {
          name: '审批单量',
          type: 'line',
          yAxisIndex: 1,
          smooth: true,
          symbolSize: 7,
          data: counts,
          lineStyle: { color: '#2563eb', width: 2.5 },
          itemStyle: { color: '#2563eb' }
        }
      ]
    })
    bizChart.off('click')
    bizChart.on('click', (params: any) => {
      if (params?.name && params.name !== '暂无数据') {
        scrollToAiPanel()
        askPreset(`查看 ${params.name} 相关的 OA 审批明细`)
      }
    })
  }

  // 2. 审批状态环形图（居中总数 + 底部图例防标签截断）
  const statusChart = getOrInitChart(statusChartRef.value)
  if (statusChart) {
    const list: any[] = d.statusStats || []
    const pieData = list.length
      ? list.map((x) => ({ name: statusLabel(x.name), value: Number(x.value || 0) }))
      : [{ name: '暂无单据', value: 1 }]
    const totalCnt = list.reduce((s, x) => s + Number(x.value || 0), 0)
    statusChart.setOption({
      color: SKY_PALETTE,
      tooltip: { trigger: 'item', formatter: '{b}: {c} 单 ({d}%)', backgroundColor: 'rgba(255,255,255,0.96)', borderColor: '#bae6fd', textStyle: { color: '#0c4a6e' } },
      legend: { bottom: 2, textStyle: { color: '#475569', fontSize: 11 } },
      title: {
        text: `${totalCnt}`,
        subtext: '总单量',
        left: 'center',
        top: '36%',
        textStyle: { fontSize: 22, fontWeight: 800, color: '#0c4a6e' },
        subtextStyle: { fontSize: 11, color: '#64748b' }
      },
      series: [
        {
          type: 'pie',
          radius: ['46%', '68%'],
          center: ['50%', '44%'],
          itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
          label: { show: true, position: 'outside', formatter: '{d}%', color: '#0369a1', fontSize: 11, fontWeight: 600 },
          labelLine: { length: 8, length2: 6 },
          data: pieData
        }
      ]
    })
  }

  // 3. 企业数字化五维雷达图
  const radarChart = getOrInitChart(radarChartRef.value)
  if (radarChart) {
    const metrics: any[] = d.radarMetrics || []
    radarChart.setOption({
      tooltip: { backgroundColor: 'rgba(255,255,255,0.96)', borderColor: '#bae6fd', textStyle: { color: '#0c4a6e' } },
      radar: {
        radius: '64%',
        center: ['50%', '52%'],
        indicator: metrics.map((m) => ({ name: m.name, max: 100 })),
        axisName: { color: '#1e3a8a', fontSize: 11, fontWeight: 600 },
        splitArea: { areaStyle: { color: ['#ffffff', '#f0f9ff', '#e0f2fe', '#f0f9ff'] } },
        splitLine: { lineStyle: { color: '#bae6fd' } },
        axisLine: { lineStyle: { color: '#bae6fd' } }
      },
      series: [
        {
          type: 'radar',
          data: [
            {
              value: metrics.map((m) => Number(m.value || 0)),
              name: '数字化能力评分',
              areaStyle: { color: 'rgba(14, 165, 233, 0.24)' },
              lineStyle: { color: '#0284c7', width: 2.2 },
              itemStyle: { color: '#0284c7' }
            }
          ]
        }
      ]
    })
  }

  // 4. 合同模板套打热度横向柱状图
  const contractChart = getOrInitChart(contractChartRef.value)
  if (contractChart) {
    const list: any[] = (d.contractRank || []).slice(0, 6).reverse()
    contractChart.setOption({
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, backgroundColor: 'rgba(255,255,255,0.96)', borderColor: '#bae6fd' },
      grid: { left: 112, right: 28, top: 12, bottom: 20 },
      xAxis: { type: 'value', splitLine: { lineStyle: { color: '#e0f2fe', type: 'dashed' } }, axisLabel: { color: '#64748b', fontSize: 10 } },
      yAxis: {
        type: 'category',
        data: list.map((x) => (String(x.name || '').length > 9 ? String(x.name).slice(0, 9) + '…' : x.name)),
        axisLine: { lineStyle: { color: '#bae6fd' } },
        axisLabel: { color: '#1e293b', fontSize: 11 }
      },
      series: [
        {
          name: '使用次数',
          type: 'bar',
          barMaxWidth: 16,
          data: list.map((x) => Number(x.usage_count || 0)),
          label: { show: true, position: 'right', color: '#0284c7', fontSize: 11, fontWeight: 600 },
          itemStyle: {
            borderRadius: [0, 8, 8, 0],
            color: new echarts.graphic.LinearGradient(0, 0, 1, 0, [
              { offset: 0, color: '#7dd3fc' },
              { offset: 1, color: '#0284c7' }
            ])
          }
        }
      ]
    })
  }

  // 5. 多维业务活跃趋势平滑面积图
  const trendChart = getOrInitChart(trendChartRef.value)
  if (trendChart) {
    const list: any[] = d.dailyTrend || []
    trendChart.setOption({
      tooltip: { trigger: 'axis', backgroundColor: 'rgba(255,255,255,0.96)', borderColor: '#bae6fd' },
      legend: { top: 0, right: 6, textStyle: { color: '#475569', fontSize: 11 } },
      grid: { left: 36, right: 16, top: 30, bottom: 24 },
      xAxis: { type: 'category', boundaryGap: false, data: list.map((x) => x.date), axisLine: { lineStyle: { color: '#bae6fd' } }, axisLabel: { color: '#475569', fontSize: 10.5 } },
      yAxis: { type: 'value', splitLine: { lineStyle: { color: '#e0f2fe', type: 'dashed' } }, axisLabel: { color: '#64748b', fontSize: 10 } },
      series: [
        {
          name: '登录活跃',
          type: 'line',
          smooth: true,
          data: list.map((x) => Number(x.loginCount || 0)),
          lineStyle: { color: '#0ea5e9', width: 2.2 },
          itemStyle: { color: '#0ea5e9' },
          areaStyle: { color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [{ offset: 0, color: 'rgba(14,165,233,0.32)' }, { offset: 1, color: 'rgba(14,165,233,0.02)' }]) }
        },
        {
          name: 'AI 问答',
          type: 'line',
          smooth: true,
          data: list.map((x) => Number(x.aiCount || 0)),
          lineStyle: { color: '#2563eb', width: 2.2 },
          itemStyle: { color: '#2563eb' },
          areaStyle: { color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [{ offset: 0, color: 'rgba(37,99,235,0.24)' }, { offset: 1, color: 'rgba(37,99,235,0.02)' }]) }
        },
        {
          name: 'OA 审批',
          type: 'line',
          smooth: true,
          data: list.map((x) => Number(x.oaCount || 0)),
          lineStyle: { color: '#06b6d4', width: 2.2 },
          itemStyle: { color: '#06b6d4' }
        }
      ]
    })
  }

  // 6. 组织部门人员规模渐变柱状图
  const deptChart = getOrInitChart(deptChartRef.value)
  if (deptChart) {
    const list: any[] = d.deptStats || []
    deptChart.setOption({
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, backgroundColor: 'rgba(255,255,255,0.96)', borderColor: '#bae6fd' },
      grid: { left: 42, right: 20, top: 24, bottom: 28 },
      xAxis: { type: 'category', data: list.map((x) => x.name), axisLine: { lineStyle: { color: '#bae6fd' } }, axisLabel: { color: '#1e293b', fontSize: 11 } },
      yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#e0f2fe', type: 'dashed' } }, axisLabel: { color: '#64748b', fontSize: 10.5 } },
      series: [{
        name: '成员数',
        type: 'bar',
        barMaxWidth: 34,
        data: list.map((x) => Number(x.user_count || 0)),
        label: { show: true, position: 'top', color: '#0284c7', fontWeight: 700, fontSize: 11 },
        itemStyle: {
          borderRadius: [6, 6, 0, 0],
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [{ offset: 0, color: '#0284c7' }, { offset: 1, color: '#93c5fd' }])
        }
      }]
    })
    deptChart.off('click')
    deptChart.on('click', () => {
      scrollToAiPanel()
      askPreset('按部门统计人员规模分布')
    })
  }

  // 7. 企业知识库分类南丁格尔玫瑰图
  const kbChart = getOrInitChart(kbChartRef.value)
  if (kbChart) {
    const list: any[] = d.kbCategoryStats || []
    const roseData = list.length ? list.map((x) => ({ name: x.name, value: Number(x.value || 0) })) : [{ name: '通用制度', value: 1 }]
    kbChart.setOption({
      color: SKY_PALETTE,
      tooltip: { trigger: 'item', formatter: '{b}: {c} 篇 ({d}%)', backgroundColor: 'rgba(255,255,255,0.96)', borderColor: '#bae6fd' },
      legend: { bottom: 2, textStyle: { color: '#475569', fontSize: 11 } },
      series: [{
        type: 'pie',
        roseType: 'area',
        radius: ['22%', '68%'],
        center: ['50%', '44%'],
        itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
        label: { show: true, formatter: '{b} ({c})', color: '#0c4a6e', fontSize: 11 },
        data: roseData
      }]
    })
  }
}

function buildDynamicChartOption(mode: 'bar' | 'line' | 'pie', columns: string[], rows: Record<string, any>[]) {
  const labelCol = columns[0] || 'label'
  const valueCol = columns[1] || columns[0] || 'value'
  const labels = rows.map((r) => String(r[labelCol] ?? ''))
  const values = rows.map((r) => Number(r[valueCol] ?? 0) || 0)

  if (mode === 'pie') {
    return {
      color: SKY_PALETTE,
      tooltip: { trigger: 'item', formatter: '{b}: {c} ({d}%)' },
      legend: { bottom: 0, textStyle: { color: '#334155', fontSize: 11 } },
      series: [{
        type: 'pie',
        radius: ['40%', '70%'],
        center: ['50%', '45%'],
        itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
        data: labels.map((name, i) => ({ name, value: values[i] }))
      }]
    }
  }
  return {
    tooltip: { trigger: 'axis', backgroundColor: 'rgba(255,255,255,0.96)', borderColor: '#bae6fd' },
    grid: { left: 54, right: 24, top: 24, bottom: 32 },
    xAxis: { type: 'category', data: labels, axisLine: { lineStyle: { color: '#bae6fd' } }, axisLabel: { color: '#1e293b', fontSize: 11 } },
    yAxis: { type: 'value', splitLine: { lineStyle: { color: '#e0f2fe', type: 'dashed' } }, axisLabel: { color: '#64748b', fontSize: 10.5 } },
    series: [{
      name: valueCol,
      type: mode,
      smooth: true,
      barMaxWidth: 36,
      data: values,
      label: { show: true, position: 'top', color: '#0284c7', fontSize: 11 },
      lineStyle: { color: '#0284c7', width: 2.6 },
      areaStyle: mode === 'line' ? { color: 'rgba(14,165,233,0.18)' } : undefined,
      itemStyle: {
        borderRadius: mode === 'bar' ? [6, 6, 0, 0] : 0,
        color: mode === 'bar'
          ? new echarts.graphic.LinearGradient(0, 0, 0, 1, [{ offset: 0, color: '#0284c7' }, { offset: 1, color: '#7dd3fc' }])
          : '#0284c7'
      }
    }]
  }
}

async function renderAiChart() {
  if (!aiResult.value || aiChartMode.value === 'table') return
  await nextTick()
  if (!aiChartRef.value) return
  if (!aiChartInstance) {
    aiChartInstance = echarts.init(aiChartRef.value)
  }
  aiChartInstance.clear()
  aiChartInstance.setOption(
    buildDynamicChartOption(aiChartMode.value, aiResult.value.columns || [], aiResult.value.rows || [])
  )
  aiChartInstance.resize()
}

async function renderPinnedCharts() {
  await nextTick()
  for (const pc of pinnedCharts.value) {
    const el = document.getElementById(`pinned-chart-${pc.id}`)
    if (!el) continue
    let inst = pinnedChartInstances.get(pc.id)
    if (!inst) {
      inst = echarts.init(el)
      pinnedChartInstances.set(pc.id, inst)
    }
    inst.setOption(buildDynamicChartOption(pc.chartType, pc.columns, pc.rows))
    inst.resize()
  }
}

async function loadOverview() {
  loading.value = true
  try {
    const { data } = await request.get<ApiResult<any>>('/bi/overview', { params: { days: days.value } })
    const d = data.data || {}
    overviewData.value = d
    Object.assign(kpis, d.kpis || {})
    topOrders.value = d.topOrders || []
    await nextTick()
    renderAllOverviewCharts()
  } finally {
    loading.value = false
  }
}

async function runAiQuery() {
  if (!aiQuestion.value.trim()) {
    MessagePlugin.warning('请先输入您想分析的业务数据问题')
    return
  }
  aiLoading.value = true
  try {
    const q = aiQuestion.value.trim()
    const { data } = await request.post<ApiResult<any>>('/bi/ai-query', { question: q })
    aiResult.value = data.data
    if (!aiHistory.value.includes(q)) {
      aiHistory.value.unshift(q)
      if (aiHistory.value.length > 6) aiHistory.value.pop()
    }
    const rec = String(data.data?.chartType || 'bar')
    aiChartMode.value = (['bar', 'line', 'pie', 'table'].includes(rec) ? rec : 'bar') as any
    await renderAiChart()
  } finally {
    aiLoading.value = false
  }
}

function exportAiCsv() {
  if (!aiResult.value?.rows?.length) return
  const cols: string[] = aiResult.value.columns || []
  const escapeCsv = (v: any) => `"${String(v ?? '').replace(/"/g, '""')}"`
  const lines = [
    cols.map(escapeCsv).join(','),
    ...aiResult.value.rows.map((r: any) => cols.map((c) => escapeCsv(r[c])).join(','))
  ]
  const blob = new Blob(['\uFEFF' + lines.join('\n')], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `${(aiResult.value.title || 'bi-query').replace(/[\\/:*?"<>|]/g, '_')}.csv`
  a.click()
  URL.revokeObjectURL(url)
  MessagePlugin.success('已导出 CSV 数据明细表')
}

async function exportDashboardPng() {
  if (!biRootRef.value) return
  exportingImg.value = true
  try {
    const canvas = await html2canvas(biRootRef.value, { scale: 1.5, useCORS: true, backgroundColor: '#eef6ff' })
    const url = canvas.toDataURL('image/png')
    const a = document.createElement('a')
    a.href = url
    a.download = `YoosooRAG-BI驾驶舱-${new Date().toISOString().slice(0, 10)}.png`
    a.click()
    MessagePlugin.success('已导出高清 BI 经营驾驶舱汇报图 (.png)')
  } finally {
    exportingImg.value = false
  }
}

function askPreset(q: string) {
  aiQuestion.value = q
  runAiQuery()
}

function pinCurrentAiChart() {
  if (!aiResult.value || aiChartMode.value === 'table') return
  const item: PinnedChartItem = {
    id: `pin_${Date.now()}`,
    title: aiResult.value.title || aiQuestion.value,
    insight: aiResult.value.insight || '',
    chartType: aiChartMode.value,
    columns: aiResult.value.columns || [],
    rows: aiResult.value.rows || []
  }
  pinnedCharts.value.unshift(item)
  localStorage.setItem(PINNED_STORAGE_KEY, JSON.stringify(pinnedCharts.value))
  renderPinnedCharts()
  MessagePlugin.success('已将该 AI 分析图表固定到 BI 看板！')
}

function removePinnedChart(idx: number) {
  const [removed] = pinnedCharts.value.splice(idx, 1)
  if (removed) {
    pinnedChartInstances.get(removed.id)?.dispose()
    pinnedChartInstances.delete(removed.id)
  }
  localStorage.setItem(PINNED_STORAGE_KEY, JSON.stringify(pinnedCharts.value))
}

function clearPinnedCharts() {
  pinnedChartInstances.forEach((inst) => inst.dispose())
  pinnedChartInstances.clear()
  pinnedCharts.value = []
  localStorage.removeItem(PINNED_STORAGE_KEY)
}

function scrollToAiPanel() {
  aiPanelRef.value?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

function toggleFullscreen() {
  if (!document.fullscreenElement && biRootRef.value) {
    biRootRef.value.requestFullscreen?.().catch(() => {})
    isFullscreen.value = true
  } else if (document.fullscreenElement) {
    document.exitFullscreen?.().catch(() => {})
    isFullscreen.value = false
  }
  setTimeout(handleResize, 220)
}

function handleResize() {
  chartInstances.forEach((c) => c.resize())
  aiChartInstance?.resize()
  pinnedChartInstances.forEach((c) => c.resize())
}

function updateClock() {
  const now = new Date()
  liveClock.value = now.toLocaleString('zh-CN', { hour12: false })
}

onMounted(() => {
  updateClock()
  clockTimer = setInterval(updateClock, 1000)
  refreshTimer = setInterval(() => {
    if (autoRefresh.value) loadOverview()
  }, 30000)
  window.addEventListener('resize', handleResize)
  try {
    const saved = localStorage.getItem(PINNED_STORAGE_KEY)
    if (saved) pinnedCharts.value = JSON.parse(saved)
  } catch { /* ignore */ }
  loadOverview().then(() => renderPinnedCharts())
})

onBeforeUnmount(() => {
  if (clockTimer) clearInterval(clockTimer)
  if (refreshTimer) clearInterval(refreshTimer)
  window.removeEventListener('resize', handleResize)
  chartInstances.forEach((c) => c.dispose())
  aiChartInstance?.dispose()
  pinnedChartInstances.forEach((c) => c.dispose())
})
</script>

<style scoped>
.bi-shell {
  position: relative;
  min-height: 100%;
  padding: 16px 18px 28px;
  background: linear-gradient(135deg, #eaf5ff 0%, #f5faff 48%, #e4f2ff 100%);
  background-image:
    radial-gradient(circle at 12% 8%, rgba(56, 189, 248, 0.16), transparent 36%),
    radial-gradient(circle at 88% 12%, rgba(59, 130, 246, 0.14), transparent 34%),
    linear-gradient(rgba(14, 165, 233, 0.04) 1px, transparent 1px),
    linear-gradient(90deg, rgba(14, 165, 233, 0.04) 1px, transparent 1px);
  background-size: 100% 100%, 100% 100%, 28px 28px, 28px 28px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  overflow-x: hidden;
  border-radius: 10px;
}
.bi-shell.is-fullscreen { overflow-y: auto; border-radius: 0; }
.bi-bg-glow { position: absolute; border-radius: 50%; filter: blur(60px); pointer-events: none; z-index: 0; }
.bi-glow-1 { width: 320px; height: 320px; top: -100px; left: -60px; background: rgba(56, 189, 248, 0.18); }
.bi-glow-2 { width: 360px; height: 360px; top: 120px; right: -100px; background: rgba(37, 99, 235, 0.12); }

.bi-header, .bi-kpi-grid, .bi-grid-3, .bi-grid-2, .bi-pinned-section, .bi-ai-panel { position: relative; z-index: 1; }

.bi-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  padding: 14px 18px;
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.94), rgba(224, 242, 254, 0.88));
  backdrop-filter: blur(12px);
  border: 1px solid #bae6fd;
  border-radius: 12px;
  box-shadow: 0 8px 24px rgba(14, 116, 224, 0.08);
}
.bi-header-left { display: flex; align-items: center; gap: 12px; }
.bi-logo-badge {
  width: 42px; height: 42px; border-radius: 11px;
  background: linear-gradient(135deg, #0ea5e9, #2563eb);
  color: #fff; font-weight: 800; font-size: 16px;
  display: flex; align-items: center; justify-content: center;
  box-shadow: 0 6px 14px rgba(14, 165, 233, 0.32);
}
.bi-title-row { display: flex; align-items: center; gap: 10px; }
.bi-title { margin: 0; font-size: 18px; font-weight: 800; color: #0c4a6e; letter-spacing: 0.4px; }
.bi-subtitle { font-size: 12px; color: #475569; margin-top: 2px; }
.bi-live-pill {
  display: inline-flex; align-items: center; gap: 6px;
  font-size: 11px; font-weight: 600; color: #0369a1;
  background: #e0f2fe; border: 1px solid #7dd3fc;
  padding: 2px 9px; border-radius: 999px;
}
.bi-live-dot {
  width: 7px; height: 7px; border-radius: 50%; background: #0ea5e9;
  box-shadow: 0 0 0 3px rgba(14, 165, 233, 0.25);
}
.bi-header-right { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.bi-clock { font-size: 12px; color: #0369a1; background: rgba(255, 255, 255, 0.85); padding: 4px 10px; border-radius: 6px; border: 1px solid #bae6fd; }
.bi-auto-label { font-size: 12px; color: #475569; }
.bi-ai-cta { background: linear-gradient(90deg, #0284c7, #2563eb) !important; border: none !important; }

.bi-kpi-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 12px; }
.bi-kpi-card {
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(10px);
  border: 1px solid #cfe7ff;
  border-top: 3px solid #38bdf8;
  border-radius: 12px;
  padding: 13px 14px;
  box-shadow: 0 6px 18px rgba(14, 116, 224, 0.06);
  display: flex; flex-direction: column; gap: 6px;
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}
.bi-kpi-card:hover { transform: translateY(-2px); box-shadow: 0 10px 26px rgba(14, 116, 224, 0.12); }
.bi-kpi-card.is-highlight {
  background: linear-gradient(135deg, #0ea5e9 0%, #2563eb 100%);
  border-color: #0284c7; border-top-color: #7dd3fc; color: #fff;
}
.bi-kpi-card.is-highlight .bi-kpi-label,
.bi-kpi-card.is-highlight .bi-kpi-num { color: #ffffff; }
.bi-kpi-card.is-highlight .bi-chip { background: rgba(255, 255, 255, 0.2); color: #fff; }
.bi-kpi-top { display: flex; justify-content: space-between; align-items: center; }
.bi-kpi-label { font-size: 12px; color: #475569; font-weight: 600; }
.bi-kpi-icon { font-size: 16px; }
.bi-kpi-num { font-size: 24px; font-weight: 800; color: #0c4a6e; line-height: 1.15; }
.bi-kpi-num small { font-size: 12px; font-weight: 600; opacity: 0.78; }
.bi-kpi-foot { display: flex; justify-content: space-between; align-items: center; gap: 6px; margin-top: 2px; font-size: 11px; white-space: nowrap; }
.bi-chip { background: #e0f2fe; color: #0369a1; padding: 2px 7px; border-radius: 999px; font-weight: 500; overflow: hidden; text-overflow: ellipsis; }
.bi-link-mini { color: #0284c7; cursor: pointer; font-weight: 600; flex-shrink: 0; }
.bi-link-mini:hover { text-decoration: underline; }

.bi-grid-3 { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
.bi-grid-2 { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.bi-card {
  background: rgba(255, 255, 255, 0.93);
  backdrop-filter: blur(10px);
  border: 1px solid #cfe7ff;
  border-radius: 12px;
  padding: 14px 16px;
  box-shadow: 0 8px 24px rgba(14, 116, 224, 0.06);
  display: flex; flex-direction: column;
}
.bi-card-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 8px; margin-bottom: 10px; }
.bi-card-head h3 { margin: 0; font-size: 14.5px; font-weight: 700; color: #0c4a6e; }
.bi-card-head span { font-size: 11.5px; color: #64748b; }
.bi-tag-blue {
  font-size: 11px; font-weight: 600; color: #0284c7;
  background: #e0f2fe; border: 1px solid #bae6fd;
  padding: 2px 8px; border-radius: 6px; white-space: nowrap;
}
.bi-chart-box { width: 100%; height: 248px; }

.bi-rank-list { display: flex; flex-direction: column; gap: 9px; max-height: 248px; overflow-y: auto; padding-right: 2px; }
.bi-rank-row {
  display: flex; align-items: center; gap: 10px; padding: 7px 9px;
  border-radius: 8px; background: #f8fbff; border: 1px solid #e0f2fe; cursor: pointer;
  transition: background 0.15s;
}
.bi-rank-row:hover { background: #e0f2fe; }
.bi-rank-idx {
  width: 22px; height: 22px; border-radius: 6px; background: #e2e8f0; color: #475569;
  font-size: 11px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex-shrink: 0;
}
.bi-rank-idx.top { background: linear-gradient(135deg, #0ea5e9, #2563eb); color: #fff; }
.bi-rank-info { flex: 1; min-width: 0; }
.bi-rank-title { font-size: 12.5px; font-weight: 600; color: #0c4a6e; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.bi-rank-sub { font-size: 11px; color: #64748b; margin-top: 1px; }
.bi-rank-bar-track { height: 4px; background: #e0f2fe; border-radius: 999px; margin-top: 5px; overflow: hidden; }
.bi-rank-bar-fill { height: 100%; background: linear-gradient(90deg, #38bdf8, #0284c7); border-radius: 999px; }
.bi-rank-right { display: flex; flex-direction: column; align-items: flex-end; gap: 3px; flex-shrink: 0; }
.bi-rank-right strong { font-size: 12.5px; color: #0369a1; }
.bi-status-pill { font-size: 10.5px; padding: 1px 6px; border-radius: 999px; background: #e0f2fe; color: #0369a1; }
.bi-status-pill.approved { background: #dbeafe; color: #1d4ed8; }
.bi-status-pill.rejected { background: #fee2e2; color: #dc2626; }
.bi-empty-mini { text-align: center; color: #94a3b8; padding: 48px 0; font-size: 12.5px; }

.bi-section-title { display: flex; justify-content: space-between; align-items: center; font-size: 14px; font-weight: 700; color: #0c4a6e; margin-bottom: 10px; }

.bi-ai-panel {
  background: linear-gradient(135deg, rgba(255, 255, 255, 0.96), rgba(224, 242, 254, 0.85));
  border: 1.5px solid #7dd3fc;
  border-radius: 14px;
  padding: 18px 20px;
  box-shadow: 0 12px 32px rgba(14, 165, 233, 0.12);
}
.bi-ai-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; margin-bottom: 12px; }
.bi-ai-head h2 { margin: 0; font-size: 16px; font-weight: 800; color: #0c4a6e; }
.bi-ai-head p { margin: 4px 0 0; font-size: 12.5px; color: #475569; }
.bi-ai-input-row { display: flex; gap: 10px; align-items: center; }
.bi-ai-presets { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 10px; }
.bi-preset-label { font-size: 12px; font-weight: 600; color: #0369a1; }
.bi-preset-chip {
  border: 1px solid #bae6fd; background: rgba(255, 255, 255, 0.9); color: #0369a1;
  border-radius: 999px; padding: 4px 12px; font-size: 12px; cursor: pointer; transition: all 0.15s;
}
.bi-preset-chip:hover { background: #0284c7; color: #fff; border-color: #0284c7; }
.bi-ai-history { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-top: 8px; }
.bi-history-chip { border: 1px dashed #93c5fd; background: #f8fbff; color: #1e40af; border-radius: 6px; padding: 2px 9px; font-size: 11.5px; cursor: pointer; }
.bi-history-chip:hover { background: #dbeafe; }

.bi-ai-result {
  margin-top: 14px; background: #ffffff; border: 1px solid #bae6fd;
  border-radius: 10px; padding: 14px 16px;
}
.bi-ai-insight-bar { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px; margin-bottom: 12px; }
.bi-ai-insight-text { font-size: 13px; color: #0c4a6e; background: #f0f9ff; border-left: 3px solid #0ea5e9; padding: 7px 12px; border-radius: 6px; flex: 1; }
.bi-ai-result-ops { display: flex; align-items: center; gap: 8px; }
.bi-ai-chart-canvas { width: 100%; height: 280px; }
.bi-ai-table-wrap { max-height: 280px; overflow: auto; }
.bi-data-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.bi-data-table th { background: #f0f9ff; color: #0c4a6e; font-weight: 700; text-align: left; padding: 8px 10px; border: 1px solid #bae6fd; }
.bi-data-table td { padding: 7px 10px; border: 1px solid #e0f2fe; color: #1e293b; }
.bi-sql-footer {
  display: flex; align-items: center; gap: 10px; margin-top: 10px; padding-top: 8px;
  border-top: 1px dashed #bae6fd; flex-wrap: wrap;
}
.bi-sql-badge { font-size: 11px; font-weight: 600; color: #0369a1; background: #e0f2fe; padding: 2px 8px; border-radius: 4px; }
.bi-sql-code { font-size: 11.5px; color: #334155; background: #f8fafc; padding: 3px 8px; border-radius: 4px; word-break: break-all; flex: 1; }

@media (max-width: 1280px) {
  .bi-kpi-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .bi-grid-3 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 860px) {
  .bi-kpi-grid, .bi-grid-3, .bi-grid-2 { grid-template-columns: 1fr; }
}
</style>
