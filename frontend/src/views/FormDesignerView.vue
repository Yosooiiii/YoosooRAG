<template>
  <div class="fd-shell">
    <header class="fd-topbar">
      <div class="fd-topbar-left">
        <t-select
          v-model="selectedTemplateId"
          size="small"
          style="width: 240px"
          placeholder="选择已保存的动态表单"
          @change="onSelectTemplate"
        >
          <t-option v-for="t in templates" :key="t.id" :value="t.id" :label="`${t.name} (v${t.version})`" />
        </t-select>
        <t-button size="small" variant="outline" @click="createBlankForm">
          <template #icon><AddIcon /></template>
          新建表单
        </t-button>
        <t-tag v-if="formMeta.id" size="small" variant="light" theme="primary">
          编码：{{ formMeta.formCode }}
        </t-tag>
      </div>

      <div class="fd-topbar-right">
        <t-button size="small" variant="outline" @click="previewMode = !previewMode">
          {{ previewMode ? '返回编辑模式' : '实时预览表单' }}
        </t-button>
        <t-popconfirm v-if="formMeta.id" content="确认删除该动态表单模板？" @confirm="deleteCurrentForm">
          <t-button size="small" theme="danger" variant="outline">删除</t-button>
        </t-popconfirm>
        <t-button size="small" theme="primary" :loading="saving" @click="saveForm">
          <template #icon><SaveIcon /></template>
          保存表单
        </t-button>
      </div>
    </header>

    <div class="fd-body">
      <aside class="fd-palette">
        <div class="fd-panel-title">表单控件库（拖拽或点击添加）</div>
        <div class="fd-widget-list">
          <div
            v-for="w in widgetPalette"
            :key="w.type"
            class="fd-widget-item"
            draggable="true"
            @dragstart="onPaletteDragStart($event, w.type)"
            @click="appendField(w.type)"
          >
            <span class="fd-widget-badge">{{ w.badge }}</span>
            <div class="fd-widget-info">
              <strong>{{ w.label }}</strong>
              <span>{{ w.desc }}</span>
            </div>
          </div>
        </div>

        <div class="fd-panel-title" style="margin-top: 16px">表单基础设置</div>
        <t-form label-align="top" size="small" class="fd-meta-form">
          <t-form-item label="表单名称">
            <t-input v-model="formMeta.name" placeholder="如 固定资产领用申请表" />
          </t-form-item>
          <t-form-item label="绑定 Flowable 流程">
            <t-select v-model="formMeta.processKey" placeholder="选择关联审批流">
              <t-option v-for="p in processes" :key="p.id" :value="p.key" :label="`${p.name} (${p.key})`" />
            </t-select>
          </t-form-item>
          <t-form-item label="用途说明">
            <t-textarea v-model="formMeta.description" :autosize="{ minRows: 2, maxRows: 3 }" />
          </t-form-item>
          <t-form-item label="启用状态">
            <t-switch v-model="formMeta.enabled" />
          </t-form-item>
        </t-form>
      </aside>

      <main
        class="fd-canvas-wrap"
        @dragover.prevent
        @drop="onCanvasDrop"
      >
        <div class="fd-canvas-card">
          <div class="fd-canvas-head">
            <h3>{{ formMeta.name || '未命名动态表单' }}</h3>
            <p>{{ formMeta.description || '从左侧拖拽控件到此处，自由编排 OA 审批表单字段与布局。' }}</p>
          </div>

          <div v-if="fields.length === 0" class="fd-empty-drop">
            将左侧控件拖放到这里，或点击控件快速添加字段
          </div>

          <div v-else class="fd-grid">
            <div
              v-for="(field, idx) in fields"
              :key="field.key + '-' + idx"
              class="fd-field-item"
              :class="[
                field.width === 'half' ? 'is-half' : 'is-full',
                { 'is-selected': !previewMode && selectedIndex === idx }
              ]"
              :draggable="!previewMode"
              @dragstart="onFieldDragStart(idx)"
              @dragover.prevent
              @drop.stop="onFieldDrop(idx)"
              @click="!previewMode && (selectedIndex = idx)"
            >
              <div class="fd-field-label">
                <span>
                  <em v-if="field.required" class="fd-req">*</em>
                  {{ field.label }}
                </span>
                <div v-if="!previewMode" class="fd-field-ops" @click.stop>
                  <button type="button" title="上移" :disabled="idx === 0" @click="moveField(idx, -1)">↑</button>
                  <button type="button" title="下移" :disabled="idx === fields.length - 1" @click="moveField(idx, 1)">↓</button>
                  <button type="button" title="复制" @click="duplicateField(idx)">复制</button>
                  <button type="button" class="danger" title="删除" @click="removeField(idx)">删除</button>
                </div>
              </div>

              <t-input
                v-if="field.type === 'input'"
                v-model="previewValues[field.key]"
                :placeholder="field.placeholder || '请输入'"
                :disabled="!previewMode"
              />
              <t-textarea
                v-else-if="field.type === 'textarea'"
                v-model="previewValues[field.key]"
                :placeholder="field.placeholder || '请输入详细说明'"
                :autosize="{ minRows: 2, maxRows: 4 }"
                :disabled="!previewMode"
              />
              <t-input-number
                v-else-if="field.type === 'number'"
                v-model="previewValues[field.key]"
                theme="normal"
                :min="field.min ?? 0"
                :max="field.max ?? 99999999"
                style="width: 100%"
                :disabled="!previewMode"
              />
              <t-select
                v-else-if="field.type === 'select'"
                v-model="previewValues[field.key]"
                :placeholder="field.placeholder || '请选择'"
                :disabled="!previewMode"
              >
                <t-option v-for="opt in field.options || []" :key="opt" :value="opt" :label="opt" />
              </t-select>
              <t-radio-group
                v-else-if="field.type === 'radio'"
                v-model="previewValues[field.key]"
                :disabled="!previewMode"
              >
                <t-radio v-for="opt in field.options || []" :key="opt" :value="opt">{{ opt }}</t-radio>
              </t-radio-group>
              <t-date-picker
                v-else-if="field.type === 'date'"
                v-model="previewValues[field.key]"
                style="width: 100%"
                :disabled="!previewMode"
              />
              <t-switch
                v-else-if="field.type === 'switch'"
                v-model="previewValues[field.key]"
                :disabled="!previewMode"
              />

              <div v-if="!previewMode" class="fd-field-meta">
                <span>变量名：<code>form_{{ field.key }}</code></span>
                <span>类型：{{ field.type }}</span>
              </div>
            </div>
          </div>
        </div>
      </main>

      <aside class="fd-inspector">
        <div class="fd-panel-title">字段属性配置</div>
        <template v-if="selectedField">
          <t-form label-align="top" size="small">
            <t-form-item label="字段标题 (Label)">
              <t-input v-model="selectedField.label" />
            </t-form-item>
            <t-form-item label="字段标识 (Key，Flowable 变量为 form_<key>)">
              <t-input v-model="selectedField.key" />
            </t-form-item>
            <t-form-item label="布局宽度">
              <t-radio-group v-model="selectedField.width" variant="default-filled" size="small">
                <t-radio-button value="half">半行 (50%)</t-radio-button>
                <t-radio-button value="full">整行 (100%)</t-radio-button>
              </t-radio-group>
            </t-form-item>
            <t-form-item label="是否必填">
              <t-switch v-model="selectedField.required" />
            </t-form-item>
            <t-form-item v-if="['input', 'textarea', 'select'].includes(selectedField.type)" label="占位提示">
              <t-input v-model="selectedField.placeholder" />
            </t-form-item>
            <t-form-item v-if="['select', 'radio'].includes(selectedField.type)" label="选项列表（每行一个选项）">
              <t-textarea
                :value="(selectedField.options || []).join('\n')"
                :autosize="{ minRows: 3, maxRows: 6 }"
                @change="(v: any) => (selectedField!.options = String(v).split('\n').map(s => s.trim()).filter(Boolean))"
              />
            </t-form-item>
            <div v-if="selectedField.type === 'number'" class="fd-row-2">
              <t-form-item label="最小值">
                <t-input-number v-model="selectedField.min" theme="normal" style="width: 100%" />
              </t-form-item>
              <t-form-item label="最大值">
                <t-input-number v-model="selectedField.max" theme="normal" style="width: 100%" />
              </t-form-item>
            </div>
          </t-form>
        </template>
        <div v-else class="fd-inspector-empty">
          在中间画布点击任意字段即可编辑属性
        </div>
      </aside>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin } from 'tdesign-vue-next'
