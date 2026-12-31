import { createRouter, createWebHistory } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import MainLayout from '@/layout/MainLayout.vue'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'Login', component: () => import('@/views/LoginView.vue'), meta: { title: '登录' } },
    { path: '/contract-view/:id', name: 'ContractViewPage', component: () => import('@/views/ContractViewPage.vue'), meta: { title: '合同业务渲染预览' } },
    {
      path: '/',
      component: MainLayout,
      redirect: '/dashboard',
      children: [
        { path: 'dashboard', name: 'Dashboard', component: () => import('@/views/DashboardView.vue'), meta: { title: '工作台' } },
        { path: 'bi-dashboard', name: 'BiDashboard', component: () => import('@/views/BiDashboardView.vue'), meta: { title: '智能 BI 看板' } },
        { path: 'embed-center', name: 'EmbedCenter', component: () => import('@/views/EmbedCenterView.vue'), meta: { title: '开放嵌入与模块化中心' } },
        { path: 'knowledge', name: 'Knowledge', component: () => import('@/views/KnowledgeView.vue'), meta: { title: '知识库中心' } },
        { path: 'chat', name: 'RagChat', component: () => import('@/views/RagChatView.vue'), meta: { title: 'AI 制度问答' } },
        { path: 'doc-studio', name: 'DocStudio', component: () => import('@/views/DocStudioView.vue'), meta: { title: 'AI 公文与合规', perm: 'doc:studio:use' } },
        { path: 'contracts', name: 'ContractManage', component: () => import('@/views/ContractManageView.vue'), meta: { title: '合同模板管理' } },
        { path: 'contract-studio/:id?', name: 'ContractStudio', component: () => import('@/views/ContractStudioView.vue'), meta: { title: '可视化合同画板' } },
        { path: 'component-studio', name: 'ComponentStudio', component: () => import('@/views/ComponentStudioView.vue'), meta: { title: '原子组件工坊' } },
        { path: 'approvals', name: 'Approvals', component: () => import('@/views/ApprovalView.vue'), meta: { title: 'OA 审批中心' } },
        { path: 'oa/designer', name: 'WorkflowDesigner', component: () => import('@/views/WorkflowDesignerView.vue'), meta: { title: '流程画板设计器', perm: 'oa:process:design' } },
        { path: 'oa/form-designer', name: 'FormDesigner', component: () => import('@/views/FormDesignerView.vue'), meta: { title: '动态表单设计器' } },
        { path: 'account', name: 'AccountSettings', component: () => import('@/views/AccountSettingsView.vue'), meta: { title: '账号设置' } },
        { path: 'admin/org', name: 'OrgAdmin', component: () => import('@/views/OrgAdminView.vue'), meta: { title: '用户与部门', perm: 'sys:user:list' } },
        { path: 'admin/roles', name: 'RoleAdmin', component: () => import('@/views/RoleAdminView.vue'), meta: { title: '角色权限', perm: 'sys:role:list' } },
        { path: 'admin/menus', name: 'MenuAdmin', component: () => import('@/views/MenuAdminView.vue'), meta: { title: '菜单管理', perm: 'sys:menu:list' } },
        { path: 'admin/dicts', name: 'DictAdmin', component: () => import('@/views/DictAdminView.vue'), meta: { title: '数据字典', perm: 'sys:dict:list' } },
        { path: 'admin/agents', name: 'AgentAdmin', component: () => import('@/views/AgentAdminView.vue'), meta: { title: '智能体配置', perm: 'sys:agent:list' } },
        { path: 'settings', name: 'Settings', component: () => import('@/views/SettingsView.vue'), meta: { title: '参数与 AI 配置', perm: 'sys:config:list' } },
        { path: 'admin/storage', name: 'StorageFile', component: () => import('@/views/StorageFileView.vue'), meta: { title: '存储与文件', perm: 'sys:storage:list' } },
        { path: 'monitor/online', name: 'OnlineSession', component: () => import('@/views/OnlineSessionView.vue'), meta: { title: '在线会话', perm: 'monitor:online:list' } },
        { path: 'monitor/login-logs', name: 'LoginLog', component: () => import('@/views/LoginLogView.vue'), meta: { title: '登录日志', perm: 'monitor:login:list' } },
        { path: 'monitor/ai-logs', name: 'AiQueryLog', component: () => import('@/views/AiQueryLogView.vue'), meta: { title: 'AI 提问审计', perm: 'monitor:ai:list' } },
        { path: 'monitor/server', name: 'ServerMonitor', component: () => import('@/views/ServerMonitorView.vue'), meta: { title: '服务运行监控', perm: 'monitor:server:list' } },
        { path: 'admin/audit', name: 'AuditLog', component: () => import('@/views/AuditLogView.vue'), meta: { title: '操作审计日志', perm: 'monitor:audit:list' } }
      ]
    }
  ]
})

let routeBarEl: HTMLDivElement | null = null
function showRouteBar() {
  if (!routeBarEl) {
    routeBarEl = document.createElement('div')
    routeBarEl.style.cssText = 'position:fixed;top:0;left:0;height:2.5px;background:#0052d9;z-index:99999;transition:width 0.25s ease,opacity 0.2s ease;pointer-events:none;width:0;opacity:0;'
    document.body.appendChild(routeBarEl)
  }
  routeBarEl.style.opacity = '1'
  routeBarEl.style.width = '70%'
}
function finishRouteBar() {
  if (!routeBarEl) return
  routeBarEl.style.width = '100%'
  setTimeout(() => {
    if (routeBarEl) {
      routeBarEl.style.opacity = '0'
      routeBarEl.style.width = '0'
    }
  }, 220)
}

router.beforeEach((to) => {
  showRouteBar()
  // 支持第三方宿主系统通过 ?token=xxx 免登透传 JWT（自动写入本地存储并清理 URL 参数）
  if (typeof to.query.token === 'string' && to.query.token.trim()) {
    localStorage.setItem('yosoo_token', to.query.token.trim())
    const cleanQuery = { ...to.query }
    delete cleanQuery.token
    return { path: to.path, query: cleanQuery, replace: true }
  }
  const token = localStorage.getItem('yosoo_token')
  if (to.path !== '/login' && !token) {
    return '/login'
  }
  if (to.path === '/login' && token) {
    return '/dashboard'
  }
  if (token && to.meta.perm) {
    const authStore = useAuthStore()
    if (!authStore.hasPerm(String(to.meta.perm))) {
      MessagePlugin.warning('当前账号无权访问该页面')
      return '/dashboard'
    }
  }
  return true
})

router.afterEach((to) => {
  finishRouteBar()
  const title = to.meta?.title ? `${String(to.meta.title)} - YoosooRAG` : 'YoosooRAG - 企业级 RAG + AI-OA 审批流工作台'
  document.title = title
})

router.onError(() => {
  finishRouteBar()
})

export default router
