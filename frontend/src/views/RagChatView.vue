<template>
  <el-card>
    <template #header>
      <b>企业制度智能问答（ACL 权限过滤 + 原文引用溯源）</b>
    </template>

    <div style="display: flex; gap: 10px; margin-bottom: 16px">
      <el-input
        v-model="question"
        placeholder="试试提问：出差青岛住宿费标准是多少？或：大额对公转账怎么复核？"
        @keyup.enter="handleAsk"
      />
      <el-button type="primary" :loading="loading" @click="handleAsk">提问</el-button>
    </div>

    <div style="margin-bottom: 16px; display: flex; gap: 8px; flex-wrap: wrap">
      <el-tag style="cursor: pointer" @click="question = '出差青岛住宿费标准是多少？超过5000元怎么办？'">
        示例 1：青岛出差住宿标准
      </el-tag>
      <el-tag type="warning" style="cursor: pointer" @click="question = '财务部大额对公转账 U-Key 复核规定是什么？'">
        示例 2：测试跨部门保密制度隔离（换员工/财务账号对比）
      </el-tag>
    </div>

    <el-card v-if="answer" shadow="never" style="background: #f8fafc; margin-bottom: 16px">
      <template #header><b>AI 回答</b></template>
      <div style="white-space: pre-wrap; line-height: 1.7">{{ answer }}</div>
    </el-card>

    <div v-if="citations.length > 0">
      <div style="font-weight: 600; margin-bottom: 8px">引用制度溯源 ({{ citations.length }})</div>
      <el-card v-for="(c, idx) in citations" :key="idx" shadow="never" style="margin-bottom: 8px">
        <div style="display: flex; justify-content: space-between; margin-bottom: 6px">
          <b>《{{ c.title }}》</b>
          <el-tag size="small">{{ c.visibility }} · 匹配度 {{ (c.score * 100).toFixed(0) }}%</el-tag>
        </div>
        <div style="font-size: 13px; color: #475569">{{ c.snippet }}</div>
      </el-card>
    </div>
  </el-card>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import request, { type ApiResult } from '@/api/request'

interface RagCitation {
  docId: number
  title: string
  visibility: string
  snippet: string
  score: number
}

const question = ref('')
const answer = ref('')
const citations = ref<RagCitation[]>([])
const loading = ref(false)

async function handleAsk() {
  if (!question.value.trim()) return
  loading.value = true
  try {
    const { data } = await request.post<ApiResult<{ answer: string; citations: RagCitation[] }>>('/rag/chat', {
      question: question.value
    })
    answer.value = data.data.answer
    citations.value = data.data.citations
  } finally {
    loading.value = false
  }
}
</script>
