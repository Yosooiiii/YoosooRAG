<template>
  <div class="kb-layout">
    <aside class="ys-surface kb-sidebar">
      <div class="kb-side-head">
        <span class="kb-side-title">知识分类</span>
        <t-button
          v-if="authStore.isAdmin"
          size="small"
          variant="text"
          theme="primary"
          @click="showCategoryForm = !showCategoryForm"
        >
          <template #icon><AddIcon /></template>
          新建
        </t-button>
      </div>

      <div v-if="showCategoryForm && authStore.isAdmin" class="cat-inline-form">
        <t-input v-model="catForm.name" size="small" placeholder="分类名称，如 信息安全" />
        <t-input v-model="catForm.code" size="small" placeholder="编码，如 SEC_POLICY" />
        <t-input v-model="catForm.description" size="small" placeholder="简要说明（可选）" />
        <div class="cat-form-actions">
          <t-button size="small" variant="outline" @click="showCategoryForm = false">取消</t-button>
          <t-button size="small" theme="primary" :loading="savingCat" @click="createCategory">创建</t-button>
        </div>
      </div>

      <div class="cat-list">
        <button
          type="button"
          class="cat-item"
          :class="{ active: activeCategoryId === null }"
          @click="selectCategory(null)"
        >
          <span class="cat-item-main">
            <FolderIcon size="15px" />
            <span>全部制度文档</span>
          </span>
          <span class="cat-count tabular-nums">{{ totalDocs }}</span>
        </button>

        <div
          v-for="cat in categories"
          :key="cat.id"
          class="cat-item"
          :class="{ active: activeCategoryId === cat.id }"
          @click="selectCategory(cat.id)"
        >
          <span class="cat-item-main">
            <BookOpenIcon size="15px" />
            <span class="cat-name">{{ cat.name }}</span>
          </span>
          <t-popconfirm
            v-if="authStore.isAdmin"
            content="删除分类后需确保其下无文档，确认删除？"
            @confirm="deleteCategory(cat.id)"
          >
            <t-button
              size="small"
              variant="text"
              theme="danger"
              shape="square"
              class="cat-del-btn"
              @click.stop
            >
              <template #icon><DeleteIcon size="14px" /></template>
            </t-button>
          </t-popconfirm>
        </div>
      </div>
    </aside>

    <section class="ys-surface-pad kb-main">
      <div class="ys-toolbar kb-toolbar">
        <div class="ys-toolbar-group">
          <t-input
            v-model="filters.keyword"
            placeholder="搜索文档标题、文件名或摘要..."
            clearable
            style="width: 260px"
            @enter="loadDocs"
            @clear="loadDocs"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>

          <t-select
            v-model="filters.visibility"
            placeholder="可见范围"
            clearable
            style="width: 140px"
            @change="loadDocs"
          >
            <t-option value="PUBLIC" label="全员可见" />
            <t-option value="DEPT" label="仅本部门" />
            <t-option value="ADMIN_ONLY" label="仅管理员" />
          </t-select>

          <t-button variant="outline" @click="loadDocs">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-button theme="primary" @click="openUploadDrawer">
          <template #icon><UploadIcon /></template>
          上传制度文档
        </t-button>
      </div>

      <t-skeleton v-if="loading && !docs.length" animation="flashed" :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }, { height: '42px' }]" />

      <t-table
        v-else-if="docs.length > 0"
        row-key="id"
        :data="docs"
        :columns="columns"
        :loading="loading"
        hover
        size="medium"
      >
        <template #title="{ row }">
          <div class="doc-title-cell">
            <FileIcon size="16px" class="doc-icon" />
            <div class="doc-title-text">
              <span class="doc-name">{{ row.title }}</span>
              <span class="doc-meta">{{ row.fileName }} · {{ formatFileSize(row.fileSize) }}</span>
            </div>
          </div>
        </template>

        <template #categoryId="{ row }">
          <span>{{ categoryName(row.categoryId) }}</span>
        </template>

        <template #visibility="{ row }">
          <t-tag
            size="small"
            variant="light"
            :theme="row.visibility === 'PUBLIC' ? 'success' : row.visibility === 'DEPT' ? 'warning' : 'danger'"
          >
            {{ visibilityLabel(row.visibility) }}
          </t-tag>
        </template>

        <template #securityLvl="{ row }">
          <t-tag size="small" variant="outline" :theme="row.securityLvl === 'CONFIDENTIAL' ? 'danger' : 'default'">
            {{ securityLabel(row.securityLvl) }}
          </t-tag>
        </template>

        <template #chunkCount="{ row }">
          <span class="tabular-nums">{{ row.chunkCount ?? 0 }}</span>
        </template>

        <template #status="{ row }">
          <t-tag size="small" variant="light" :theme="row.status === 'READY' ? 'success' : 'warning'">
            {{ row.status === 'READY' ? '已索引' : row.status }}
          </t-tag>
        </template>

        <template #updatedAt="{ row }">
          <span class="mono time-cell">{{ formatDateTime(row.updatedAt || row.createdAt) }}</span>
        </template>

        <template #op="{ row }">
          <div class="op-actions">
            <t-link theme="primary" hover="color" @click="openChunkDrawer(row)">切片检视</t-link>
            <t-link theme="default" hover="color" @click="openEditDrawer(row)">编辑</t-link>
            <t-popconfirm content="删除文档将同步清除其所有向量切片，确认删除？" @confirm="deleteDoc(row.id)">
              <t-link theme="danger" hover="color">删除</t-link>
            </t-popconfirm>
          </div>
        </template>
      </t-table>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><BookOpenIcon size="20px" /></div>
        <p class="ys-empty-title">当前筛选条件下暂无知识文档</p>
        <p class="ys-empty-desc">支持上传 PDF、Word、Markdown 或 TXT 格式的企业规章制度，系统将自动解析并切分为可溯源检索片段。</p>
        <t-button theme="primary" size="small" @click="openUploadDrawer">上传第一份制度文档</t-button>
      </div>
    </section>

    <t-drawer v-model:visible="uploadVisible" header="上传制度文档并索引" size="480px">
      <t-form label-align="top" class="drawer-form">
        <t-form-item label="选择文档文件（PDF / DOCX / MD / TXT）">
          <div
            class="dropzone"
            :class="{ dragging: isDragging }"
            @dragover.prevent="isDragging = true"
            @dragleave.prevent="isDragging = false"
            @drop.prevent="onDropFile"
            @click="fileInputRef?.click()"
          >
            <input
              ref="fileInputRef"
              type="file"
              accept=".pdf,.doc,.docx,.md,.txt"
              class="hidden-file"
              @change="onFileSelected"
            />
            <UploadIcon size="22px" class="drop-icon" />
            <div v-if="uploadForm.file" class="drop-selected">
              <strong>{{ uploadForm.file.name }}</strong>
              <span>{{ formatFileSize(uploadForm.file.size) }} · 点击可重新选择</span>
            </div>
            <div v-else class="drop-hint">
              <strong>点击或拖拽文件到此处</strong>
              <span>系统将自动提取正文并按下方切片参数生成检索索引</span>
            </div>
          </div>
        </t-form-item>

        <t-form-item label="文档标题">
          <t-input v-model="uploadForm.title" placeholder="留空则默认使用文件名" />
        </t-form-item>

        <t-form-item label="归属分类">
          <t-select v-model="uploadForm.categoryId" placeholder="请选择知识分类">
            <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </t-select>
        </t-form-item>

        <div class="form-row-2">
          <t-form-item label="ACL 可见范围">
            <t-select v-model="uploadForm.visibility">
              <t-option value="PUBLIC" label="全员可见 (PUBLIC)" />
              <t-option value="DEPT" label="仅本部门 (DEPT)" />
              <t-option value="ADMIN_ONLY" label="仅管理员 (ADMIN_ONLY)" />
            </t-select>
          </t-form-item>
          <t-form-item label="文档密级">
            <t-select v-model="uploadForm.securityLvl">
              <t-option value="PUBLIC" label="公开" />
              <t-option value="INTERNAL" label="内部" />
              <t-option value="CONFIDENTIAL" label="机密" />
            </t-select>
          </t-form-item>
        </div>

        <div class="form-row-2">
          <t-form-item label="切片大小 (字符)">
            <t-input-number v-model="uploadForm.chunkSize" :min="100" :max="2000" :step="50" style="width: 100%" />
          </t-form-item>
          <t-form-item label="重叠长度 (字符)">
            <t-input-number v-model="uploadForm.chunkOverlap" :min="0" :max="500" :step="20" style="width: 100%" />
          </t-form-item>
        </div>
      </t-form>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="uploadVisible = false">取消</t-button>
          <t-button theme="primary" :loading="uploading" @click="submitUpload">开始解析与入库</t-button>
        </div>
      </template>
    </t-drawer>

    <t-drawer v-model:visible="editVisible" header="编辑文档元数据" size="440px">
      <t-form label-align="top" class="drawer-form">
        <t-form-item label="文档标题">
          <t-input v-model="editForm.title" placeholder="请输入文档标题" />
        </t-form-item>
        <t-form-item label="归属分类">
          <t-select v-model="editForm.categoryId">
            <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </t-select>
        </t-form-item>
        <t-form-item label="ACL 可见范围">
          <t-select v-model="editForm.visibility">
            <t-option value="PUBLIC" label="全员可见 (PUBLIC)" />
            <t-option value="DEPT" label="仅本部门 (DEPT)" />
            <t-option value="ADMIN_ONLY" label="仅管理员 (ADMIN_ONLY)" />
          </t-select>
        </t-form-item>
        <t-form-item label="文档密级">
          <t-select v-model="editForm.securityLvl">
            <t-option value="PUBLIC" label="公开" />
            <t-option value="INTERNAL" label="内部" />
            <t-option value="CONFIDENTIAL" label="机密" />
          </t-select>
        </t-form-item>
      </t-form>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="editVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingEdit" @click="submitEdit">保存变更</t-button>
        </div>
      </template>
    </t-drawer>

    <t-drawer
      v-model:visible="chunkVisible"
      :header="activeDoc ? `切片检视 · ${activeDoc.title}` : '切片检视'"
      size="660px"
      :footer="false"
    >
      <div class="chunk-studio">
        <div class="reindex-bar">
          <div class="reindex-inputs">
            <span class="reindex-label">切片大小</span>
            <t-input-number v-model="reindexForm.chunkSize" size="small" :min="100" :max="2000" :step="50" style="width: 112px" />
            <span class="reindex-label">重叠</span>
            <t-input-number v-model="reindexForm.chunkOverlap" size="small" :min="0" :max="500" :step="20" style="width: 100px" />
          </div>
          <t-button size="small" theme="primary" variant="outline" :loading="reindexing" @click="reindexDoc">
            <template #icon><RefreshIcon /></template>
            重新切片索引
          </t-button>
        </div>

        <t-skeleton v-if="loadingChunks" animation="flashed" :row-col="[{ height: '90px' }, { height: '90px' }]" />

        <div v-else-if="chunks.length > 0" class="chunk-list">
          <div v-for="chunk in chunks" :key="chunk.id" class="chunk-item">
            <div class="chunk-item-head">
              <div class="chunk-badges">
                <t-tag size="small" variant="light" theme="primary" class="tabular-nums">Chunk #{{ chunk.chunkIndex }}</t-tag>
                <span class="chunk-chars tabular-nums">{{ (chunkDrafts[chunk.id] ?? chunk.content).length }} 字符</span>
              </div>
              <t-button
                size="small"
                theme="primary"
                variant="text"
                :loading="savingChunkId === chunk.id"
                :disabled="chunkDrafts[chunk.id] === chunk.content"
                @click="saveChunk(chunk)"
              >
                保存修订
              </t-button>
            </div>
            <t-textarea
              v-model="chunkDrafts[chunk.id]"
              :autosize="{ minRows: 3, maxRows: 8 }"
              placeholder="编辑知识切片正文内容..."
            />
          </div>
        </div>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><LayersIcon size="20px" /></div>
          <p class="ys-empty-title">该文档暂无可用切片</p>
          <p class="ys-empty-desc">点击上方「重新切片索引」按指定窗口大小重新切分文档正文。</p>
        </div>
      </div>
    </t-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import {
  AddIcon,
  BookOpenIcon,
  DeleteIcon,
  FileIcon,
  FolderIcon,
  LayersIcon,
  RefreshIcon,
  SearchIcon,
  UploadIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { KbCategory, KbChunk, KnowledgeDoc } from '@/types/api'
import { formatDateTime, formatFileSize, securityLabel, visibilityLabel } from '@/utils/format'

const authStore = useAuthStore()

const categories = ref<KbCategory[]>([])
const docs = ref<KnowledgeDoc[]>([])
const totalDocs = ref(0)
const activeCategoryId = ref<number | null>(null)
const loading = ref(false)

const filters = reactive({
  visibility: '',
  keyword: ''
})

const showCategoryForm = ref(false)
const savingCat = ref(false)
const catForm = reactive({ name: '', code: '', description: '' })

const uploadVisible = ref(false)
const uploading = ref(false)
const isDragging = ref(false)
const fileInputRef = ref<HTMLInputElement | null>(null)
const uploadForm = reactive<{
  file: File | null
  title: string
  categoryId: number | undefined
  visibility: string
  securityLvl: string
  chunkSize: number
  chunkOverlap: number
}>({
  file: null,
  title: '',
  categoryId: undefined,
  visibility: 'PUBLIC',
  securityLvl: 'INTERNAL',
  chunkSize: 500,
  chunkOverlap: 80
})

const editVisible = ref(false)
const savingEdit = ref(false)
const editingDocId = ref<number | null>(null)
const editForm = reactive({
  title: '',
  categoryId: 1,
  visibility: 'PUBLIC',
  securityLvl: 'INTERNAL'
})

const chunkVisible = ref(false)
const loadingChunks = ref(false)
const reindexing = ref(false)
const savingChunkId = ref<number | null>(null)
const activeDoc = ref<KnowledgeDoc | null>(null)
const chunks = ref<KbChunk[]>([])
const chunkDrafts = reactive<Record<number, string>>({})
const reindexForm = reactive({ chunkSize: 500, chunkOverlap: 80 })

const columns: PrimaryTableCol<KnowledgeDoc>[] = [
  { colKey: 'title', title: '文档名称', minWidth: 240 },
  { colKey: 'categoryId', title: '分类', width: 136 },
  { colKey: 'visibility', title: 'ACL 范围', width: 108 },
  { colKey: 'securityLvl', title: '密级', width: 84 },
  { colKey: 'chunkCount', title: '切片数', width: 84, align: 'right' },
  { colKey: 'status', title: '状态', width: 92 },
  { colKey: 'updatedAt', title: '更新时间', width: 152 },
  { colKey: 'op', title: '操作', width: 170, fixed: 'right' }
]

function categoryName(id?: number) {
  return categories.value.find((c) => c.id === id)?.name || '未分类'
}

async function loadCategories() {
  const { data } = await request.get<ApiResult<KbCategory[]>>('/rag/categories')
  categories.value = data.data || []
  if (!uploadForm.categoryId && categories.value.length > 0) {
    uploadForm.categoryId = categories.value[0].id
  }
}

async function loadDocs() {
  loading.value = true
  try {
    const params: Record<string, unknown> = {}
    if (activeCategoryId.value !== null) params.categoryId = activeCategoryId.value
    if (filters.visibility) params.visibility = filters.visibility
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    const { data } = await request.get<ApiResult<KnowledgeDoc[]>>('/rag/docs', { params })
    docs.value = data.data || []
    if (activeCategoryId.value === null && !filters.visibility && !filters.keyword.trim()) {
      totalDocs.value = docs.value.length
    }
  } finally {
    loading.value = false
  }
}

function selectCategory(id: number | null) {
  activeCategoryId.value = id
  loadDocs()
}

async function createCategory() {
  if (!catForm.name.trim() || !catForm.code.trim()) {
    MessagePlugin.warning('请填写分类名称与唯一编码')
    return
  }
  savingCat.value = true
  try {
    await request.post('/rag/categories', {
      name: catForm.name.trim(),
      code: catForm.code.trim().toUpperCase(),
      description: catForm.description.trim(),
      sortOrder: categories.value.length + 1
    })
    MessagePlugin.success('分类已创建')
    catForm.name = ''
    catForm.code = ''
    catForm.description = ''
    showCategoryForm.value = false
    await loadCategories()
  } finally {
    savingCat.value = false
  }
}

async function deleteCategory(id: number) {
  await request.delete(`/rag/categories/${id}`)
  MessagePlugin.success('分类已删除')
  if (activeCategoryId.value === id) activeCategoryId.value = null
  await loadCategories()
  await loadDocs()
}

function openUploadDrawer() {
  uploadForm.file = null
  uploadForm.title = ''
  uploadForm.categoryId = activeCategoryId.value ?? categories.value[0]?.id
  uploadForm.visibility = 'PUBLIC'
  uploadForm.securityLvl = 'INTERNAL'
  uploadForm.chunkSize = 500
  uploadForm.chunkOverlap = 80
  uploadVisible.value = true
}

function onFileSelected(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  if (f) {
    uploadForm.file = f
    if (!uploadForm.title) {
      uploadForm.title = f.name.replace(/\.[^.]+$/, '')
    }
  }
  input.value = ''
}

function onDropFile(e: DragEvent) {
  isDragging.value = false
  const f = e.dataTransfer?.files?.[0]
  if (f) {
    uploadForm.file = f
    if (!uploadForm.title) {
      uploadForm.title = f.name.replace(/\.[^.]+$/, '')
    }
  }
}

async function submitUpload() {
  if (!uploadForm.file) {
    MessagePlugin.warning('请先选择待上传文档')
    return
  }
  uploading.value = true
  try {
    const fd = new FormData()
    fd.append('file', uploadForm.file)
    if (uploadForm.title.trim()) fd.append('title', uploadForm.title.trim())
    if (uploadForm.categoryId) fd.append('categoryId', String(uploadForm.categoryId))
    fd.append('visibility', uploadForm.visibility)
    fd.append('securityLvl', uploadForm.securityLvl)
    fd.append('chunkSize', String(uploadForm.chunkSize))
    fd.append('chunkOverlap', String(uploadForm.chunkOverlap))

    await request.post('/rag/docs/upload', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    MessagePlugin.success('文档已解析并完成切片索引')
    uploadVisible.value = false
    await loadDocs()
  } finally {
    uploading.value = false
  }
}

function openEditDrawer(doc: KnowledgeDoc) {
  editingDocId.value = doc.id
  editForm.title = doc.title
  editForm.categoryId = doc.categoryId || categories.value[0]?.id || 1
  editForm.visibility = doc.visibility
  editForm.securityLvl = doc.securityLvl
  editVisible.value = true
}

async function submitEdit() {
  if (!editingDocId.value || !editForm.title.trim()) {
    MessagePlugin.warning('文档标题不能为空')
    return
  }
  savingEdit.value = true
  try {
    await request.put(`/rag/docs/${editingDocId.value}`, {
      title: editForm.title.trim(),
      categoryId: editForm.categoryId,
      visibility: editForm.visibility,
      securityLvl: editForm.securityLvl
    })
    MessagePlugin.success('文档元数据已更新')
    editVisible.value = false
    await loadDocs()
  } finally {
    savingEdit.value = false
  }
}

async function deleteDoc(id: number) {
  await request.delete(`/rag/docs/${id}`)
  MessagePlugin.success('文档及切片已删除')
  await loadDocs()
}

async function openChunkDrawer(doc: KnowledgeDoc) {
  activeDoc.value = doc
  reindexForm.chunkSize = doc.chunkSize || 500
  reindexForm.chunkOverlap = doc.chunkOverlap || 80
  chunkVisible.value = true
  await loadChunks(doc.id)
}

async function loadChunks(docId: number) {
  loadingChunks.value = true
  try {
    const { data } = await request.get<ApiResult<KbChunk[]>>(`/rag/docs/${docId}/chunks`)
    chunks.value = data.data || []
    for (const c of chunks.value) {
      chunkDrafts[c.id] = c.content
    }
  } finally {
    loadingChunks.value = false
  }
}

async function saveChunk(chunk: KbChunk) {
  const next = (chunkDrafts[chunk.id] || '').trim()
  if (!next) {
    MessagePlugin.warning('切片内容不能为空')
    return
  }
  savingChunkId.value = chunk.id
  try {
    const { data } = await request.put<ApiResult<KbChunk>>(`/rag/chunks/${chunk.id}`, { content: next })
    chunk.content = data.data.content
    chunk.charCount = data.data.charCount
    chunkDrafts[chunk.id] = data.data.content
    MessagePlugin.success(`Chunk #${chunk.chunkIndex} 已保存`)
  } finally {
    savingChunkId.value = null
  }
}

async function reindexDoc() {
  if (!activeDoc.value) return
  reindexing.value = true
  try {
    const { data } = await request.post<ApiResult<KnowledgeDoc>>(`/rag/docs/${activeDoc.value.id}/reindex`, {
      chunkSize: reindexForm.chunkSize,
      chunkOverlap: reindexForm.chunkOverlap
    })
    activeDoc.value = data.data
    MessagePlugin.success(`已完成重建，共生成 ${data.data.chunkCount} 个切片`)
    await loadChunks(data.data.id)
    await loadDocs()
  } finally {
    reindexing.value = false
  }
}

onMounted(async () => {
  await loadCategories()
  await loadDocs()
})
</script>

<style scoped>
.kb-layout {
  display: grid;
  grid-template-columns: 236px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.kb-sidebar {
  padding: 14px 12px;
}

.kb-side-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 2px 6px 10px;
}

.kb-side-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.cat-inline-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px;
  margin-bottom: 10px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
}

.cat-form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
}

