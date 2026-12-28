<template>
  <div class="ys-page">
    <t-alert
      v-if="!authStore.isAdmin"
      theme="info"
      message="当前为只读视图，存储引擎配置切换、连通性测试与文件删除仅限系统管理员操作。"
    />

    <section class="ys-surface-pad">
      <div class="ys-toolbar tab-bar">
        <t-tabs v-model="activeTab" class="clean-tabs" @change="onTabChange">
          <t-tab-panel value="storage" :label="`存储引擎配置 (${storageList.length})`" />
          <t-tab-panel value="files" :label="`文件台账与测试上传 (${fileStats.totalFiles})`" />
        </t-tabs>

        <div class="ys-toolbar-group">
          <t-button
            v-if="activeTab === 'storage' && authStore.isAdmin"
            v-perm="'sys:storage:edit'"
            theme="primary"
            @click="openStorageDrawer()"
          >
            <template #icon><AddIcon /></template>
            新增存储配置
          </t-button>
          <t-button
            v-if="activeTab === 'files'"
            v-perm="'sys:storage:edit'"
            theme="primary"
            @click="openUploadDrawer"
          >
            <template #icon><UploadIcon /></template>
            上传测试文件
          </t-button>
        </div>
      </div>

      <template v-if="activeTab === 'storage'">
        <div class="ys-toolbar filter-bar">
          <span class="sub-hint">支持本地磁盘、MinIO、阿里云 OSS 与腾讯云 COS 统一抽象存储，密钥自动脱敏展示</span>
          <t-button variant="outline" :loading="loadingStorage" @click="loadStorageList">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-skeleton
          v-if="loadingStorage && storageList.length === 0"
          animation="flashed"
          :row-col="[{ height: '42px' }, { height: '42px' }]"
        />

        <div v-else-if="storageList.length > 0" class="ys-table-wrap">
          <t-table
            row-key="id"
            :data="storageList"
            :columns="storageColumns"
            :loading="loadingStorage"
            hover
            size="medium"
          >
            <template #name="{ row }">
              <div class="name-with-badge">
                <span>{{ row.name }}</span>
                <t-tag v-if="row.isDefault" size="small" variant="light" theme="primary">默认</t-tag>
              </div>
            </template>

            <template #provider="{ row }">
              <t-tag size="small" variant="light" :theme="providerTheme(row.provider)">
                {{ providerLabel(row.provider) }}
              </t-tag>
            </template>

            <template #endpoint="{ row }">
              <span class="mono muted-cell">{{ row.provider === 'LOCAL' ? row.basePath || '-' : row.endpoint || '-' }}</span>
            </template>

            <template #bucket="{ row }">
              <span class="mono muted-cell">{{ row.bucket || '-' }}</span>
            </template>

            <template #secretKey="{ row }">
              <span class="mono masked-key">{{ maskSecret(row.secretKey) }}</span>
            </template>

            <template #enabled="{ row }">
              <t-tag size="small" variant="light" :theme="row.enabled ? 'success' : 'default'">
                {{ row.enabled ? '启用' : '停用' }}
              </t-tag>
            </template>

            <template #op="{ row }">
              <div v-if="authStore.isAdmin" class="op-actions">
                <t-link
                  v-if="!row.isDefault"
                  theme="primary"
                  hover="color"
                  @click="setDefaultStorage(row)"
                >
                  设为默认
                </t-link>
                <t-link
                  theme="primary"
                  hover="color"
                  :disabled="testingId === row.id"
                  @click="testStorage(row)"
                >
                  {{ testingId === row.id ? '测试中...' : '连通性测试' }}
                </t-link>
                <t-link theme="primary" hover="color" @click="openStorageDrawer(row)">编辑</t-link>
                <t-popconfirm
                  v-if="!row.isDefault"
                  :content="`确认删除存储配置「${row.name}」？`"
                  @confirm="deleteStorage(row.id)"
                >
                  <t-link theme="danger" hover="color">删除</t-link>
                </t-popconfirm>
              </div>
              <span v-else class="read-only-tag">只读</span>
            </template>
          </t-table>
        </div>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><HardDiskStorageIcon size="20px" /></div>
          <p class="ys-empty-title">暂无存储引擎配置</p>
          <p class="ys-empty-desc">新增本地磁盘或对象存储配置以托管知识库附件与业务文件。</p>
        </div>
      </template>

      <template v-else>
        <div class="stats-strip">
          <div class="stat-cell">
            <span class="stat-label">台账文件总数</span>
            <strong class="stat-val tabular-nums">{{ fileStats.totalFiles }}</strong>
          </div>
          <div class="stat-divider" />
          <div class="stat-cell">
            <span class="stat-label">累计占用空间</span>
            <strong class="stat-val tabular-nums">{{ formatFileSize(fileStats.totalSizeBytes) }}</strong>
          </div>
          <div class="stat-divider" />
          <div class="stat-cell ext-cell">
            <span class="stat-label">扩展名分布</span>
            <div class="ext-pills">
              <span
                v-for="[ext, cnt] in extEntries"
                :key="ext"
                class="ext-pill mono"
              >
                .{{ ext }} · {{ cnt }}
              </span>
              <span v-if="extEntries.length === 0" class="muted-cell">暂无记录</span>
            </div>
          </div>
        </div>

        <div class="filter-bar">
          <t-input
            v-model="fileFilter.keyword"
            clearable
            placeholder="搜索文件名、上传人或 SHA-256..."
            style="width: 240px"
            @enter="resetAndLoadFiles"
            @clear="resetAndLoadFiles"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>

          <t-select
            v-model="fileFilter.bizModule"
            clearable
            placeholder="业务模块"
            style="width: 140px"
            @change="resetAndLoadFiles"
          >
            <t-option value="SYSTEM" label="系统测试" />
            <t-option value="KNOWLEDGE" label="知识库文档" />
            <t-option value="OA" label="OA 审批" />
            <t-option value="DOC_STUDIO" label="公文中心" />
            <t-option value="GENERAL" label="通用附件" />
          </t-select>

          <t-input
            v-model="fileFilter.fileExt"
            clearable
            placeholder="扩展名，如 pdf"
            style="width: 136px"
            @enter="resetAndLoadFiles"
            @clear="resetAndLoadFiles"
          />

          <t-button variant="outline" :loading="loadingFiles" @click="loadFilesAndStats">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-skeleton
          v-if="loadingFiles && fileList.length === 0"
          animation="flashed"
          :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }]"
        />

        <template v-else-if="fileList.length > 0">
          <div class="ys-table-wrap">
            <t-table
              row-key="id"
              :data="fileList"
              :columns="fileColumns"
              :loading="loadingFiles"
              hover
              size="medium"
            >
              <template #bizModule="{ row }">
                <t-tag size="small" variant="light">{{ row.bizModule || 'SYSTEM' }}</t-tag>
              </template>

              <template #fileExt="{ row }">
                <span class="mono ext-badge">{{ (row.fileExt || '-').toUpperCase() }}</span>
              </template>

              <template #fileSize="{ row }">
                <span class="tabular-nums">{{ formatFileSize(row.fileSize) }}</span>
              </template>

              <template #storageProvider="{ row }">
                <t-tag size="small" variant="outline">{{ providerLabel(row.storageProvider) }}</t-tag>
              </template>

              <template #sha256="{ row }">
                <span class="mono muted-cell" :title="row.sha256 || ''">
                  {{ row.sha256 ? row.sha256.slice(0, 12) : '-' }}
                </span>
              </template>

              <template #createdAt="{ row }">
                <span class="mono muted-cell">{{ formatDateTime(row.createdAt) }}</span>
              </template>

              <template #op="{ row }">
                <div class="op-actions">
                  <t-link theme="primary" hover="color" @click="downloadFile(row)">
                    <template #prefix-icon><DownloadIcon /></template>
                    下载
                  </t-link>
                  <t-popconfirm
                    v-if="authStore.isAdmin"
                    :content="`确认删除文件「${row.originalName}」？`"
                    @confirm="deleteFile(row.id)"
                  >
                    <t-link theme="danger" hover="color">删除</t-link>
                  </t-popconfirm>
                </div>
              </template>
            </t-table>
          </div>

          <div class="ys-pagination-bar">
            <t-pagination
              v-model="filePage.pageNum"
              v-model:page-size="filePage.pageSize"
              :total="filePage.total"
              :page-size-options="[10, 20, 50]"
              size="small"
              show-jumper
              @change="loadFiles"
            />
          </div>
        </template>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><FileIcon size="20px" /></div>
          <p class="ys-empty-title">暂无文件台账记录</p>
          <p class="ys-empty-desc">点击右上角「上传测试文件」验证当前默认存储引擎的上传、SHA-256 校验与鉴权下载能力。</p>
        </div>
      </template>
    </section>

    <t-dialog
      v-model:visible="storageDrawerVisible"
      :header="editingStorageId ? '编辑存储引擎配置' : '新增存储引擎配置'"
      width="560px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <div class="form-row-2">
          <t-form-item label="配置名称">
            <t-input v-model="storageForm.name" placeholder="如 生产环境 MinIO" />
          </t-form-item>
          <t-form-item label="存储引擎">
            <t-select v-model="storageForm.provider">
              <t-option value="LOCAL" label="本地存储 (LOCAL)" />
              <t-option value="MINIO" label="MinIO 对象存储" />
              <t-option value="ALIYUN_OSS" label="阿里云 OSS" />
              <t-option value="TENCENT_COS" label="腾讯云 COS" />
            </t-select>
          </t-form-item>
        </div>

        <template v-if="storageForm.provider === 'LOCAL'">
          <t-form-item label="本地根路径 (BasePath)">
            <t-input v-model="storageForm.basePath" placeholder="如 ./data/uploads" />
          </t-form-item>
        </template>

        <template v-else>
          <t-form-item label="服务地址 (Endpoint)">
            <t-input v-model="storageForm.endpoint" placeholder="如 http://127.0.0.1:9000" />
          </t-form-item>
          <div class="form-row-2">
            <t-form-item label="存储桶 (Bucket)">
              <t-input v-model="storageForm.bucket" placeholder="如 yosoo-files" />
            </t-form-item>
            <t-form-item label="区域 (Region)">
              <t-input v-model="storageForm.region" placeholder="如 ap-shanghai" />
            </t-form-item>
          </div>
          <div class="form-row-2">
            <t-form-item label="Access Key">
              <t-input v-model="storageForm.accessKey" placeholder="访问密钥 ID" />
            </t-form-item>
            <t-form-item label="Secret Key">
              <t-input
                v-model="storageForm.secretKey"
                type="password"
                :placeholder="editingStorageId ? '留空表示保持原密钥不变' : '请输入密钥'"
              />
            </t-form-item>
          </div>
          <t-form-item label="自定义访问域名 (Public Domain)">
            <t-input v-model="storageForm.publicDomain" placeholder="选填，CDN 域名" />
          </t-form-item>
        </template>

        <t-form-item label="启用状态">
          <t-switch v-model="storageForm.enabled" />
        </t-form-item>
        <t-form-item label="备注说明">
          <t-textarea v-model="storageForm.remark" :autosize="{ minRows: 2, maxRows: 4 }" placeholder="用途及机房位置说明" />
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="storageDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingStorage" @click="saveStorage">保存</t-button>
        </div>
      </template>
    </t-dialog>

    <t-dialog
      v-model:visible="uploadDrawerVisible"
      header="上传测试文件"
      width="520px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="归属业务模块">
          <t-select v-model="uploadBizModule">
            <t-option value="SYSTEM" label="系统测试 (SYSTEM)" />
            <t-option value="KNOWLEDGE" label="知识库文档 (KNOWLEDGE)" />
            <t-option value="OA" label="OA 审批附件 (OA)" />
            <t-option value="DOC_STUDIO" label="公文中心 (DOC_STUDIO)" />
            <t-option value="GENERAL" label="通用附件 (GENERAL)" />
          </t-select>
        </t-form-item>

        <t-form-item label="选择文件">
          <div class="upload-dropzone" @click="triggerFilePicker">
            <input ref="fileInputRef" type="file" class="hidden-input" @change="onFilePicked" />
            <UploadIcon size="22px" class="upload-icon" />
            <div v-if="pickedFile" class="picked-info">
              <strong>{{ pickedFile.name }}</strong>
              <span class="tabular-nums muted-cell">{{ formatFileSize(pickedFile.size) }}</span>
            </div>
            <div v-else class="picked-info">
              <strong>点击选择本地文件</strong>
              <span class="muted-cell">将上传至当前默认存储引擎并生成 SHA-256 摘要</span>
            </div>
          </div>
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="uploadDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="uploading" :disabled="!pickedFile" @click="submitUpload">
            开始上传
          </t-button>
        </div>
      </template>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol, type TabValue } from 'tdesign-vue-next'
