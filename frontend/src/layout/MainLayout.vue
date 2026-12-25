<template>
  <el-container style="height: 100vh">
    <el-aside width="220px" style="background: #1e293b; color: #fff; display: flex; flex-direction: column">
      <div style="padding: 20px 18px; font-size: 18px; font-weight: 700; border-bottom: 1px solid #334155">
        YoosooRAG
        <div style="font-size: 12px; font-weight: 400; color: #94a3b8; margin-top: 4px">
          企业级 RAG + AI-OA 脚手架
        </div>
      </div>
      <el-menu
        :default-active="route.path"
        router
        background-color="#1e293b"
        text-color="#cbd5e1"
        active-text-color="#38bdf8"
        style="border-right: none; flex: 1"
      >
        <el-menu-item index="/dashboard">工作台总览</el-menu-item>
        <el-menu-item index="/knowledge">企业知识库 (ACL)</el-menu-item>
        <el-menu-item index="/chat">AI 制度问答 (SSE)</el-menu-item>
        <el-menu-item index="/approvals">OA 审批 & AI 预审</el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header style="background: #fff; border-bottom: 1px solid #e2e8f0; display: flex; align-items: center; justify-content: space-between">
        <div style="font-weight: 600; color: #0f172a">
          {{ authStore.user?.deptName || '企业组织' }}
        </div>
        <div style="display: flex; align-items: center; gap: 12px">
          <el-tag type="primary" effect="plain">{{ authStore.user?.roleCode }}</el-tag>
          <span>{{ authStore.user?.nickname }} ({{ authStore.user?.username }})</span>
          <el-button size="small" type="danger" plain @click="handleLogout">退出登录</el-button>
        </div>
      </el-header>
      <el-main style="padding: 20px; overflow-y: auto">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

function handleLogout() {
  authStore.logout()
  router.push('/login')
}
</script>