.cat-list {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.cat-item {
  width: 100%;
  border: none;
  background: transparent;
  border-radius: 6px;
  padding: 8px 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 13.5px;
  color: var(--ys-ink-secondary);
  cursor: pointer;
  transition: background-color var(--ys-transition), color var(--ys-transition);
}

.cat-item:hover {
  background: var(--ys-bg-subtle);
  color: var(--ys-ink-primary);
}

.cat-item.active {
  background: var(--ys-brand-soft);
  color: var(--ys-brand);
  font-weight: 500;
}

.cat-item-main {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.cat-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cat-count {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.cat-del-btn {
  opacity: 0;
  transition: opacity var(--ys-transition);
}

.cat-item:hover .cat-del-btn {
  opacity: 1;
}

.kb-toolbar {
  margin-bottom: 14px;
}

.doc-title-cell {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.doc-icon {
  color: var(--ys-brand);
  flex-shrink: 0;
}

.doc-title-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.doc-name {
  font-weight: 500;
  color: var(--ys-ink-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.doc-meta {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.op-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.time-cell {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.drawer-form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.form-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.dropzone {
  width: 100%;
  border: 1px dashed var(--ys-border-strong);
  border-radius: 8px;
  background: var(--ys-bg-subtle);
  padding: 22px 16px;
  text-align: center;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.dropzone:hover,
.dropzone.dragging {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.hidden-file {
  display: none;
}

.drop-icon {
  color: var(--ys-brand);
}

.drop-hint,
.drop-selected {
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
}

.drop-selected strong,
.drop-hint strong {
  color: var(--ys-ink-primary);
}

.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.chunk-studio {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.reindex-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 14px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
}

.reindex-inputs {
  display: flex;
  align-items: center;
  gap: 8px;
}

.reindex-label {
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
}

.chunk-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.chunk-item {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.chunk-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.chunk-badges {
  display: flex;
  align-items: center;
  gap: 8px;
}

.chunk-chars {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

@media (max-width: 960px) {
  .kb-layout {
    grid-template-columns: 1fr;
  }
}
</style>
