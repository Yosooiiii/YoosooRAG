/**
 * YoosooRAG 跨系统模块化嵌入桥接 SDK (Embed Bridge)
 * 支持第三方 ERP / CRM / OA / 低代码平台通过 iframe 无壳嵌入任意业务模块：
 * 1. URL 参数 ?embed=1 隐藏主框架侧边栏与顶栏；
 * 2. URL 参数 ?token=xxx 或宿主 postMessage({ type: 'YOSOO_SET_TOKEN', token }) 免登透传；
 * 3. 子模块保存/导出/发起审批时通过 postMessage 向宿主系统发送标准化事件。
 */

export interface EmbedOutboundMessage {
  source: 'yosoo-embed'
  event: string
  payload?: Record<string, any>
  timestamp: number
}

export function isEmbeddedContext(): boolean {
  if (typeof window === 'undefined') return false
  const params = new URLSearchParams(window.location.search)
  return params.get('embed') === '1' || params.get('embed') === 'true' || window.self !== window.top
}

export function emitEmbedEvent(event: string, payload: Record<string, any> = {}): void {
  if (typeof window === 'undefined' || window.self === window.top) return
  const msg: EmbedOutboundMessage = {
    source: 'yosoo-embed',
    event,
    payload,
    timestamp: Date.now()
  }
  try {
    window.parent.postMessage(msg, '*')
  } catch {
    // ignore cross-origin postMessage restrictions
  }
}

export function initEmbedHostListener(onNavigate?: (path: string) => void): () => void {
  const handler = (ev: MessageEvent) => {
    const data = ev.data
    if (!data || typeof data !== 'object') return
    if (data.type === 'YOSOO_SET_TOKEN' && typeof data.token === 'string' && data.token.trim()) {
      localStorage.setItem('yosoo_token', data.token.trim())
      emitEmbedEvent('TOKEN_APPLIED', { ok: true })
    } else if (data.type === 'YOSOO_NAVIGATE' && typeof data.path === 'string' && onNavigate) {
      onNavigate(data.path)
    }
  }
  window.addEventListener('message', handler)
  if (isEmbeddedContext()) {
    emitEmbedEvent('EMBED_READY', { path: window.location.pathname })
  }
  return () => window.removeEventListener('message', handler)
}
