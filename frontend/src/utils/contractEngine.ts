/**
 * YoosooRAG 合同与原子组件统一引擎 (Single Source of Truth)
 * 集中管理：
 * 1. 全部原子/贸易/业务块类型定义与工厂函数
 * 2. 变量四态 + FORMULA 公式表达式求值引擎（支持四则运算与 RMB_UPPER）
 * 3. 条件显隐求值器 (showWhen)
 * 4. 防跨页截断打印 HTML 生成器 (break-inside: avoid + thead 跨页重复表头)
 */

export interface TableRow {
  stage: string
  ratio: string
  condition: string
  amount: string
}

export interface NestedAtomItem {
  kind: 'title' | 'kv' | 'text' | 'line'
  label?: string
  text?: string
  align?: 'left' | 'center' | 'right'
  underline?: boolean
}

export interface GridCell {
  text: string
  colspan?: number
  align?: 'left' | 'center' | 'right'
  bold?: boolean
  bg?: string
}

export interface InlineSegment {
  kind: 'text' | 'slot'
  text: string
  bold?: boolean
  minWidth?: number
}

export interface BlockStyle {
  fontFamily?: string
  fontSize?: number
  textAlign?: string
  borderMode?: string
  color?: string
  backgroundColor?: string
  marginTop?: number
  marginBottom?: number
  padding?: number
  showWhen?: string
  keepTogether?: boolean
  pageBreakBefore?: boolean
  customCss?: string
}

export type BlockType =
  | 'row_container' | 'rich_grid_table' | 'inline_flow'
  | 'heading' | 'paragraph' | 'kv_grid' | 'multi_col' | 'custom_table' | 'checkbox_group' | 'hand_sign' | 'qrcode' | 'toc' | 'spacer' | 'page_break'
  | 'trade_meta' | 'trade_table' | 'underline_field' | 'nested_clause' | 'trade_signature'
  | 'header' | 'parties' | 'clause' | 'amount_table' | 'nda_ip' | 'dispute' | 'attachment_list' | 'callout' | 'divider' | 'signature'

export interface ContractBlock {
  id: string
  type: BlockType
  locked?: boolean
  title?: string
  subtitle?: string
  level?: 'h1' | 'h2' | 'h3'
  align?: 'left' | 'center'
  indent?: boolean
  bold?: boolean
  italic?: boolean
  columns?: number
  colWidths?: string
  outerBorder?: boolean
  innerDivider?: boolean
  nestedCols?: { items: NestedAtomItem[] }[]
  gridRows?: GridCell[][]
  segments?: InlineSegment[]
  kvItems?: { label: string; value: string }[]
  colBoxes?: { title: string; content: string }[]
  tableHeaders?: string[]
  tableCells?: string[][]
  checkOptions?: { label: string; checked: boolean }[]
  imageDataUrl?: string
  spacerHeight?: number
  contractNo?: string
  signCity?: string
  subItems?: string[]
  sellerName?: string
  sellerAddress?: string
  sellerBank?: string
  sellerAccount?: string
  buyerName?: string
  buyerAddress?: string
  buyerBank?: string
  buyerAccount?: string
  validFrom?: string
  validTo?: string
  partyALabel?: string
  partyAName?: string
  partyAContact?: string
  partyBLabel?: string
  partyBName?: string
  partyBContact?: string
  content?: string
  totalAmount?: string
  rows?: TableRow[]
  signDate?: string
  style?: BlockStyle
}

export interface ContractDataSet {
  id: string
  name: string
  type: 'API' | 'SQL'
  method?: 'GET' | 'POST'
  url?: string
  headersJson?: string
  bodyJson?: string
  sql?: string
  lastCostMs?: number
  lastFieldCount?: number
  lastError?: string
}

export interface ContractVariable {
  key: string
  label: string
  defaultValue: string
  sourceType?: 'MANUAL' | 'FIXED' | 'SQL' | 'API' | 'FORMULA'
  formula?: string
  datasetId?: string
  fieldPath?: string
}

export function escapeHtml(s: string): string {
  return s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}

/**
 * 人民币数字转中文大写（精确到分）
 */
