<template>
  <div>
    <el-card style="margin-bottom: 16px">
      <template #header><b>上传企业制度文档（支持 PDF / Word / Markdown / TXT）</b></template>
      <el-form inline>
        <el-form-item label="文档标题">
          <el-input v-model="uploadTitle" placeholder="可选，默认使用文件名" style="width: 220px" />
        </el-form-item>
        <el-form-item label="ACL 可见范围">
          <el-select v-model="visibility" style="width: 150px">
            <el-option label="全员公开 (PUBLIC)" value="PUBLIC" />
            <el-option label="仅本部门 (DEPT)" value="DEPT" />
            <el-option label="仅管理员 (ADMIN_ONLY)" value="ADMIN_ONLY" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <input ref="fileInput" type="file" accept=".pdf,.doc,.docx,.md,.txt" @change="handleFileSelect" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="uploading" @click="handleUpload">解析切片并入库</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card>
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center">
          <b>当前权限可见文档列表（ACL 已生效）</b>
          <el-button size="small" @click="fetchDocs">刷新</el-button>
        </div>
      </template>
      <el-table :data="docs" stripe>
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="title" label="制度标题" min-width="200" />
        <el-table-column prop="fileType" label="类型" width="80" />
        <el-table-column prop="visibility" label="可见范围" width="120">
          <template #default="{ row }">
            <el-tag :type="row.visibility === 'PUBLIC' ? 'success' : 'warning'">{{ row.visibility }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="chunkCount" label="向量切片数" width="110" />
        <el-table-column prop="contentPreview" label="摘要预览" show-overflow-tooltip />
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button type="danger" link @click="handleDelete(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import request, { type ApiResult } from '@/api/request'

interface KnowledgeDoc {
  id: number
  title: string
  fileType: string
  visibility: string
  chunkCount: number
  contentPreview: string
}

const docs = ref<KnowledgeDoc[]>([])
const uploadTitle = ref('')
const visibility = ref('PUBLIC')
const selectedFile = ref<File | null>(null)
const uploading = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)

function handleFileSelect(e: Event) {
  const target = e.target as HTMLInputElement
  selectedFile.value = target.files?.[0] || null
}

async function fetchDocs() {
  const { data } = await request.get<ApiResult<KnowledgeDoc[]>>('/rag/docs')
  docs.value = data.data
}

async function handleUpload() {
  if (!selectedFile.value) {
    ElMessage.warning('请先选择需要上传的制度文件')
    return
  }
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', selectedFile.value)
    if (uploadTitle.value) formData.append('title', uploadTitle.value)
    formData.append('visibility', visibility.value)
    await request.post('/rag/docs/upload', formData)
    ElMessage.success('上传并切片入库成功')
    uploadTitle.value = ''
    selectedFile.value = null
    if (fileInput.value) fileInput.value.value = ''
    await fetchDocs()
  } finally {
    uploading.value = false
  }
}

async function handleDelete(id: number) {
  await request.delete(`/rag/docs/${id}`)
  ElMessage.success('已删除')
  await fetchDocs()
}

onMounted(fetchDocs)
</script>
