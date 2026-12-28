<template>
  <div class="ys-page">
    <t-alert
      v-if="!authStore.isAdmin"
      theme="info"
      message="当前为只读视图，数据字典类型与字典项维护仅限系统管理员操作。"
    />

    <div class="dict-split">
      <aside class="ys-surface-pad dict-type-rail">
        <div class="rail-head">
          <span class="ys-section-title">字典类型</span>
          <t-button
            v-if="authStore.isAdmin"
            v-perm="'sys:dict:edit'"
            size="small"
            variant="text"
            theme="primary"
            @click="openTypeDrawer()"
          >
            <template #icon><AddIcon /></template>
            新增类型
          </t-button>
        </div>

        <t-input
          v-model="typeKeyword"
          clearable
          size="small"
          placeholder="搜索类型名称或编码..."
        >
          <template #prefix-icon><SearchIcon /></template>
        </t-input>

        <t-skeleton
          v-if="loadingTypes && dictTypes.length === 0"
          animation="flashed"
          :row-col="[{ height: '48px' }, { height: '48px' }, { height: '48px' }]"
        />

        <div v-else-if="filteredTypes.length > 0" class="type-list">
          <div
            v-for="item in filteredTypes"
            :key="item.id"
            class="type-item"
            :class="{ active: selectedType?.dictType === item.dictType }"
            @click="selectType(item)"
          >
            <div class="type-item-top">
              <div class="type-name-row">
                <i class="status-dot" :class="item.enabled ? 'on' : 'off'" />
                <span class="type-name" :title="item.dictName">{{ item.dictName }}</span>
                <t-tag v-if="item.isSystem" size="small" variant="outline" theme="default">内置</t-tag>
              </div>
              <div v-if="authStore.isAdmin" class="type-ops" @click.stop>
                <button type="button" class="icon-op" aria-label="编辑类型" @click="openTypeDrawer(item)">
                  <EditIcon size="13px" />
                </button>
                <t-popconfirm
                  v-if="!item.isSystem"
                  :content="`确认删除字典类型「${item.dictName}」及其全部字典项？`"
                  @confirm="deleteType(item)"
                >
                  <button type="button" class="icon-op danger" aria-label="删除类型">
                    <DeleteIcon size="13px" />
                  </button>
                </t-popconfirm>
              </div>
            </div>
            <div class="mono type-code">{{ item.dictType }}</div>
          </div>
        </div>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><CatalogIcon size="20px" /></div>
          <p class="ys-empty-title">暂无字典类型</p>
        </div>
      </aside>

      <section class="ys-surface-pad dict-data-panel">
        <div class="ys-section-head">
          <div class="selected-head">
            <h2 class="ys-section-title">
              {{ selectedType ? selectedType.dictName : '字典项列表' }}
            </h2>
            <span v-if="selectedType" class="mono type-pill">{{ selectedType.dictType }}</span>
          </div>

          <div class="ys-toolbar-group">
            <t-button variant="outline" :disabled="!selectedType" :loading="loadingData" @click="loadDictData">
              <template #icon><RefreshIcon /></template>
              刷新
            </t-button>
            <t-button
              v-if="authStore.isAdmin"
              v-perm="'sys:dict:edit'"
              theme="primary"
              :disabled="!selectedType"
              @click="openDataDrawer()"
            >
              <template #icon><AddIcon /></template>
              新增字典项
            </t-button>
          </div>
        </div>

        <t-skeleton
          v-if="loadingData && dictDataList.length === 0"
          animation="flashed"
          :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }]"
        />

        <div v-else-if="dictDataList.length > 0" class="ys-table-wrap">
          <t-table
            row-key="id"
            :data="dictDataList"
            :columns="dataColumns"
            :loading="loadingData"
            hover
            size="medium"
          >
            <template #dictLabel="{ row }">
              <div class="preview-cell">
                <span>{{ row.dictLabel }}</span>
                <t-tag size="small" variant="light" :theme="safeTagTheme(row.tagTheme)">
                  {{ row.dictLabel }}
                </t-tag>
              </div>
            </template>

            <template #dictValue="{ row }">
              <span class="mono">{{ row.dictValue }}</span>
            </template>

            <template #tagTheme="{ row }">
              <span class="mono muted-cell">{{ row.tagTheme || 'default' }}</span>
            </template>

            <template #sortOrder="{ row }">
              <span class="tabular-nums">{{ row.sortOrder ?? 0 }}</span>
            </template>

            <template #enabled="{ row }">
              <t-tag size="small" variant="light" :theme="row.enabled ? 'success' : 'default'">
                {{ row.enabled ? '启用' : '停用' }}
              </t-tag>
            </template>

            <template #op="{ row }">
              <div v-if="authStore.isAdmin" class="op-actions">
                <t-link theme="primary" hover="color" @click="openDataDrawer(row)">编辑</t-link>
                <t-popconfirm :content="`确认删除字典项「${row.dictLabel}」？`" @confirm="deleteData(row.id)">
                  <t-link theme="danger" hover="color">删除</t-link>
                </t-popconfirm>
              </div>
              <span v-else class="read-only-tag">只读</span>
            </template>
          </t-table>
        </div>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><CatalogIcon size="20px" /></div>
          <p class="ys-empty-title">{{ selectedType ? '该字典类型下暂无字典项' : '请选择左侧字典类型' }}</p>
          <p class="ys-empty-desc">配置业务枚举标签、编码值与展示主题色，供系统下拉选项与状态标签统一引用。</p>
        </div>
      </section>
    </div>

    <t-dialog
      v-model:visible="typeDrawerVisible"
      :header="editingTypeId ? '编辑字典类型' : '新增字典类型'"
      width="520px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="字典名称">
          <t-input v-model="typeForm.dictName" placeholder="如 审批业务类型" />
        </t-form-item>
        <t-form-item label="类型编码">
          <t-input
            v-model="typeForm.dictType"
            :disabled="editingTypeSystem"
            placeholder="小写下划线编码，如 oa_biz_type"
          />
        </t-form-item>
        <t-form-item label="启用状态">
          <t-switch v-model="typeForm.enabled" />
        </t-form-item>
        <t-form-item label="备注">
          <t-textarea v-model="typeForm.remark" :autosize="{ minRows: 2, maxRows: 4 }" placeholder="用途说明" />
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="typeDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingType" @click="saveType">保存</t-button>
        </div>
      </template>
    </t-dialog>

    <t-dialog
      v-model:visible="dataDrawerVisible"
      :header="editingDataId ? '编辑字典项' : '新增字典项'"
      width="540px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="所属字典类型">
          <t-input :model-value="dataForm.dictType" disabled />
        </t-form-item>
        <div class="form-row-2">
          <t-form-item label="展示标签 (Label)">
            <t-input v-model="dataForm.dictLabel" placeholder="如 高风险" />
          </t-form-item>
          <t-form-item label="枚举键值 (Value)">
            <t-input v-model="dataForm.dictValue" placeholder="如 HIGH" />
          </t-form-item>
        </div>
        <div class="form-row-2">
          <t-form-item label="标签主题色">
            <t-select v-model="dataForm.tagTheme">
              <t-option value="default" label="默认 (default)" />
              <t-option value="primary" label="品牌蓝 (primary)" />
              <t-option value="success" label="成功绿 (success)" />
              <t-option value="warning" label="预警黄 (warning)" />
              <t-option value="danger" label="危险红 (danger)" />
            </t-select>
          </t-form-item>
          <t-form-item label="排序权重">
            <t-input-number v-model="dataForm.sortOrder" theme="normal" :min="0" :max="999" style="width: 100%" />
          </t-form-item>
        </div>
        <t-form-item label="实时样式预览">
          <t-tag variant="light" :theme="safeTagTheme(dataForm.tagTheme)">
            {{ dataForm.dictLabel || '示例标签' }}
          </t-tag>
        </t-form-item>
        <t-form-item label="启用状态">
          <t-switch v-model="dataForm.enabled" />
        </t-form-item>
        <t-form-item label="备注">
          <t-textarea v-model="dataForm.remark" :autosize="{ minRows: 2, maxRows: 4 }" placeholder="补充说明" />
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="dataDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingData" @click="saveData">保存</t-button>
        </div>
      </template>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import { AddIcon, CatalogIcon, DeleteIcon, EditIcon, RefreshIcon, SearchIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { SysDictData, SysDictType } from '@/types/api'

const authStore = useAuthStore()

const loadingTypes = ref(false)
const loadingData = ref(false)
const dictTypes = ref<SysDictType[]>([])
const dictDataList = ref<SysDictData[]>([])
const typeKeyword = ref('')
const selectedType = ref<SysDictType | null>(null)

const typeDrawerVisible = ref(false)
const editingTypeId = ref<number | null>(null)
const editingTypeSystem = ref(false)
const savingType = ref(false)
const typeForm = reactive({
  dictName: '',
  dictType: '',
  enabled: true,
  remark: ''
})

const dataDrawerVisible = ref(false)
const editingDataId = ref<number | null>(null)
const savingData = ref(false)
const dataForm = reactive({
  dictType: '',
  dictLabel: '',
  dictValue: '',
  tagTheme: 'default',
  sortOrder: 0,
  enabled: true,
  remark: ''
})

const dataColumns: PrimaryTableCol<SysDictData>[] = [
  { colKey: 'dictLabel', title: '字典标签 / 预览', minWidth: 190, ellipsis: true },
  { colKey: 'dictValue', title: '字典键值', width: 148, ellipsis: true },
  { colKey: 'tagTheme', title: '主题色', width: 100 },
  { colKey: 'sortOrder', title: '排序', width: 76, align: 'right' },
  { colKey: 'enabled', title: '状态', width: 80 },
  { colKey: 'remark', title: '备注', minWidth: 140, ellipsis: true },
  { colKey: 'op', title: '操作', width: 120, fixed: 'right' }
]

const filteredTypes = computed(() => {
  const q = typeKeyword.value.trim().toLowerCase()
  if (!q) return dictTypes.value
  return dictTypes.value.filter(
    (t) => t.dictName.toLowerCase().includes(q) || t.dictType.toLowerCase().includes(q)
  )
})

function safeTagTheme(theme?: string): 'default' | 'primary' | 'success' | 'warning' | 'danger' {
  if (theme === 'primary' || theme === 'success' || theme === 'warning' || theme === 'danger') {
    return theme
  }
  return 'default'
}

async function loadTypes() {
  loadingTypes.value = true
  try {
    const { data } = await request.get<ApiResult<SysDictType[]>>('/admin/dicts/types')
    dictTypes.value = data.data || []
    if (selectedType.value) {
      const refreshed = dictTypes.value.find((t) => t.id === selectedType.value?.id)
      selectedType.value = refreshed || dictTypes.value[0] || null
    } else if (dictTypes.value.length > 0) {
      selectedType.value = dictTypes.value[0]
    }
    if (selectedType.value) {
      await loadDictData()
    } else {
      dictDataList.value = []
    }
  } finally {
    loadingTypes.value = false
  }
}

async function loadDictData() {
  if (!selectedType.value) return
  loadingData.value = true
  try {
    const { data } = await request.get<ApiResult<SysDictData[]>>(
      `/admin/dicts/data/${encodeURIComponent(selectedType.value.dictType)}`
    )
    dictDataList.value = data.data || []
  } finally {
    loadingData.value = false
  }
}

function selectType(item: SysDictType) {
  selectedType.value = item
  loadDictData()
}

function openTypeDrawer(row?: SysDictType) {
  if (row) {
    editingTypeId.value = row.id
    editingTypeSystem.value = Boolean(row.isSystem)
    typeForm.dictName = row.dictName
    typeForm.dictType = row.dictType
    typeForm.enabled = row.enabled
    typeForm.remark = row.remark || ''
  } else {
    editingTypeId.value = null
    editingTypeSystem.value = false
    typeForm.dictName = ''
    typeForm.dictType = ''
    typeForm.enabled = true
    typeForm.remark = ''
  }
  typeDrawerVisible.value = true
}

async function saveType() {
  if (!typeForm.dictName.trim() || !typeForm.dictType.trim()) {
    MessagePlugin.warning('请填写字典名称和类型编码')
    return
  }
  savingType.value = true
  try {
    const payload = {
      dictName: typeForm.dictName.trim(),
      dictType: typeForm.dictType.trim(),
      enabled: typeForm.enabled,
      remark: typeForm.remark.trim()
    }
    if (editingTypeId.value) {
      await request.put(`/admin/dicts/types/${editingTypeId.value}`, payload)
      MessagePlugin.success('字典类型已更新')
    } else {
      await request.post('/admin/dicts/types', payload)
      MessagePlugin.success('字典类型已创建')
    }
    typeDrawerVisible.value = false
    await loadTypes()
  } finally {
    savingType.value = false
  }
}

async function deleteType(item: SysDictType) {
  await request.delete(`/admin/dicts/types/${item.id}`)
  MessagePlugin.success('字典类型已删除')
  if (selectedType.value?.id === item.id) {
    selectedType.value = null
  }
  await loadTypes()
}

function openDataDrawer(row?: SysDictData) {
  if (!selectedType.value) return
  if (row) {
    editingDataId.value = row.id
    dataForm.dictType = row.dictType
    dataForm.dictLabel = row.dictLabel
    dataForm.dictValue = row.dictValue
    dataForm.tagTheme = row.tagTheme || 'default'
    dataForm.sortOrder = row.sortOrder ?? 0
    dataForm.enabled = row.enabled
    dataForm.remark = row.remark || ''
  } else {
    editingDataId.value = null
    dataForm.dictType = selectedType.value.dictType
    dataForm.dictLabel = ''
    dataForm.dictValue = ''
    dataForm.tagTheme = 'default'
    dataForm.sortOrder = dictDataList.value.length + 1
    dataForm.enabled = true
    dataForm.remark = ''
  }
  dataDrawerVisible.value = true
}

async function saveData() {
  if (!dataForm.dictLabel.trim() || !dataForm.dictValue.trim()) {
    MessagePlugin.warning('请填写字典标签和字典键值')
    return
  }
  savingData.value = true
  try {
    const payload = {
      dictType: dataForm.dictType,
      dictLabel: dataForm.dictLabel.trim(),
      dictValue: dataForm.dictValue.trim(),
      tagTheme: dataForm.tagTheme,
      sortOrder: dataForm.sortOrder,
      enabled: dataForm.enabled,
      remark: dataForm.remark.trim()
    }
    if (editingDataId.value) {
      await request.put(`/admin/dicts/data/${editingDataId.value}`, payload)
      MessagePlugin.success('字典项已更新')
    } else {
      await request.post('/admin/dicts/data', payload)
      MessagePlugin.success('字典项已新增')
    }
    dataDrawerVisible.value = false
    await loadDictData()
  } finally {
    savingData.value = false
  }
}

async function deleteData(id: number) {
  await request.delete(`/admin/dicts/data/${id}`)
  MessagePlugin.success('字典项已删除')
  await loadDictData()
}

onMounted(loadTypes)
</script>

<style scoped>
.dict-split {
  display: grid;
  grid-template-columns: 320px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.dict-type-rail {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.type-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: calc(100vh - 250px);
  overflow-y: auto;
}

.type-item {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 10px 12px;
  cursor: pointer;
  background: var(--ys-bg-surface);
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.type-item:hover {
  border-color: var(--ys-border-strong);
  background: var(--ys-bg-subtle);
}

.type-item.active {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.type-item-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-bottom: 4px;
}

.type-name-row {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  flex-shrink: 0;
}

.status-dot.on {
  background: var(--ys-success);
}

.status-dot.off {
  background: var(--ys-ink-muted);
}

.type-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.type-code {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.type-ops {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  opacity: 0;
  transition: opacity var(--ys-transition);
}

.type-item:hover .type-ops,
.type-item:focus-within .type-ops {
  opacity: 1;
}

.icon-op {
  width: 22px;
  height: 22px;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--ys-ink-secondary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.icon-op:hover {
  background: rgba(0, 82, 217, 0.08);
  color: var(--ys-brand);
}

.icon-op.danger:hover {
  color: var(--ys-danger);
}

.dict-data-panel {
  min-width: 0;
}

.selected-head {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.type-pill {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 4px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  color: var(--ys-ink-secondary);
}

.preview-cell {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.muted-cell {
  font-size: 12px;
  color: var(--ys-ink-muted);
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

@media (max-width: 900px) {
  .dict-split {
    grid-template-columns: 1fr;
  }
  .type-list {
    max-height: 240px;
  }
}

@media (max-width: 540px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