import {
  AddIcon,
  DownloadIcon,
  FileIcon,
  HardDiskStorageIcon,
  RefreshIcon,
  SearchIcon,
  UploadIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { FileStatsVO, PageResult, SysFileRecord, SysStorageConfig } from '@/types/api'
import { formatDateTime, formatFileSize } from '@/utils/format'

const authStore = useAuthStore()

const activeTab = ref<'storage' | 'files'>('storage')
const loadingStorage = ref(false)
const storageList = ref<SysStorageConfig[]>([])
const testingId = ref<number | null>(null)

const loadingFiles = ref(false)
const fileList = ref<SysFileRecord[]>([])
const fileStats = reactive<FileStatsVO>({
  totalFiles: 0,
  totalSizeBytes: 0,
  byExt: {}
})

const fileFilter = reactive({
  keyword: '',
  bizModule: '',
  fileExt: ''
})

const filePage = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const storageDrawerVisible = ref(false)
const editingStorageId = ref<number | null>(null)
const savingStorage = ref(false)
const storageForm = reactive({
  name: '',
  provider: 'LOCAL',
  endpoint: '',
  bucket: '',
  region: '',
  accessKey: '',
  secretKey: '',
  basePath: './data/uploads',
  publicDomain: '',
  enabled: true,
  remark: ''
})

const uploadDrawerVisible = ref(false)
const uploadBizModule = ref('SYSTEM')
const pickedFile = ref<File | null>(null)
const fileInputRef = ref<HTMLInputElement | null>(null)
const uploading = ref(false)

const storageColumns: PrimaryTableCol<SysStorageConfig>[] = [
  { colKey: 'name', title: '配置名称', width: 190, ellipsis: true },
  { colKey: 'provider', title: '存储引擎', width: 120 },
  { colKey: 'endpoint', title: 'Endpoint / 路径', minWidth: 180, ellipsis: true },
  { colKey: 'bucket', title: '存储桶', width: 130, ellipsis: true },
  { colKey: 'secretKey', title: '密钥', width: 120, ellipsis: true },
  { colKey: 'enabled', title: '状态', width: 76 },
  { colKey: 'op', title: '操作', width: 236, fixed: 'right' }
]

const fileColumns: PrimaryTableCol<SysFileRecord>[] = [
  { colKey: 'originalName', title: '原始文件名', minWidth: 200, ellipsis: true },
  { colKey: 'bizModule', title: '模块', width: 112 },
  { colKey: 'fileExt', title: '格式', width: 76 },
  { colKey: 'fileSize', title: '大小', width: 96, align: 'right' },
  { colKey: 'storageProvider', title: '存储源', width: 108 },
  { colKey: 'sha256', title: 'SHA-256', width: 124 },
  { colKey: 'uploaderName', title: '上传人', width: 104, ellipsis: true },
  { colKey: 'createdAt', title: '上传时间', width: 152 },
  { colKey: 'op', title: '操作', width: 128, fixed: 'right' }
]

const extEntries = computed(() => Object.entries(fileStats.byExt || {}).sort((a, b) => b[1] - a[1]).slice(0, 8))

function providerLabel(t?: string) {
  const map: Record<string, string> = {
    LOCAL: '本地存储',
    MINIO: 'MinIO',
    ALIYUN_OSS: '阿里云 OSS',
    TENCENT_COS: '腾讯云 COS'
  }
  return t ? map[t] || t : '-'
}

function providerTheme(t?: string): 'primary' | 'success' | 'warning' | 'default' {
  if (t === 'MINIO') return 'primary'
  if (t === 'ALIYUN_OSS') return 'warning'
  if (t === 'TENCENT_COS') return 'success'
  return 'default'
}

function maskSecret(val?: string) {
  if (!val) return '-'
  if (val.includes('*')) return val
  if (val.length <= 4) return '******'
  return `${val.slice(0, 2)}****${val.slice(-2)}`
}

async function loadStorageList() {
  loadingStorage.value = true
  try {
    const { data } = await request.get<ApiResult<SysStorageConfig[]>>('/admin/storage')
    storageList.value = data.data || []
  } finally {
    loadingStorage.value = false
  }
}

async function loadFileStats() {
  try {
    const { data } = await request.get<ApiResult<FileStatsVO>>('/admin/files/stats')
    if (data.data) {
      fileStats.totalFiles = Number(data.data.totalFiles ?? 0)
      fileStats.totalSizeBytes = Number(data.data.totalSizeBytes ?? 0)
      fileStats.byExt = data.data.byExt || {}
    }
  } catch {
    // ignore stats fetch failure
  }
}

async function loadFiles() {
  loadingFiles.value = true
  try {
    const params: Record<string, unknown> = {
      pageNum: filePage.pageNum,
      pageSize: filePage.pageSize
    }
    if (fileFilter.keyword.trim()) params.keyword = fileFilter.keyword.trim()
    if (fileFilter.bizModule) params.bizModule = fileFilter.bizModule
    if (fileFilter.fileExt.trim()) params.fileExt = fileFilter.fileExt.trim().replace(/^\./, '')
    const { data } = await request.get<ApiResult<PageResult<SysFileRecord>>>('/admin/files', { params })
    fileList.value = data.data?.records || []
    filePage.total = Number(data.data?.total ?? 0)
  } finally {
    loadingFiles.value = false
  }
}

async function loadFilesAndStats() {
  await Promise.all([loadFiles(), loadFileStats()])
}

function resetAndLoadFiles() {
  filePage.pageNum = 1
  loadFiles()
}

function onTabChange(val: TabValue) {
  activeTab.value = String(val) as 'storage' | 'files'
  if (activeTab.value === 'files') {
    loadFilesAndStats()
  } else {
    loadStorageList()
  }
}

function openStorageDrawer(row?: SysStorageConfig) {
  if (row) {
    editingStorageId.value = row.id
    storageForm.name = row.name
    storageForm.provider = row.provider || 'LOCAL'
    storageForm.endpoint = row.endpoint || ''
    storageForm.bucket = row.bucket || ''
    storageForm.region = row.region || ''
    storageForm.accessKey = row.accessKey || ''
    storageForm.secretKey = ''
    storageForm.basePath = row.basePath || ''
    storageForm.publicDomain = row.publicDomain || ''
    storageForm.enabled = row.enabled
    storageForm.remark = row.remark || ''
  } else {
    editingStorageId.value = null
    storageForm.name = ''
    storageForm.provider = 'LOCAL'
    storageForm.endpoint = ''
    storageForm.bucket = ''
    storageForm.region = ''
    storageForm.accessKey = ''
    storageForm.secretKey = ''
    storageForm.basePath = './data/uploads'
    storageForm.publicDomain = ''
    storageForm.enabled = true
    storageForm.remark = ''
  }
  storageDrawerVisible.value = true
}

async function saveStorage() {
  if (!storageForm.name.trim()) {
    MessagePlugin.warning('请填写配置名称')
    return
  }
  savingStorage.value = true
  try {
    const payload: Record<string, unknown> = {
      name: storageForm.name.trim(),
      provider: storageForm.provider,
      endpoint: storageForm.endpoint.trim(),
      bucket: storageForm.bucket.trim(),
      region: storageForm.region.trim(),
      accessKey: storageForm.accessKey.trim(),
      basePath: storageForm.basePath.trim(),
      publicDomain: storageForm.publicDomain.trim(),
      enabled: storageForm.enabled,
      remark: storageForm.remark.trim()
    }
    if (storageForm.secretKey.trim()) {
      payload.secretKey = storageForm.secretKey.trim()
    }
    if (editingStorageId.value) {
      await request.put(`/admin/storage/${editingStorageId.value}`, payload)
      MessagePlugin.success('存储配置已更新')
    } else {
      await request.post('/admin/storage', payload)
      MessagePlugin.success('存储配置已创建')
    }
    storageDrawerVisible.value = false
    await loadStorageList()
  } finally {
    savingStorage.value = false
  }
}

async function setDefaultStorage(row: SysStorageConfig) {
  await request.post(`/admin/storage/${row.id}/set-default`)
  MessagePlugin.success(`已将「${row.name}」设为默认存储引擎`)
  await loadStorageList()
}

async function testStorage(row: SysStorageConfig) {
  testingId.value = row.id
  try {
    const { data } = await request.post<ApiResult<Record<string, unknown> | string>>(`/admin/storage/${row.id}/test`)
    const result = data.data
    if (typeof result === 'object' && result !== null) {
      const ok = result.ok !== false && result.reachable !== false && result.success !== false
      const msg = String(result.message || (ok ? '存储服务连接正常' : '连接测试失败'))
      if (ok) MessagePlugin.success(msg)
      else MessagePlugin.error(msg)
    } else {
      MessagePlugin.success(typeof result === 'string' && result ? result : `存储「${row.name}」连通性正常`)
    }
  } finally {
    testingId.value = null
  }
}

async function deleteStorage(id: number) {
  await request.delete(`/admin/storage/${id}`)
  MessagePlugin.success('存储配置已删除')
  await loadStorageList()
}

function openUploadDrawer() {
  pickedFile.value = null
  uploadBizModule.value = 'SYSTEM'
  uploadDrawerVisible.value = true
}

function triggerFilePicker() {
  fileInputRef.value?.click()
}

function onFilePicked(e: Event) {
  const input = e.target as HTMLInputElement
  pickedFile.value = input.files?.[0] || null
}

async function submitUpload() {
  if (!pickedFile.value) return
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', pickedFile.value)
    formData.append('bizModule', uploadBizModule.value)
    await request.post('/admin/files/upload', formData)
    MessagePlugin.success(`文件「${pickedFile.value.name}」上传成功`)
    uploadDrawerVisible.value = false
    pickedFile.value = null
    if (fileInputRef.value) fileInputRef.value.value = ''
    await loadFilesAndStats()
  } finally {
    uploading.value = false
  }
}

