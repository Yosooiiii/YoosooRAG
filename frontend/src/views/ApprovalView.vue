<template>
  <div>
    <el-card style="margin-bottom: 16px">
      <template #header><b>发起差旅/费用报销审批（提交瞬间自动触发 Flowable + AI 合规预审）</b></template>
      <el-form :model="form" label-width="90px" style="max-width: 720px">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="审批标题">
              <el-input v-model="form.title" placeholder="例如：青岛客户现场调研住宿报销" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="出差城市">
              <el-input v-model="form.city" placeholder="青岛 / 北京 / 潍坊" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="申请金额">
              <el-input-number v-model="form.amount" :min="1" :precision="2" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="住宿天数">
              <el-input-number v-model="form.days" :min="1" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="申请事由">
          <el-input v-model="form.reason" type="textarea" :rows="2" placeholder="说明出差及费用明细" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">提交审批（触发 AI 预审）</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-tabs v-model="activeTab">
      <el-tab-pane label="我的待办审批（经理 / 财务 / 管理员）" name="todo">
        <el-table :data="todoTasks" stripe>
          <el-table-column prop="taskName" label="当前节点" width="150" />
          <el-table-column label="单据标题" min-width="180">
            <template #default="{ row }">{{ row.order?.title }}</template>
          </el-table-column>
          <el-table-column label="金额 / 城市" width="140">
            <template #default="{ row }">¥{{ row.order?.amount }} ({{ row.order?.city }})</template>
          </el-table-column>
          <el-table-column label="AI 合规预审卡片" min-width="320">
            <template #default="{ row }">
              <el-tag :type="riskTagType(row.order?.aiRiskLevel)" size="small">
                AI 风险：{{ row.order?.aiRiskLevel }}
              </el-tag>
              <div style="font-size: 12px; margin-top: 4px; color: #334155">{{ row.order?.aiAuditSummary }}</div>
              <div style="font-size: 12px; color: #64748b">依据：{{ row.order?.aiMatchedRule }}</div>
            </template>
          </el-table-column>
          <el-table-column label="审批操作" width="170">
            <template #default="{ row }">
              <el-button size="small" type="success" @click="handleComplete(row.taskId, true)">同意</el-button>
              <el-button size="small" type="danger" @click="handleComplete(row.taskId, false)">驳回</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="我发起的审批单" name="mine">
        <el-table :data="myOrders" stripe>
          <el-table-column prop="orderNo" label="单号" width="190" />
          <el-table-column prop="title" label="标题" min-width="180" />
          <el-table-column prop="amount" label="金额(元)" width="100" />
          <el-table-column prop="status" label="流程状态" width="110">
            <template #default="{ row }">
              <el-tag :type="row.status === 'APPROVED' ? 'success' : row.status === 'REJECTED' ? 'danger' : 'primary'">
                {{ row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="AI 预审结论" min-width="300">
            <template #default="{ row }">
              <el-tag :type="riskTagType(row.aiRiskLevel)" size="small">{{ row.aiRiskLevel }}</el-tag>
              <span style="margin-left: 8px; font-size: 13px">{{ row.aiAuditSummary }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import request, { type ApiResult } from '@/api/request'

interface OaOrder {
  id: number
  orderNo: string
  title: string
  amount: number
  city: string
  status: string
  aiRiskLevel: string
  aiAuditSummary: string
  aiMatchedRule: string
}

interface ApprovalTaskVO {
  taskId: string
  taskName: string
  order: OaOrder
}

const activeTab = ref('todo')
const submitting = ref(false)
const myOrders = ref<OaOrder[]>([])
const todoTasks = ref<ApprovalTaskVO[]>([])

const form = reactive({
  title: '青岛客户现场调研住宿报销',
  bizType: 'EXPENSE',
  city: '青岛',
  amount: 680,
  days: 1,
  reason: '前往青岛对接客户智能制造需求，酒店住宿 1 晚'
})

function riskTagType(level?: string) {
  if (level === 'HIGH') return 'danger'
  if (level === 'MEDIUM') return 'warning'
  return 'success'
}

async function refreshAll() {
  const [mineRes, todoRes] = await Promise.all([
    request.get<ApiResult<OaOrder[]>>('/oa/approvals/mine'),
    request.get<ApiResult<ApprovalTaskVO[]>>('/oa/approvals/todo')
  ])
  myOrders.value = mineRes.data.data
  todoTasks.value = todoRes.data.data
}

async function handleSubmit() {
  submitting.value = true
  try {
    await request.post('/oa/approvals', form)
    ElMessage.success('提交成功！Flowable 已完成 AI 合规预审并流转至经理待办')
    await refreshAll()
  } finally {
    submitting.value = false
  }
}

async function handleComplete(taskId: string, approved: boolean) {
  await request.post(`/oa/approvals/tasks/${taskId}/complete`, {
    approved,
    comment: approved ? '同意' : '费用超标请补充说明'
  })
  ElMessage.success(approved ? '已同意' : '已驳回')
  await refreshAll()
}

onMounted(refreshAll)
</script>
