import { createRouter, createWebHistory } from 'vue-router'
import MainLayout from '@/layout/MainLayout.vue'
import LoginView from '@/views/LoginView.vue'
import DashboardView from '@/views/DashboardView.vue'
import KnowledgeView from '@/views/KnowledgeView.vue'
import RagChatView from '@/views/RagChatView.vue'
import DocStudioView from '@/views/DocStudioView.vue'
import ApprovalView from '@/views/ApprovalView.vue'
import OrgAdminView from '@/views/OrgAdminView.vue'
import RoleAdminView from '@/views/RoleAdminView.vue'
import MenuAdminView from '@/views/MenuAdminView.vue'
import DictAdminView from '@/views/DictAdminView.vue'
import SettingsView from '@/views/SettingsView.vue'
import StorageFileView from '@/views/StorageFileView.vue'
import AuditLogView from '@/views/AuditLogView.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'Login', component: LoginView, meta: { title: '登录' } },
    {
      path: '/',
      component: MainLayout,
      redirect: '/dashboard',
      children: [
        { path: 'dashboard', name: 'Dashboard', component: DashboardView, meta: { title: '工作台' } },
        { path: 'knowledge', name: 'Knowledge', component: KnowledgeView, meta: { title: '知识库中心' } },
        { path: 'chat', name: 'RagChat', component: RagChatView, meta: { title: 'AI 制度问答' } },
        { path: 'doc-studio', name: 'DocStudio', component: DocStudioView, meta: { title: 'AI 公文与合规' } },
        { path: 'approvals', name: 'Approvals', component: ApprovalView, meta: { title: 'OA 审批中心' } },
        { path: 'admin/org', name: 'OrgAdmin', component: OrgAdminView, meta: { title: '用户与部门' } },
        { path: 'admin/roles', name: 'RoleAdmin', component: RoleAdminView, meta: { title: '角色权限' } },
        { path: 'admin/menus', name: 'MenuAdmin', component: MenuAdminView, meta: { title: '菜单管理' } },
        { path: 'admin/dicts', name: 'DictAdmin', component: DictAdminView, meta: { title: '数据字典' } },
        { path: 'settings', name: 'Settings', component: SettingsView, meta: { title: '参数与 AI 配置' } },
        { path: 'admin/storage', name: 'StorageFile', component: StorageFileView, meta: { title: '存储与文件' } },
        { path: 'admin/audit', name: 'AuditLog', component: AuditLogView, meta: { title: '操作审计日志' } }
      ]
    }
  ]
})

router.beforeEach((to) => {
  const token = localStorage.getItem('yosoo_token')
  if (to.path !== '/login' && !token) {
    return '/login'
  }
  if (to.path === '/login' && token) {
    return '/dashboard'
  }
  return true
})

export default router