import { AddIcon, SaveIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import type { ProcessDefinitionVO } from '@/types/api'

export interface FormFieldSchema {
  key: string
  label: string
  type: 'input' | 'textarea' | 'number' | 'select' | 'radio' | 'date' | 'switch'
  required: boolean
  placeholder?: string
  options?: string[]
  defaultValue?: any
  width: 'half' | 'full'
  min?: number
  max?: number
}

interface OaFormTemplate {
  id: number
  formCode: string
  name: string
  bizType: string
  processKey: string
  description?: string
  schemaJson: string
  enabled: boolean
  version: number
}

const widgetPalette: { type: FormFieldSchema['type']; label: string; desc: string; badge: string }[] = [
  { type: 'input', label: '单行文本', desc: '名称、编号、地点等', badge: 'Aa' },
  { type: 'textarea', label: '多行文本', desc: '事由、交付物、备注', badge: '¶' },
  { type: 'number', label: '数字 / 金额', desc: '支持 Flowable 网关路由', badge: '123' },
  { type: 'select', label: '下拉选择', desc: '预置多选项下拉菜单', badge: '▾' },
  { type: 'radio', label: '单选框组', desc: '直观平铺单选切换', badge: '◉' },
  { type: 'date', label: '日期选择', desc: '交付日、加班日等', badge: '📅' },
  { type: 'switch', label: '开关项', desc: '是/否布尔标记', badge: '⏻' }
]

const templates = ref<OaFormTemplate[]>([])
const processes = ref<ProcessDefinitionVO[]>([])
const selectedTemplateId = ref<number | undefined>(undefined)
const previewMode = ref(false)
const saving = ref(false)
const fields = ref<FormFieldSchema[]>([])
const selectedIndex = ref<number>(-1)
const previewValues = reactive<Record<string, any>>({})

const formMeta = reactive({
  id: null as number | null,
  formCode: '',
  name: '自定义业务审批表单',
  bizType: 'CUSTOM',
  processKey: 'expenseApprovalProcess',
  description: '',
  enabled: true
})

let dragSourceType: FormFieldSchema['type'] | null = null
let dragFieldIndex: number | null = null

const selectedField = computed(() =>
  selectedIndex.value >= 0 && selectedIndex.value < fields.value.length ? fields.value[selectedIndex.value] : null
)

function buildField(type: FormFieldSchema['type']): FormFieldSchema {
  const seq = fields.value.length + 1
  const labelMap: Record<FormFieldSchema['type'], string> = {
    input: '文本字段',
    textarea: '说明事项',
    number: '数值金额',
    select: '下拉选项',
    radio: '单选类别',
    date: '业务日期',
    switch: '是否加急'
  }
  return {
    key: `${type}_${seq}`,
    label: `${labelMap[type]} ${seq}`,
    type,
    required: type !== 'switch',
    placeholder: '',
    options: type === 'select' || type === 'radio' ? ['选项一', '选项二', '选项三'] : undefined,
    width: type === 'textarea' || type === 'radio' ? 'full' : 'half',
    min: type === 'number' ? 0 : undefined
  }
}

function appendField(type: FormFieldSchema['type']) {
  fields.value.push(buildField(type))
  selectedIndex.value = fields.value.length - 1
}

function onPaletteDragStart(e: DragEvent, type: FormFieldSchema['type']) {
  dragSourceType = type
  dragFieldIndex = null
  e.dataTransfer?.setData('text/plain', type)
}

function onFieldDragStart(idx: number) {
  dragFieldIndex = idx
  dragSourceType = null
}

function onCanvasDrop() {
  if (dragSourceType) {
    appendField(dragSourceType)
    dragSourceType = null
  }
}

function onFieldDrop(targetIdx: number) {
  if (dragSourceType) {
    fields.value.splice(targetIdx, 0, buildField(dragSourceType))
    selectedIndex.value = targetIdx
    dragSourceType = null
    return
  }
  if (dragFieldIndex !== null && dragFieldIndex !== targetIdx) {
    const [moved] = fields.value.splice(dragFieldIndex, 1)
    fields.value.splice(targetIdx, 0, moved)
    selectedIndex.value = targetIdx
    dragFieldIndex = null
  }
}

function moveField(idx: number, delta: number) {
  const target = idx + delta
  if (target < 0 || target >= fields.value.length) return
  const [item] = fields.value.splice(idx, 1)
  fields.value.splice(target, 0, item)
  selectedIndex.value = target
}

function duplicateField(idx: number) {
  const src = fields.value[idx]
  const copy: FormFieldSchema = JSON.parse(JSON.stringify(src))
  copy.key = `${src.key}_copy`
  copy.label = `${src.label}（副本）`
  fields.value.splice(idx + 1, 0, copy)
  selectedIndex.value = idx + 1
}

function removeField(idx: number) {
  fields.value.splice(idx, 1)
  if (selectedIndex.value >= fields.value.length) {
    selectedIndex.value = fields.value.length - 1
  }
}

function createBlankForm() {
  selectedTemplateId.value = undefined
  formMeta.id = null
  formMeta.formCode = ''
  formMeta.name = '新建动态审批表'
  formMeta.bizType = 'CUSTOM'
  formMeta.processKey = processes.value[0]?.key || 'expenseApprovalProcess'
  formMeta.description = ''
  formMeta.enabled = true
  fields.value = [buildField('input'), buildField('number'), buildField('textarea')]
  selectedIndex.value = 0
}

function applyTemplate(tpl: OaFormTemplate) {
  formMeta.id = tpl.id
  formMeta.formCode = tpl.formCode
  formMeta.name = tpl.name
  formMeta.bizType = tpl.bizType || 'CUSTOM'
  formMeta.processKey = tpl.processKey || 'expenseApprovalProcess'
  formMeta.description = tpl.description || ''
  formMeta.enabled = tpl.enabled
  try {
    const parsed = JSON.parse(tpl.schemaJson)
    fields.value = Array.isArray(parsed) ? parsed : []
  } catch {
    fields.value = []
  }
  selectedIndex.value = fields.value.length > 0 ? 0 : -1
}

function onSelectTemplate(val: any) {
  const found = templates.value.find((t) => t.id === val)
  if (found) applyTemplate(found)
}

async function loadData() {
  const [tplRes, procRes] = await Promise.all([
    request.get<ApiResult<OaFormTemplate[]>>('/oa/forms'),
    request.get<ApiResult<ProcessDefinitionVO[]>>('/oa/processes')
  ])
  templates.value = tplRes.data.data || []
  processes.value = procRes.data.data || []
  if (templates.value.length > 0 && !formMeta.id) {
    selectedTemplateId.value = templates.value[0].id
    applyTemplate(templates.value[0])
  }
}

async function saveForm() {
  if (!formMeta.name.trim()) {
    MessagePlugin.warning('请填写表单名称')
    return
  }
  if (fields.value.length === 0) {
    MessagePlugin.warning('请至少添加一个表单字段')
    return
  }
  saving.value = true
  try {
    const payload = {
      formCode: formMeta.formCode || undefined,
      name: formMeta.name.trim(),
      bizType: formMeta.bizType || 'CUSTOM',
      processKey: formMeta.processKey,
      description: formMeta.description,
      schemaJson: JSON.stringify(fields.value),
      enabled: formMeta.enabled
    }
    const res = formMeta.id
      ? await request.put<ApiResult<OaFormTemplate>>(`/oa/forms/${formMeta.id}`, payload)
      : await request.post<ApiResult<OaFormTemplate>>('/oa/forms', payload)
    MessagePlugin.success('动态表单已保存，员工可在「OA 审批中心 → 动态表单」中立即发起')
    await loadData()
    if (res.data.data) {
      selectedTemplateId.value = res.data.data.id
      applyTemplate(res.data.data)
    }
  } finally {
    saving.value = false
  }
}

async function deleteCurrentForm() {
  if (!formMeta.id) return
  await request.delete(`/oa/forms/${formMeta.id}`)
  MessagePlugin.success('表单模板已删除')
  formMeta.id = null
  selectedTemplateId.value = undefined
  await loadData()
}

onMounted(loadData)
</script>

<style scoped>
.fd-shell {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 56px);
  background: #f1f5f9;
}

