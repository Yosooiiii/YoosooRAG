import { createRouter, createWebHistory } from 'vue-router'
import MainLayout from '@/layout/MainLayout.vue'
import LoginView from '@/views/LoginView.vue'
import DashboardView from '@/views/DashboardView.vue'
import KnowledgeView from '@/views/KnowledgeView.vue'
import RagChatView from '@/views/RagChatView.vue'
import ApprovalView from '@/views/ApprovalView.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'Login', component: LoginView },
    {
      path: '/',
      component: MainLayout,
      redirect: '/dashboard',
      children: [
        { path: 'dashboard', name: 'Dashboard', component: DashboardView },
        { path: 'knowledge', name: 'Knowledge', component: KnowledgeView },
        { path: 'chat', name: 'RagChat', component: RagChatView },
        { path: 'approvals', name: 'Approvals', component: ApprovalView }
      ]
    }
  ]
})

router.beforeEach((to) => {
  const token = localStorage.getItem('yosoo_token')
  if (to.path !== '/login' && !token) {
    return '/login'
  }
  return true
})

export default router