async function downloadFile(row: SysFileRecord) {
  const res = await request.get(`/admin/files/${row.id}/download`, { responseType: 'blob' })
  const blob = new Blob([res.data], { type: 'application/octet-stream' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = row.originalName || `file-${row.id}`
  a.click()
  URL.revokeObjectURL(url)
}

async function deleteFile(id: number) {
  await request.delete(`/admin/files/${id}`)
  MessagePlugin.success('文件记录已删除')
  await loadFilesAndStats()
}

onMounted(async () => {
  await Promise.all([loadStorageList(), loadFileStats()])
})
</script>

<style scoped>
.tab-bar {
  border-bottom: 1px solid var(--ys-border);
  padding-bottom: 8px;
  margin-bottom: 14px;
}

.clean-tabs :deep(.t-tabs__nav-container.t-is-top::after) {
  display: none;
}

.sub-hint {
  font-size: 13px;
  color: var(--ys-ink-secondary);
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.name-with-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.muted-cell {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.masked-key {
  font-size: 12px;
  color: var(--ys-ink-secondary);
}

.op-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.read-only-tag {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.stats-strip {
  display: flex;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
  padding: 12px 16px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  margin-bottom: 14px;
}

.stat-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.stat-label {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.stat-val {
  font-size: 18px;
  font-weight: 700;
  color: var(--ys-ink-primary);
}

.stat-divider {
  width: 1px;
  height: 30px;
  background: var(--ys-border);
}

.ext-cell {
  flex: 1;
  min-width: 180px;
}

.ext-pills {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.ext-pill {
  font-size: 11.5px;
  padding: 1px 7px;
  border-radius: 4px;
  background: var(--ys-bg-surface);
  border: 1px solid var(--ys-border);
  color: var(--ys-ink-secondary);
}

.ext-badge {
  font-size: 11.5px;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  color: var(--ys-ink-primary);
}

.drawer-form {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.form-row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.upload-dropzone {
  width: 100%;
  border: 1px dashed var(--ys-border-strong);
  border-radius: 8px;
  background: var(--ys-bg-subtle);
  padding: 28px 16px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  text-align: center;
  cursor: pointer;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.upload-dropzone:hover {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.hidden-input {
  display: none;
}

.upload-icon {
  color: var(--ys-brand);
}

.picked-info {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 13px;
  color: var(--ys-ink-primary);
}

@media (max-width: 540px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
  .stat-divider {
    display: none;
  }
}
</style>