.fd-topbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 16px;
  background: #ffffff;
  border-bottom: 1px solid #e2e8f0;
  gap: 12px;
}

.fd-topbar-left,
.fd-topbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.fd-body {
  flex: 1;
  display: grid;
  grid-template-columns: 270px 1fr 290px;
  overflow: hidden;
}

.fd-palette,
.fd-inspector {
  background: #ffffff;
  padding: 14px;
  overflow-y: auto;
}

.fd-palette {
  border-right: 1px solid #e2e8f0;
}

.fd-inspector {
  border-left: 1px solid #e2e8f0;
}

.fd-panel-title {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  margin-bottom: 10px;
}

.fd-widget-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.fd-widget-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #f8fafc;
  cursor: grab;
  transition: all 0.15s ease;
}

.fd-widget-item:hover {
  border-color: #0052d9;
  background: #eff6ff;
}

.fd-widget-badge {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  background: #dbeafe;
  color: #1d4ed8;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
}

.fd-widget-info {
  display: flex;
  flex-direction: column;
}

.fd-widget-info strong {
  font-size: 13px;
  color: #0f172a;
}

.fd-widget-info span {
  font-size: 11px;
  color: #64748b;
}

.fd-canvas-wrap {
  padding: 20px;
  overflow-y: auto;
  display: flex;
  justify-content: center;
  align-items: flex-start;
}

