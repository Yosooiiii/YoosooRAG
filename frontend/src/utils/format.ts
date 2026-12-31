export function formatDateTime(val?: string | Date | null): string {
  if (!val) return '-'
  const d = typeof val === 'string' ? new Date(val.replace(' ', 'T')) : val
  if (Number.isNaN(d.getTime())) return String(val)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

export function formatMoney(val?: number | string | null): string {
  if (val === undefined || val === null || val === '') return '¥0.00'
  const num = Number(val)
  if (Number.isNaN(num)) return '¥0.00'
  return `¥${num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

export function formatFileSize(bytes?: number | null): string {
  if (bytes === undefined || bytes === null || bytes < 0) return '-'
  if (bytes === 0) return '0 B'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`
}

export function dataScopeLabel(scope?: string): string {
  const map: Record<string, string> = {
    ALL: '全部数据',
    DEPT_AND_CHILD: '本部门及以下',
    DEPT: '仅本部门',
    SELF: '仅本人'
  }
  return scope ? map[scope] || scope : '-'
}

export function roleLabel(role?: string): string {
  const map: Record<string, string> = {
    ADMIN: '系统管理员',
    MANAGER: '部门经理',
    FINANCE: '财务复核',
    HR: '人事专员',
    EMPLOYEE: '普通员工'
  }
  return role ? map[role] || role : '-'
}

export function bizTypeLabel(type?: string): string {
  const map: Record<string, string> = {
    EXPENSE: '差旅报销',
    LEAVE: '考勤请假',
    PURCHASE: '物资采购',
    CONTRACT: '合同用印',
    MAJOR_CONTRACT: '重大合同会签',
    CUSTOM: '动态表单'
  }
  return type ? map[type] || type : '-'
}

export function docTypeLabel(type?: string): string {
  const map: Record<string, string> = {
    NOTICE: '通知公告',
    REPORT: '请示报告',
    POLICY: '规章制度',
    CONTRACT: '合同文本'
  }
  return type ? map[type] || type : '-'
}

export function orderStatusMeta(status?: string): { label: string; theme: 'warning' | 'success' | 'danger' | 'default' } {
  const map: Record<string, { label: string; theme: 'warning' | 'success' | 'danger' | 'default' }> = {
    PENDING: { label: '审批中', theme: 'warning' },
    APPROVED: { label: '已通过', theme: 'success' },
    REJECTED: { label: '已驳回', theme: 'danger' },
    RETURNED: { label: '待修改重提', theme: 'warning' },
    WITHDRAWN: { label: '已撤回', theme: 'default' }
  }
  return (status && map[status]) || { label: status || '-', theme: 'default' }
}

export function riskMeta(level?: string): { label: string; cls: string } {
  const upper = (level || 'UNKNOWN').toUpperCase()
  if (upper === 'LOW') return { label: '低风险', cls: 'ys-risk-low' }
  if (upper === 'MEDIUM') return { label: '中风险', cls: 'ys-risk-medium' }
  if (upper === 'HIGH') return { label: '高风险', cls: 'ys-risk-high' }
  if (upper === 'AUDITING') return { label: 'AI 异步预审中', cls: 'ys-risk-medium' }
  return { label: '待评估', cls: 'ys-risk-unknown' }
}

export function visibilityLabel(v?: string): string {
  const map: Record<string, string> = {
    PUBLIC: '全员可见',
    DEPT: '仅本部门',
    ADMIN_ONLY: '仅管理员'
  }
  return v ? map[v] || v : '-'
}

export function securityLabel(s?: string): string {
  const map: Record<string, string> = {
    PUBLIC: '公开',
    INTERNAL: '内部',
    CONFIDENTIAL: '机密'
  }
  return s ? map[s] || s : '-'
}

export function formatRelative(val?: string | null): string {
  if (!val) return '-'
  const t = new Date(val.replace(' ', 'T')).getTime()
  if (Number.isNaN(t)) return val
  const s = Math.max(0, Math.floor((Date.now() - t) / 1000))
  if (s < 60) return `${s} 秒前`
  if (s < 3600) return `${Math.floor(s / 60)} 分钟前`
  if (s < 86400) return `${Math.floor(s / 3600)} 小时前`
  return `${Math.floor(s / 86400)} 天前`
}

export function formatNumber(val?: number | null): string {
  return val === undefined || val === null ? '-' : val.toLocaleString('zh-CN')
}

export function formatDuration(ms?: number | null): string {
  if (!ms || ms < 0) return '-'
  const m = Math.floor(ms / 60000)
  const d = Math.floor(m / 1440)
  const h = Math.floor((m % 1440) / 60)
  return d ? `${d} 天 ${h} 小时` : h ? `${h} 小时 ${m % 60} 分` : `${m} 分钟`
}
