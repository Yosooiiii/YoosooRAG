<template>
  <div style="height: 100vh; display: flex; align-items: center; justify-content: center; background: linear-gradient(135deg, #0f172a 0%, #1e3a8a 100%)">
    <el-card style="width: 420px; border-radius: 12px">
      <template #header>
        <div style="text-align: center">
          <h2 style="margin: 0; color: #0f172a">YoosooRAG</h2>
          <p style="margin: 6px 0 0; color: #64748b; font-size: 13px">企业级 RAG 知识库 + AI-OA 审批流脚手架</p>
        </div>
      </template>

      <el-form :model="form" label-position="top" @submit.prevent="handleLogin">
        <el-form-item label="用户名">
          <el-input v-model="form.username" placeholder="请输入用户名" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="form.password" type="password" show-password placeholder="默认密码 123456" />
        </el-form-item>
        <el-button type="primary" native-type="submit" :loading="loading" style="width: 100%">登录系统</el-button>
      </el-form>

      <el-divider>演示账号一键切换（密码均为 123456）</el-divider>
      <div style="display: flex; flex-wrap: wrap; gap: 8px; justify-content: center">
        <el-button size="small" @click="fillAccount('employee')">研发员工 (employee)</el-button>
        <el-button size="small" @click="fillAccount('manager')">研发经理 (manager)</el-button>
        <el-button size="small" @click="fillAccount('finance')">财务复核 (finance)</el-button>
        <el-button size="small" @click="fillAccount('admin')">管理员 (admin)</el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const authStore = useAuthStore()
const loading = ref(false)

const form = reactive({
  username: 'employee',
  password: '123456'
})

function fillAccount(username: string) {
  form.username = username
  form.password = '123456'
}

async function handleLogin() {
  loading.value = true
  try {
    await authStore.login(form.username, form.password)
    ElMessage.success('登录成功')
    router.push('/dashboard')
  } finally {
    loading.value = false
  }
}
</script>