.fd-canvas-card {
  width: 100%;
  max-width: 780px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  padding: 24px;
  box-shadow: 0 4px 16px rgba(15, 23, 42, 0.04);
}

.fd-canvas-head h3 {
  margin: 0;
  font-size: 18px;
  color: #0f172a;
}

.fd-canvas-head p {
  margin: 4px 0 18px;
  font-size: 12px;
  color: #64748b;
}

.fd-empty-drop {
  border: 2px dashed #cbd5e1;
  border-radius: 10px;
  padding: 48px 16px;
  text-align: center;
  color: #64748b;
  font-size: 13px;
}

.fd-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.fd-field-item {
  padding: 12px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  background: #ffffff;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.fd-field-item.is-full {
  grid-column: span 2;
}

.fd-field-item.is-selected {
  border-color: #0052d9;
  box-shadow: 0 0 0 2px rgba(0, 82, 217, 0.12);
}

.fd-field-label {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  font-size: 13px;
  font-weight: 500;
  color: #1e293b;
}

.fd-req {
  color: #dc2626;
  font-style: normal;
  margin-right: 3px;
}

.fd-field-ops {
  display: flex;
  gap: 4px;
}

.fd-field-ops button {
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  color: #475569;
  font-size: 11px;
  padding: 2px 6px;
  border-radius: 4px;
  cursor: pointer;
}

.fd-field-ops button.danger {
  color: #dc2626;
}

.fd-field-meta {
  display: flex;
  justify-content: space-between;
  margin-top: 6px;
  font-size: 11px;
  color: #94a3b8;
}

.fd-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.fd-inspector-empty {
  color: #94a3b8;
  font-size: 12px;
  text-align: center;
  padding: 32px 12px;
}
</style>
