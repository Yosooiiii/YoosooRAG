<template>
  <div>
    <el-row :gutter="16">
      <el-col :span="8">
        <el-card shadow="hover">
          <template #header><b>核心模块 1：企业级 RAG (ACL 隔离)</b></template>
          <p>支持 PDF / Word / Markdown 切片向量化，检索层按部门与密级物理过滤，杜绝越权泄密。</p>
          <el-button type="primary" link @click="router.push('/knowledge')">进入知识库 →</el-button>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="hover">
          <template #header><b>核心模块 2：SSE 流式制度问答</b></template>
          <p>严格基于企业制度原文作答，打字机流式推送，每条回答附带原文出处溯源卡片。</p>
          <el-button type="primary" link @click="router.push('/chat')">开始智能问答 →</el-button>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="hover">
          <template #header><b>核心模块 3：Flowable + AI 合规预审</b></template>
          <p>员工提交审批单后，Flowable 自动调用 AI 预审节点比对制度，高风险单据自动路由至财务加签。</p>
          <el-button type="primary" link @click="router.push('/approvals')">进入 OA 审批 →</el-button>
        </el-card>
      </el-col>
    </el-row>

    <el-card style="margin-top: 16px">
      <template #header><b>后端脚手架健康探针 (/api/health)</b></template>
      <el-descriptions :column="3" border>
        <el-descriptions-item label="服务状态">
          <el-tag :type="health.status === 'UP' ? 'success' : 'danger'">{{ health.status }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="服务名">{{ health.service }}</el-descriptions-item>
        <el-descriptions-item label="AI 运行模式">
          <el-tag :type="health.aiMockMode ? 'warning' : 'success'">
            {{ health.aiMockMode ? '演示 Mock 模式（无需 API Key）' : '真实大模型 + PgVector 模式' }}
          </el-tag>
        </el-descriptions-item>
      </el-descriptions>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive } from 'vue'
import { useRouter } from 'vue-router'
import request, { type ApiResult } from '@/api/request'

const router = useRouter()
const health = reactive({ status: 'CHECKING', service: '-', aiMockMode: true })

onMounted(async () => {
  const { data } = await request.get<ApiResult<{ status: string; service: string; aiMockMode: boolean }>>('/health')
  Object.assign(health, data.data)
})
</script>
