<template>
  <div class="studio-shell">
    <aside class="ys-surface draft-rail">
      <div class="rail-head">
        <span class="rail-title">公文草稿箱</span>
        <t-button size="small" theme="primary" @click="createBlankDraft">
          <template #icon><AddIcon /></template>
          新建
        </t-button>
      </div>

      <div class="draft-list">
        <t-skeleton v-if="loadingDrafts" animation="flashed" :row-col="[{ height: '54px' }, { height: '54px' }, { height: '54px' }]" />
        <template v-else-if="drafts.length > 0">
          <div
            v-for="item in drafts"
            :key="item.id"
            class="draft-row"
            :class="{ active: activeDraftId === item.id }"
            @click="selectDraft(item)"
          >
            <div class="draft-row-top">
              <span class="draft-row-title">{{ item.title }}</span>
              <t-popconfirm content="确认删除该公文草稿？" @confirm="deleteDraft(item.id)">
                <t-button size="small" variant="text" theme="danger" shape="square" class="draft-del-btn" @click.stop>
                  <template #icon><DeleteIcon size="13px" /></template>
                </t-button>
              </t-popconfirm>
            </div>
            <div class="draft-row-meta">
              <t-tag size="small" variant="light">{{ docTypeLabel(item.docType) }}</t-tag>
              <t-tag
                size="small"
                variant="light"
                :theme="item.status === 'PUBLISHED_TO_KB' ? 'success' : 'default'"
              >
                {{ item.status === 'PUBLISHED_TO_KB' ? '已入库' : '草稿' }}
              </t-tag>
              <span class="mono draft-time">{{ formatDateTime(item.updatedAt || item.createdAt) }}</span>
            </div>
          </div>
        </template>
        <div v-else class="rail-empty">
          暂无公文草稿，可点击「AI 智能起草」按公司制度一键生成规范公文。
        </div>
      </div>
    </aside>

    <section class="ys-surface studio-main">
      <div class="studio-topbar">
        <div class="studio-meta-inputs">
          <t-select v-model="editor.docType" size="medium" style="width: 132px; flex-shrink: 0">
            <t-option value="NOTICE" label="通知公告" />
            <t-option value="REPORT" label="请示报告" />
            <t-option value="POLICY" label="规章制度" />
            <t-option value="CONTRACT" label="合同文本" />
          </t-select>
          <t-input v-model="editor.title" placeholder="请输入公文或制度标题..." class="title-input" />
        </div>

        <div class="studio-actions">
          <t-radio-group v-model="viewMode" variant="default-filled" size="small">
            <t-radio-button value="split">分屏</t-radio-button>
            <t-radio-button value="edit">编辑</t-radio-button>
            <t-radio-button value="preview">预览</t-radio-button>
          </t-radio-group>

          <t-button size="small" variant="outline" theme="primary" @click="openGenerateDrawer">
            <template #icon><Edit1Icon /></template>
            AI 智能起草
          </t-button>

          <t-button size="small" variant="outline" :loading="reviewing" @click="runComplianceReview">
            <template #icon><SecuredIcon /></template>
            AI 合规审查
          </t-button>

          <t-button size="small" variant="outline" :loading="saving" @click="saveCurrentDraft">
            <template #icon><SaveIcon /></template>
            保存草稿
          </t-button>

          <t-button size="small" variant="outline" @click="transferToApproval">
            <template #icon><TaskCheckedIcon /></template>
            转发起 OA 审批
          </t-button>

          <t-button size="small" theme="primary" @click="openPublishDrawer">
            <template #icon><UploadIcon /></template>
            发布至知识库
          </t-button>
        </div>
      </div>

      <div v-if="lastReviewReport" class="review-banner">
        <div class="review-banner-left">
          <SecuredIcon size="15px" class="banner-icon" />
          <span>当前文档已生成 AI 合规审查报告</span>
        </div>
        <t-button size="small" variant="text" theme="primary" @click="reviewDrawerVisible = true">
          查看审查报告
        </t-button>
      </div>

      <div class="editor-workspace" :class="`mode-${viewMode}`">
        <div v-if="viewMode !== 'preview'" class="editor-pane">
          <div class="pane-head">
            <span>Markdown 正文编辑</span>
            <span class="tabular-nums pane-stat">{{ editor.content.length }} 字符</span>
          </div>
          <textarea
            v-model="editor.content"
            class="md-editor-area"
            placeholder="在此编写或使用「AI 智能起草」生成规范公文、规章制度或合同条款（支持 Markdown 语法）..."
          />
        </div>

        <div v-if="viewMode !== 'edit'" class="preview-pane">
          <div class="pane-head">
            <span>排版预览</span>
            <t-button size="small" variant="text" @click="copyMarkdown">
              <template #icon><CopyIcon size="13px" /></template>
              复制正文
            </t-button>
          </div>
          <div class="preview-scroll">
            <div v-if="editor.content.trim()" class="md-prose" v-html="renderedPreview" />
            <div v-else class="ys-empty">
              <div class="ys-empty-icon"><FileEditIcon size="20px" /></div>
              <p class="ys-empty-title">暂无正文内容</p>
              <p class="ys-empty-desc">在左侧输入 Markdown 内容，或点击顶部「AI 智能起草」自动对照公司制度起草正式文稿。</p>
            </div>
          </div>
        </div>
      </div>

      <div class="revise-bar">
        <div class="revise-top-row">
          <div class="revise-chips">
            <span class="revise-label">AI 按需修改</span>
            <button
              v-for="chip in revisePresets"
              :key="chip"
              type="button"
              class="revise-chip"
              :disabled="revising || !editor.content.trim()"
              @click="applyRevisePreset(chip)"
            >
              {{ chip }}
            </button>
          </div>
          <div class="revise-meta-ops">
            <span v-if="revisionHistory.length > 0" class="revise-ctx-tag tabular-nums">
              已携带最近 {{ Math.min(revisionHistory.length, 6) }} 轮修订上下文
            </span>
            <t-button
              v-if="contentUndoStack.length > 0"
              size="small"
              variant="text"
              theme="warning"
              @click="undoRevision"
            >
              <template #icon><RollbackIcon size="13px" /></template>
              撤销上一版 ({{ contentUndoStack.length }})
            </t-button>
          </div>
        </div>

        <div v-if="lastReviseSummary" class="revise-summary">
          <strong>最近修订：</strong>{{ lastReviseSummary }}
        </div>

        <div class="revise-input-row">
          <t-input
            v-model="reviseInstruction"
            placeholder="输入修改要求（如：语气更正式严谨、第三条补充值班补贴标准、精简为 300 字以内）..."
            :disabled="revising"
            @enter="submitRevise"
          />
          <t-button
            theme="primary"
            :loading="revising"
            :disabled="!reviseInstruction.trim() || !editor.content.trim()"
            @click="submitRevise"
          >
            <template #icon><Edit1Icon /></template>
            AI 修改正文
          </t-button>
        </div>
      </div>
    </section>

    <t-dialog
      v-model:visible="genDrawerVisible"
      header="AI 智能起草公文"
      width="580px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="文档类型">
          <t-select v-model="genForm.docType">
            <t-option value="NOTICE" label="通知公告 (NOTICE)" />
            <t-option value="REPORT" label="请示报告 (REPORT)" />
            <t-option value="POLICY" label="规章制度 (POLICY)" />
            <t-option value="CONTRACT" label="合同文本 (CONTRACT)" />
          </t-select>
        </t-form-item>

        <t-form-item label="拟定标题（可选）">
          <t-input v-model="genForm.title" placeholder="留空则由 AI 按主题自动拟题" />
        </t-form-item>

        <t-form-item label="起草主题与核心要点">
          <t-textarea
            v-model="genForm.requirements"
            :autosize="{ minRows: 5, maxRows: 10 }"
            placeholder="例：起草《2026年国庆节放假与值班及差旅报销提醒通知》，明确放假时间、值班要求及节前差旅费报销截止时间，并与公司现有差旅制度保持一致。"
          />
        </t-form-item>

        <t-alert
          theme="info"
          message="系统将自动检索您有权限访问的企业现行制度条款作为依据，再由 DeepSeek 大模型生成规范 Markdown 公文并保存为草稿。"
        />
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="genDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="generating" @click="submitGenerate">开始 AI 起草</t-button>
        </div>
      </template>
    </t-dialog>

    <t-drawer
      v-model:visible="reviewDrawerVisible"
      header="AI 合规与制度冲突审查报告"
      size="580px"
      :close-btn="true"
      :footer="false"
    >
      <div class="review-body">
        <t-alert
          theme="warning"
          message="免责声明：AI 合规审查意见仅供内部参考，正式签约或发文前请由法务与业务主管终审确认。"
        />
        <t-skeleton v-if="reviewing" animation="flashed" :row-col="[{ height: '80px' }, { height: '140px' }, { height: '100px' }]" />
        <template v-else>
          <div v-if="reviewCitations.length > 0" class="review-cits">
            <span class="cit-head">比对命中的企业现行制度（{{ reviewCitations.length }} 条）</span>
            <div class="cit-chips">
              <t-tag v-for="(c, i) in reviewCitations" :key="`${c.docId}-${i}`" size="small" variant="light" theme="primary">
                《{{ c.title }}》 {{ Math.round((c.score || 0) * 100) }}%
              </t-tag>
            </div>
          </div>

          <div class="review-report-box md-prose" v-html="renderedReview" />
        </template>
      </div>
    </t-drawer>

    <t-dialog
      v-model:visible="publishDrawerVisible"
      header="发布至企业知识库"
      width="520px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="发布文档标题">
          <t-input :model-value="editor.title" disabled />
        </t-form-item>

        <t-form-item label="目标知识分类">
          <t-select v-model="publishForm.categoryId" placeholder="选择入库分类">
            <t-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </t-select>
        </t-form-item>

        <div class="form-row-2">
          <t-form-item label="ACL 可见范围">
            <t-select v-model="publishForm.visibility">
              <t-option value="PUBLIC" label="全员可见 (PUBLIC)" />
              <t-option value="DEPT" label="仅本部门 (DEPT)" />
              <t-option value="ADMIN_ONLY" label="仅管理员 (ADMIN_ONLY)" />
            </t-select>
          </t-form-item>
          <t-form-item label="文档密级">
            <t-select v-model="publishForm.securityLvl">
              <t-option value="PUBLIC" label="公开" />
              <t-option value="INTERNAL" label="内部" />
              <t-option value="CONFIDENTIAL" label="机密" />
            </t-select>
          </t-form-item>
        </div>

        <t-alert
          theme="info"
          message="发布后将自动生成知识库文档并完成切片索引，所有授权员工可在「AI 制度问答」中立即检索引用。"
        />
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="publishDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="publishing" @click="submitPublishKb">确认发布并索引</t-button>
        </div>
      </template>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import {
  AddIcon,
  CopyIcon,
  DeleteIcon,
  Edit1Icon,
  FileEditIcon,
  RollbackIcon,
  SaveIcon,
  SecuredIcon,
  TaskCheckedIcon,
  UploadIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import type { AiDocDraft, DocComplianceReviewVO, KbCategory, KnowledgeDoc, RagCitation } from '@/types/api'
import { docTypeLabel, formatDateTime } from '@/utils/format'
import { renderSafeMarkdown } from '@/utils/markdown'

const route = useRoute()
const router = useRouter()

const drafts = ref<AiDocDraft[]>([])
const categories = ref<KbCategory[]>([])
const loadingDrafts = ref(false)
const activeDraftId = ref<number | null>(null)
const viewMode = ref<'split' | 'edit' | 'preview'>('split')

const editor = reactive({
  title: '',
  docType: 'NOTICE',
  content: ''
})

const saving = ref(false)
const generating = ref(false)
const reviewing = ref(false)
const revising = ref(false)
const publishing = ref(false)

const reviseInstruction = ref('')
const lastReviseSummary = ref('')
const revisionHistory = ref<Array<{ instruction: string; summary: string }>>([])
const contentUndoStack = ref<string[]>([])
const revisePresets = [
  '语气更正式严谨',
  '精简 30% 字数并突出重点',
  '补充执行要求与违规问责条款',
  '优化条款编号与正式落款格式'
]

const genDrawerVisible = ref(false)
const genForm = reactive({
  title: '',
  docType: 'NOTICE',
  requirements: ''
})

const reviewDrawerVisible = ref(false)
const lastReviewReport = ref('')
const reviewCitations = ref<RagCitation[]>([])

const publishDrawerVisible = ref(false)
const publishForm = reactive<{
  categoryId: number | undefined
  visibility: string
  securityLvl: string
}>({
  categoryId: undefined,
  visibility: 'PUBLIC',
  securityLvl: 'INTERNAL'
})

const renderedPreview = computed(() => renderSafeMarkdown(editor.content || ''))
const renderedReview = computed(() => renderSafeMarkdown(lastReviewReport.value || ''))

async function loadCategories() {
  const { data } = await request.get<ApiResult<KbCategory[]>>('/rag/categories')
  categories.value = data.data || []
  if (!publishForm.categoryId && categories.value.length > 0) {
    publishForm.categoryId = categories.value[0].id
  }
}

async function loadDrafts(selectFirst = false) {
  loadingDrafts.value = true
  try {
    const { data } = await request.get<ApiResult<AiDocDraft[]>>('/doc-studio/drafts')
    drafts.value = data.data || []
    if (selectFirst && drafts.value.length > 0 && activeDraftId.value === null) {
      selectDraft(drafts.value[0])
    }
  } finally {
    loadingDrafts.value = false
  }
}

function selectDraft(item: AiDocDraft) {
  activeDraftId.value = item.id
  editor.title = item.title
  editor.docType = item.docType || 'NOTICE'
  editor.content = item.content || ''
  lastReviewReport.value = item.complianceReport || ''
  reviewCitations.value = []
  revisionHistory.value = []
  contentUndoStack.value = []
  lastReviseSummary.value = ''
  reviseInstruction.value = ''
}

function applyRevisePreset(text: string) {
  reviseInstruction.value = text
  submitRevise()
}

async function submitRevise() {
  const instruction = reviseInstruction.value.trim()
  if (!instruction || !editor.content.trim()) {
    MessagePlugin.warning('请先确保有公文正文并输入修改要求')
    return
  }
  const previousContent = editor.content
  revising.value = true
  try {
    const { data } = await request.post<ApiResult<{ content: string; summary: string; draft?: AiDocDraft }>>(
      '/doc-studio/revise',
      {
        draftId: activeDraftId.value,
        title: editor.title,
        docType: editor.docType,
        currentContent: editor.content,
        instruction,
        history: revisionHistory.value.slice(-6)
      }
    )
    if (data.data?.content) {
      contentUndoStack.value.push(previousContent)
      if (contentUndoStack.value.length > 10) {
        contentUndoStack.value.shift()
      }
      editor.content = data.data.content
      const summary = data.data.summary || '已完成修改'
      lastReviseSummary.value = summary
      revisionHistory.value.push({ instruction, summary })
      reviseInstruction.value = ''
      if (data.data.draft) {
        const idx = drafts.value.findIndex((d) => d.id === data.data.draft!.id)
        if (idx >= 0) drafts.value[idx] = data.data.draft
      }
      MessagePlugin.success('AI 已按要求修订正文（可随时撤销上一版）')
    }
  } finally {
    revising.value = false
  }
}

function undoRevision() {
  const prev = contentUndoStack.value.pop()
  if (prev !== undefined) {
    editor.content = prev
    revisionHistory.value.pop()
    lastReviseSummary.value = revisionHistory.value.length > 0
      ? revisionHistory.value[revisionHistory.value.length - 1].summary
      : ''
    MessagePlugin.info('已回退到上一版正文')
  }
}

function createBlankDraft() {
  activeDraftId.value = null
  editor.title = ''
  editor.docType = 'NOTICE'
  editor.content = ''
  lastReviewReport.value = ''
  reviewCitations.value = []
}

async function saveCurrentDraft(): Promise<AiDocDraft | null> {
  if (!editor.title.trim() || !editor.content.trim()) {
    MessagePlugin.warning('请填写文档标题与正文内容后再保存')
    return null
  }
  saving.value = true
  try {
    const payload = {
      title: editor.title.trim(),
      docType: editor.docType,
      content: editor.content
    }
    const { data } = activeDraftId.value
      ? await request.put<ApiResult<AiDocDraft>>(`/doc-studio/drafts/${activeDraftId.value}`, payload)
      : await request.post<ApiResult<AiDocDraft>>('/doc-studio/drafts', payload)
    activeDraftId.value = data.data.id
    MessagePlugin.success('草稿已保存')
    await loadDrafts(false)
    return data.data
  } finally {
    saving.value = false
  }
}

async function deleteDraft(id: number) {
  await request.delete(`/doc-studio/drafts/${id}`)
  MessagePlugin.success('草稿已删除')
  if (activeDraftId.value === id) {
    createBlankDraft()
  }
  await loadDrafts(false)
}

function openGenerateDrawer() {
  genForm.docType = editor.docType || 'NOTICE'
  genForm.title = ''
  genForm.requirements = ''
  genDrawerVisible.value = true
}

async function submitGenerate() {
  if (!genForm.requirements.trim()) {
    MessagePlugin.warning('请填写起草主题与核心要点')
    return
  }
  generating.value = true
  try {
    const { data } = await request.post<ApiResult<AiDocDraft>>('/doc-studio/generate', {
      title: genForm.title.trim() || undefined,
      docType: genForm.docType,
      requirements: genForm.requirements.trim()
    })
    genDrawerVisible.value = false
    selectDraft(data.data)
    MessagePlugin.success('AI 公文起草完成并已保存草稿')
    await loadDrafts(false)
  } finally {
    generating.value = false
  }
}

async function runComplianceReview() {
  if (!editor.content.trim()) {
    MessagePlugin.warning('请先编写或生成待审文档正文')
    return
  }
  reviewing.value = true
  reviewDrawerVisible.value = true
  try {
    const { data } = await request.post<ApiResult<DocComplianceReviewVO>>('/doc-studio/review', {
      draftId: activeDraftId.value ?? undefined,
      content: editor.content
    })
    lastReviewReport.value = data.data.report || ''
    reviewCitations.value = data.data.citations || []
    MessagePlugin.success('AI 合规审查已完成')
    if (activeDraftId.value) {
      await loadDrafts(false)
    }
  } finally {
    reviewing.value = false
  }
}

function openPublishDrawer() {
  if (!editor.title.trim() || !editor.content.trim()) {
    MessagePlugin.warning('请先填写标题与正文内容')
    return
  }
  publishForm.categoryId = categories.value[0]?.id
  publishForm.visibility = 'PUBLIC'
  publishForm.securityLvl = 'INTERNAL'
  publishDrawerVisible.value = true
}

async function submitPublishKb() {
  publishing.value = true
  try {
    let draftId = activeDraftId.value
    const saved = await saveCurrentDraft()
    if (!saved) return
    draftId = saved.id

    const { data } = await request.post<ApiResult<KnowledgeDoc>>(`/doc-studio/drafts/${draftId}/publish-kb`, {
      categoryId: publishForm.categoryId,
      visibility: publishForm.visibility,
      securityLvl: publishForm.securityLvl
    })
    publishDrawerVisible.value = false
    MessagePlugin.success(`已发布至知识库《${data.data.title}》，共生成 ${data.data.chunkCount} 个切片`)
    await loadDrafts(false)
  } finally {
    publishing.value = false
  }
}

function transferToApproval() {
  const title = editor.title.trim() || '公文审批申请'
  const bizType = editor.docType === 'CONTRACT' ? 'CONTRACT' : 'CONTRACT'
  const excerpt = editor.content.trim().slice(0, 300)
  const reason = excerpt || `来自 AI 公文写作台的《${title}》审批申请`
  router.push({
    path: '/approvals',
    query: {
      prefillTitle: title,
      prefillBizType: bizType,
      prefillReason: reason
    }
  })
}

async function copyMarkdown() {
  if (!editor.content.trim()) return
  try {
    await navigator.clipboard.writeText(editor.content)
    MessagePlugin.success('正文已复制')
  } catch {
    MessagePlugin.warning('复制失败，请手动选中复制')
  }
}

onMounted(async () => {
  await Promise.all([loadCategories(), loadDrafts(route.query.new !== '1')])
  if (route.query.new === '1') {
    createBlankDraft()
    openGenerateDrawer()
  }
})
</script>

<style scoped>
.studio-shell {
  height: calc(100vh - 88px);
  min-height: 540px;
  display: grid;
  grid-template-columns: 268px minmax(0, 1fr);
  gap: 14px;
}

.draft-rail {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.rail-head {
  padding: 12px 14px;
  border-bottom: 1px solid var(--ys-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.rail-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.draft-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.draft-row {
  padding: 10px 10px;
  border: 1px solid transparent;
  border-radius: 8px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: background-color var(--ys-transition), border-color var(--ys-transition);
}

.draft-row:hover {
  background: var(--ys-bg-subtle);
}

.draft-row.active {
  background: var(--ys-brand-soft);
  border-color: #c6dcff;
}

.draft-row-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.draft-row-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--ys-ink-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.draft-del-btn {
  opacity: 0;
  transition: opacity var(--ys-transition);
}

.draft-row:hover .draft-del-btn,
.draft-row:focus-within .draft-del-btn {
  opacity: 1;
}

.draft-row-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.draft-time {
  font-size: 11px;
  color: var(--ys-ink-muted);
  margin-left: auto;
}

.rail-empty {
  padding: 20px 12px;
  font-size: 12.5px;
  color: var(--ys-ink-muted);
  text-align: center;
  line-height: 1.6;
}

.studio-main {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  min-width: 0;
}

.studio-topbar {
  padding: 12px 16px;
  border-bottom: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
  flex-shrink: 0;
}

.studio-meta-inputs {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.title-input {
  flex: 1;
  min-width: 0;
}

.studio-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.review-banner {
  padding: 8px 16px;
  background: var(--ys-brand-soft);
  border-bottom: 1px solid #d4e4ff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12.5px;
  color: var(--ys-ink-primary);
  flex-shrink: 0;
}

.review-banner-left {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.banner-icon {
  color: var(--ys-brand);
}

.editor-workspace {
  flex: 1;
  min-height: 0;
  display: grid;
  overflow: hidden;
}

.editor-workspace.mode-split {
  grid-template-columns: 1fr 1fr;
}

.editor-workspace.mode-edit,
.editor-workspace.mode-preview {
  grid-template-columns: 1fr;
}

.editor-pane,
.preview-pane {
  display: flex;
  flex-direction: column;
  min-height: 0;
  min-width: 0;
  overflow: hidden;
}

.editor-workspace.mode-split .editor-pane {
  border-right: 1px solid var(--ys-border);
}

.pane-head {
  height: 36px;
  padding: 0 14px;
  border-bottom: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  font-weight: 500;
  color: var(--ys-ink-secondary);
  flex-shrink: 0;
}

.pane-stat {
  color: var(--ys-ink-muted);
}

.md-editor-area {
  flex: 1;
  width: 100%;
  border: none;
  outline: none;
  resize: none;
  padding: 16px;
  font-family: ui-monospace, 'SFMono-Regular', 'JetBrains Mono', Consolas, monospace;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--ys-ink-primary);
  background: var(--ys-bg-surface);
}

.preview-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 18px 22px;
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

.review-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.review-cits {
  padding: 12px 14px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.cit-head {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.cit-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.review-report-box {
  padding: 14px 16px;
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  background: var(--ys-bg-surface);
}

@media (max-width: 960px) {
  .studio-shell {
    grid-template-columns: 1fr;
    height: auto;
    min-height: 0;
  }
  .draft-rail {
    max-height: 220px;
  }
  .editor-workspace.mode-split {
    grid-template-columns: 1fr;
  }
  .editor-workspace.mode-split .editor-pane {
    border-right: none;
    border-bottom: 1px solid var(--ys-border);
  }
  .md-editor-area {
    min-height: 260px;
  }
}

@media (hover: none) {
  .draft-del-btn {
    opacity: 1;
  }
}

.revise-bar {
  border-top: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  padding: 10px 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex-shrink: 0;
}

.revise-top-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.revise-chips {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.revise-label {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  margin-right: 4px;
}

.revise-chip {
  border: 1px solid var(--ys-border);
  background: var(--ys-bg-surface);
  color: var(--ys-ink-secondary);
  border-radius: 999px;
  padding: 2px 10px;
  font-size: 12px;
  cursor: pointer;
  transition: border-color 0.15s ease, color 0.15s ease;
}

.revise-chip:hover:not(:disabled) {
  border-color: var(--ys-brand);
  color: var(--ys-brand);
}

.revise-chip:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.revise-meta-ops {
  display: flex;
  align-items: center;
  gap: 8px;
}

.revise-ctx-tag {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

.revise-summary {
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
  background: var(--ys-bg-surface);
  border: 1px solid var(--ys-border);
  border-radius: 6px;
  padding: 6px 10px;
}

.revise-input-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

@media (max-width: 540px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