export function numberToRmbUpper(raw: string | number): string {
  const cleaned = String(raw ?? '').replace(/[,¥￥\s]/g, '')
  const num = Number(cleaned)
  if (!Number.isFinite(num) || num <= 0 || num >= 1e12) return ''
  const digits = '零壹贰叁肆伍陆柒捌玖'
  const units = ['', '拾', '佰', '仟']
  const bigUnits = ['', '万', '亿']
  const intPart = Math.floor(num)
  const decPart = Math.round((num - intPart) * 100)
  let s = String(intPart)
  let out = ''
  const groups: string[] = []
  while (s.length > 0) {
    groups.unshift(s.slice(-4))
    s = s.slice(0, -4)
  }
  groups.forEach((g, gi) => {
    let gOut = ''
    let zeroFlag = false
    for (let i = 0; i < g.length; i++) {
      const d = Number(g[i])
      if (d === 0) zeroFlag = true
      else {
        if (zeroFlag) { gOut += '零'; zeroFlag = false }
        gOut += digits[d] + units[g.length - 1 - i]
      }
    }
    if (gOut) out += gOut + bigUnits[groups.length - 1 - gi]
  })
  out += '元'
  if (decPart === 0) out += '整'
  else {
    const jiao = Math.floor(decPart / 10)
    const fen = decPart % 10
    if (jiao > 0) out += digits[jiao] + '角'
    if (fen > 0) out += digits[fen] + '分'
  }
  return out
}

/**
 * 安全公式变量求值器：支持简单四则运算（如 quantity * unitPrice）和 RMB_UPPER(totalAmount)
 */
export function resolveVariableMap(variables: ContractVariable[]): Record<string, string> {
  const map: Record<string, string> = {}
  for (const v of variables) {
    if (v.key && v.sourceType !== 'FORMULA') {
      map[v.key] = v.defaultValue ?? ''
    }
  }
  for (const v of variables) {
    if (!v.key || v.sourceType !== 'FORMULA') continue
    const expr = (v.formula || v.defaultValue || '').trim()
    if (!expr) {
      map[v.key] = ''
      continue
    }
    const rmbMatch = expr.match(/^RMB_UPPER\(([a-zA-Z0-9_]+)\)$/i)
    if (rmbMatch) {
      map[v.key] = numberToRmbUpper(map[rmbMatch[1]] || '')
      continue
    }
    // 替换变量名为纯数字执行安全四则运算
    const numericExpr = expr.replace(/[a-zA-Z_][a-zA-Z0-9_]*/g, (name) => {
      const raw = (map[name] ?? '0').replace(/[,¥￥\s]/g, '')
      const n = Number(raw)
      return Number.isFinite(n) ? String(n) : '0'
    })
    if (/^[0-9+\-*/().\s]+$/.test(numericExpr)) {
      try {
        const val = Function(`"use strict"; return (${numericExpr});`)()
        if (typeof val === 'number' && Number.isFinite(val)) {
          map[v.key] = val.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
          continue
        }
      } catch {
        // fallback below
      }
    }
    map[v.key] = v.defaultValue ?? ''
  }
  return map
}

export function renderTemplateText(raw: string | undefined, varMap: Record<string, string>, variables: ContractVariable[]): string {
  if (!raw) return ''
  let out = raw
  for (const v of variables) {
    if (v.key) {
      const val = varMap[v.key]
      out = out.split(`{{${v.key}}}`).join(val || `[${v.label || v.key}]`)
    }
  }
  return out
}

export function parseCustomCssString(css?: string): Record<string, string> {
  if (!css || !css.trim()) return {}
  const res: Record<string, string> = {}
  for (const part of css.split(';')) {
    const idx = part.indexOf(':')
    if (idx <= 0) continue
    const prop = part.slice(0, idx).trim()
    const val = part.slice(idx + 1).trim()
    if (prop && val && !prop.includes('{') && !val.includes('expression(')) {
      res[prop] = val
    }
  }
  return res
}

/**
 * 从单个数据集返回的扁平化键值映射中，按 fieldPath 或变量 key 解析对应字段值
 */
export function resolveFieldFromDataset(
  values: Record<string, string> | undefined,
  varKey: string,
  fieldPath?: string
): string | undefined {
  if (!values) return undefined
  const candidates = [fieldPath?.trim(), varKey?.trim()].filter(Boolean) as string[]
  for (const cand of candidates) {
    if (Object.prototype.hasOwnProperty.call(values, cand)) {
      return values[cand]
    }
    const lowerCand = cand.toLowerCase()
    for (const [k, v] of Object.entries(values)) {
      if (k.toLowerCase() === lowerCand) return v
    }
  }
  return undefined
}
