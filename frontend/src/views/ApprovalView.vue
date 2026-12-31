<template>
  <div class="ys-page">
    <section class="oa-kpi-strip">
      <div class="oa-kpi-item" @click="onTabChange('todo')">
        <span class="oa-kpi-label">待我审批</span>
        <strong class="oa-kpi-val tabular-nums">{{ oaStats.todoCount }}</strong>
      </div>
      <div class="oa-kpi-item" @click="onTabChange('done')">
        <span class="oa-kpi-label">今日已办</span>
        <strong class="oa-kpi-val tabular-nums">{{ oaStats.doneTodayCount }}</strong>
      </div>
      <div class="oa-kpi-item is-danger" @click="jumpHighRiskPending">
        <span class="oa-kpi-label">高风险待审</span>
        <strong class="oa-kpi-val tabular-nums">{{ oaStats.highRiskPendingCount }}</strong>
      </div>
      <div class="oa-kpi-item is-warn" @click="onTabChange('todo')">
        <span class="oa-kpi-label">超 24h 待处理</span>
        <strong class="oa-kpi-val tabular-nums">{{ oaStats.overdueCount }}</strong>
      </div>
    </section>

    <section class="ys-surface-pad">
      <div class="ys-toolbar top-bar">
        <t-tabs v-model="activeTab" class="tab-strip" @change="onTabChange">
          <t-tab-panel value="todo" :label="`待我审批 (${todoTasks.length})`" />
          <t-tab-panel value="done" :label="`我已审批 (${doneTasks.length})`" />
          <t-tab-panel value="mine" label="我发起的" />
          <t-tab-panel value="all" label="全部单据" />
          <t-tab-panel value="processes" :label="`流程定义 (${processes.length})`" />
        </t-tabs>

        <div class="ys-toolbar-group">
          <t-popconfirm
            v-if="activeTab === 'todo' && selectedOrderIds.length > 0"
            :content="`确认批量同意选中的 ${selectedOrderIds.length} 项待办任务？`"
            @confirm="batchApproveSelected"
          >
            <t-button theme="success" :loading="batchApproving">
              <template #icon><CheckCircleIcon /></template>
              批量同意 ({{ selectedOrderIds.length }})
            </t-button>
          </t-popconfirm>

          <t-button v-if="activeTab !== 'processes'" variant="outline" :loading="exporting" @click="exportCsv">
            <template #icon><DownloadIcon /></template>
            导出 CSV
          </t-button>
          <t-button theme="primary" variant="outline" @click="flowCopilotVisible = true">
            <template #icon><SecuredIcon /></template>
            AI 流程管家
          </t-button>
          <t-button theme="primary" @click="openNewDrawer">
            <template #icon><AddIcon /></template>
            发起审批
          </t-button>
        </div>
      </div>

      <template v-if="activeTab === 'processes'">
        <div class="ys-toolbar filter-bar">
          <span class="proc-desc">已部署至 Flowable 7 引擎的企业审批 BPMN 2.0 流程定义与实时运行态实例统计</span>
          <div class="ys-toolbar-group">
            <t-button variant="outline" :loading="loadingProcesses" @click="loadProcesses">
              <template #icon><RefreshIcon /></template>
              刷新定义
            </t-button>
            <t-button theme="primary" @click="router.push('/oa/designer')">
              <template #icon><ForkIcon /></template>
              打开画板设计器
            </t-button>
          </div>
        </div>

        <t-skeleton v-if="loadingProcesses && processes.length === 0" animation="flashed" :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }]" />

        <div v-else-if="processes.length > 0" class="ys-table-wrap">
          <t-table
            row-key="id"
            :data="processes"
            :columns="processColumns"
            :loading="loadingProcesses"
            hover
            size="medium"
          >
            <template #key="{ row }">
              <span class="mono">{{ row.key }}</span>
            </template>
            <template #version="{ row }">
              <t-tag size="small" variant="light" theme="primary" class="tabular-nums">v{{ row.version }}</t-tag>
            </template>
            <template #activeInstances="{ row }">
              <span class="tabular-nums">{{ row.activeInstances ?? row.activeInstanceCount ?? 0 }}</span>
            </template>
            <template #deploymentId="{ row }">
              <span class="mono time-cell">{{ row.deploymentId || '-' }}</span>
            </template>
          </t-table>
        </div>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><TaskCheckedIcon size="20px" /></div>
          <p class="ys-empty-title">暂无已部署的流程定义</p>
        </div>
      </template>

      <template v-else>
        <div v-if="activeTab !== 'todo' && activeTab !== 'done'" class="filter-bar">
          <t-select v-model="filters.bizType" clearable placeholder="业务类型" style="width: 132px" @change="loadOrders">
            <t-option value="EXPENSE" label="差旅报销" />
            <t-option value="LEAVE" label="考勤请假" />
            <t-option value="PURCHASE" label="物资采购" />
            <t-option value="CONTRACT" label="合同用印" />
          </t-select>
          <t-select v-model="filters.status" clearable placeholder="审批状态" style="width: 132px" @change="loadOrders">
            <t-option value="PENDING" label="审批中" />
            <t-option value="APPROVED" label="已通过" />
            <t-option value="REJECTED" label="已驳回" />
            <t-option value="WITHDRAWN" label="已撤回" />
          </t-select>
          <t-select v-model="filters.riskLevel" clearable placeholder="AI 风险" style="width: 124px" @change="loadOrders">
            <t-option value="HIGH" label="高风险" />
            <t-option value="MEDIUM" label="中风险" />
            <t-option value="LOW" label="低风险" />
          </t-select>
          <t-input
            v-model="filters.keyword"
            clearable
            placeholder="搜索单号、标题或事由..."
            style="width: 240px"
            @enter="loadOrders"
            @clear="loadOrders"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>
          <t-button variant="outline" @click="loadCurrent">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-skeleton v-if="loading && displayRows.length === 0" animation="flashed" :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }]" />

        <template v-else-if="displayRows.length > 0">
          <div class="ys-table-wrap">
            <t-table
              row-key="id"
              :data="pagedRows"
              :columns="activeColumns"
              :loading="loading"
              :selected-row-keys="selectedOrderIds"
              hover
              size="medium"
              @select-change="onSelectChange"
              @row-click="onRowClick"
            >
              <template #orderNo="{ row }">
                <span class="mono">{{ row.orderNo }}</span>
              </template>

              <template #bizType="{ row }">
                <t-tag size="small" variant="light">{{ bizTypeLabel(row.bizType) }}</t-tag>
              </template>

              <template #amount="{ row }">
                <span class="tabular-nums">{{ row.bizType === 'LEAVE' ? `${row.days || 1} 天` : formatMoney(row.amount) }}</span>
              </template>

              <template #aiRiskLevel="{ row }">
                <span class="ys-risk-pill" :class="riskMeta(row.aiRiskLevel).cls">
                  <span class="dot" />{{ riskMeta(row.aiRiskLevel).label }}
                </span>
              </template>

              <template #status="{ row }">
                <t-tag size="small" variant="light" :theme="orderStatusMeta(row.status).theme">
                  {{ orderStatusMeta(row.status).label }}
                </t-tag>
              </template>

              <template #createdAt="{ row }">
                <span class="mono time-cell">{{ formatDateTime(row.createdAt) }}</span>
              </template>

              <template #op="{ row }">
                <t-link theme="primary" hover="color" @click.stop="openDetail(row)">
                  {{ findTaskForOrder(row.id) ? '立即办理' : '查看详情' }}
                </t-link>
              </template>
            </t-table>
          </div>

          <div class="ys-pagination-bar">
            <t-pagination
              v-model="pagination.current"
              v-model:page-size="pagination.pageSize"
              :total="displayRows.length"
              :page-size-options="[10, 20, 50]"
              size="small"
              show-jumper
            />
          </div>
        </template>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><TaskCheckedIcon size="20px" /></div>
          <p class="ys-empty-title">{{ activeTab === 'todo' ? '当前暂无待您审批的任务' : '暂无符合条件的审批单据' }}</p>
          <p class="ys-empty-desc">
            {{ activeTab === 'todo'
              ? '当员工发起报销、请假、采购或合同用印审批流转至您所在角色节点时，待办任务将自动出现并附带 AI 预审报告。'
              : '点击右上角「发起审批」创建差旅报销、请假、采购或合同用印单据，系统将自动执行 Flowable 流程与 AI 制度预审。' }}
          </p>
          <t-button theme="primary" size="small" @click="openNewDrawer">发起新审批</t-button>
        </div>
      </template>
    </section>

    <t-dialog
      v-model:visible="newDrawerVisible"
      :header="resubmittingOrderId ? '修改并重新提交审批单' : '发起 OA 审批单'"
      width="660px"
      placement="center"
      :close-btn="true"
    >
      <div class="oa-modal-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="审批类型">
          <t-radio-group v-model="newForm.bizType" variant="default-filled">
            <t-radio-button value="EXPENSE">差旅报销</t-radio-button>
            <t-radio-button value="LEAVE">考勤请假</t-radio-button>
            <t-radio-button value="PURCHASE">物资采购</t-radio-button>
            <t-radio-button value="CONTRACT">合同用印</t-radio-button>
            <t-radio-button value="MAJOR_CONTRACT">重大合同会签</t-radio-button>
            <t-radio-button value="CUSTOM">动态表单</t-radio-button>
          </t-radio-group>
        </t-form-item>

        <t-form-item label="指定审批流程（默认按业务类型匹配）">
          <t-select
            v-model="newForm.processKey"
            clearable
            placeholder="默认按业务类型自动匹配内置流程"
          >
            <t-option
              v-for="proc in processes"
              :key="proc.id"
              :value="proc.key"
              :label="`${proc.name} (${proc.key} · v${proc.version})`"
            />
          </t-select>
        </t-form-item>

        <t-form-item label="审批标题">
          <t-input v-model="newForm.title" placeholder="简洁描述审批事项" />
        </t-form-item>

        <template v-if="newForm.bizType === 'EXPENSE'">
          <div class="form-row-2">
            <t-form-item label="报销金额（元）">
              <t-input-number v-model="newForm.amount" theme="normal" :min="0.01" :decimal-places="2" style="width: 100%" />
            </t-form-item>
            <t-form-item label="住宿晚数">
              <t-input-number v-model="newForm.days" theme="normal" :min="1" :max="60" style="width: 100%" />
            </t-form-item>
          </div>
          <t-form-item label="出差城市">
            <t-input v-model="newForm.city" placeholder="如 北京 / 上海 / 青岛" />
          </t-form-item>
        </template>

        <template v-else-if="newForm.bizType === 'LEAVE'">
          <div class="form-row-2">
            <t-form-item label="请假类型">
              <t-select v-model="newForm.leaveType">
                <t-option value="ANNUAL" label="年假" />
                <t-option value="SICK" label="病假" />
                <t-option value="PERSONAL" label="事假" />
                <t-option value="COMPENSATORY" label="调休" />
              </t-select>
            </t-form-item>
            <t-form-item label="请假天数">
              <t-input-number v-model="newForm.days" theme="normal" :min="1" :max="90" style="width: 100%" />
            </t-form-item>
          </div>
        </template>

        <template v-else-if="newForm.bizType === 'CONTRACT' || newForm.bizType === 'MAJOR_CONTRACT'">
          <t-form-item label="合同标的金额（元）">
            <t-input-number v-model="newForm.amount" theme="normal" :min="0.01" :decimal-places="2" style="width: 100%" />
          </t-form-item>
          <t-form-item label="合同对方与核心付款条款">
            <t-input v-model="newForm.itemSpec" placeholder="如 某某科技有限公司 · 签约预付 30%，验收后付清尾款" />
          </t-form-item>
        </template>

        <template v-else-if="newForm.bizType === 'CUSTOM'">
          <t-form-item label="选择动态表单模板">
            <t-select
              v-model="newForm.formTemplateId"
              placeholder="选择已发布的低代码动态表单"
              @change="onDynamicFormChange"
            >
              <t-option
                v-for="f in dynamicForms"
                :key="f.id"
                :value="f.id"
                :label="`${f.name} (v${f.version})`"
              />
            </t-select>
          </t-form-item>

          <div v-if="activeDynamicFields.length > 0" class="dyn-form-grid">
            <t-form-item
              v-for="field in activeDynamicFields"
              :key="field.key"
              :label="field.label"
              :required-mark="field.required"
              :style="{ gridColumn: field.width === 'full' ? 'span 2' : 'span 1' }"
            >
              <t-input
                v-if="field.type === 'input'"
                v-model="dynamicFormValues[field.key]"
                :placeholder="field.placeholder || '请输入'"
              />
              <t-textarea
                v-else-if="field.type === 'textarea'"
                v-model="dynamicFormValues[field.key]"
                :placeholder="field.placeholder || '请输入说明'"
                :autosize="{ minRows: 2, maxRows: 4 }"
              />
              <t-input-number
                v-else-if="field.type === 'number'"
                v-model="dynamicFormValues[field.key]"
                theme="normal"
                :min="field.min ?? 0"
                style="width: 100%"
              />
              <t-select
                v-else-if="field.type === 'select'"
                v-model="dynamicFormValues[field.key]"
                :placeholder="field.placeholder || '请选择'"
              >
                <t-option v-for="opt in field.options || []" :key="opt" :value="opt" :label="opt" />
              </t-select>
              <t-radio-group
                v-else-if="field.type === 'radio'"
                v-model="dynamicFormValues[field.key]"
              >
                <t-radio v-for="opt in field.options || []" :key="opt" :value="opt">{{ opt }}</t-radio>
              </t-radio-group>
              <t-date-picker
                v-else-if="field.type === 'date'"
                v-model="dynamicFormValues[field.key]"
                style="width: 100%"
              />
              <t-switch
                v-else-if="field.type === 'switch'"
                v-model="dynamicFormValues[field.key]"
              />
            </t-form-item>
          </div>
        </template>

        <template v-else>
          <div class="form-row-2">
            <t-form-item label="采购预算（元）">
              <t-input-number v-model="newForm.amount" theme="normal" :min="0.01" :decimal-places="2" style="width: 100%" />
            </t-form-item>
            <t-form-item label="物品名称与规格">
              <t-input v-model="newForm.itemSpec" placeholder="如 27寸4K显示器 × 2台" />
            </t-form-item>
          </div>
        </template>

        <t-form-item label="申请事由与补充说明">
          <t-textarea
            v-model="newForm.reason"
            :autosize="{ minRows: 3, maxRows: 6 }"
            placeholder="请说明业务背景、超标情况说明、合同风险点或比价信息，AI 预审将结合制度条款评估合规性"
          />
        </t-form-item>

        <t-form-item label="抄送同事（可选，提交后自动发送站内通知）">
          <t-select
            v-model="newForm.ccUserIds"
            multiple
            clearable
            filterable
            placeholder="选择需要知会抄送的同事"
          >
            <t-option
              v-for="u in transferCandidates"
              :key="u.id"
              :value="u.id"
              :label="`${u.nickname} (${u.username})`"
            />
          </t-select>
        </t-form-item>

        <t-form-item label="证明附件（发票 / 合同 / 病假条，支持 PDF/Word/Excel/图片）">
          <div class="attach-uploader">
            <input
              ref="attachInputRef"
              type="file"
              class="attach-hidden-input"
              accept=".pdf,.doc,.docx,.xls,.xlsx,.png,.jpg,.jpeg,.txt,.md"
              @change="onAttachmentFilePicked"
            />
            <t-button size="small" variant="outline" :loading="uploadingAttach" @click="triggerAttachUpload">
              <template #icon><UploadIcon /></template>
              上传附件
            </t-button>
            <span class="attach-tip">单文件不超过 20MB，自动执行魔数安全校验</span>
          </div>
          <div v-if="newForm.attachments.length > 0" class="attach-list">
            <div v-for="(att, idx) in newForm.attachments" :key="att.id" class="attach-chip">
              <AttachIcon size="14px" />
              <span class="attach-name" :title="att.name">{{ att.name }}</span>
              <t-link theme="danger" size="small" @click="removeNewAttachment(idx)">移除</t-link>
            </div>
          </div>
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="newDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="submittingOrder" @click="submitOrder">提交并触发 AI 预审</t-button>
        </div>
      </template>
    </t-dialog>

    <t-drawer
      v-model:visible="detailVisible"
      size="620px"
      :close-btn="true"
      :footer="false"
    >
      <template #header>
        <div class="detail-drawer-head">
          <span class="detail-drawer-title">
            {{ activeOrder ? `${activeOrder.orderNo} · ${activeOrder.title}` : '审批单详情' }}
          </span>
          <t-button
            v-if="activeOrder"
            size="small"
            variant="outline"
            @click="printApprovalArchive"
          >
            <template #icon><PrintIcon /></template>
            打印归档
          </t-button>
        </div>
      </template>
      <div v-if="activeOrder" class="detail-stack">
        <div class="detail-meta-grid">
          <div class="meta-item">
            <span class="meta-label">业务类型</span>
            <span class="meta-value">{{ bizTypeLabel(activeOrder.bizType) }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">流程状态</span>
            <span class="meta-value">
              <t-tag size="small" variant="light" :theme="orderStatusMeta(activeOrder.status).theme">
                {{ orderStatusMeta(activeOrder.status).label }}
              </t-tag>
            </span>
          </div>
          <div class="meta-item">
            <span class="meta-label">申请人</span>
            <span class="meta-value">{{ activeOrder.applicantName || `#${activeOrder.applicantId}` }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">当前节点</span>
            <span class="meta-value">{{ activeOrder.currentNode || '-' }}</span>
          </div>

          <div v-if="activeOrder.bizType !== 'LEAVE'" class="meta-item">
            <span class="meta-label">{{ activeOrder.bizType === 'CONTRACT' ? '合同金额' : '申请金额' }}</span>
            <span class="meta-value tabular-nums amount-strong">{{ formatMoney(activeOrder.amount) }}</span>
          </div>
          <div v-if="activeOrder.bizType === 'EXPENSE'" class="meta-item">
            <span class="meta-label">城市 / 晚数</span>
            <span class="meta-value tabular-nums">{{ activeOrder.city || '-' }} · {{ activeOrder.days || 1 }} 晚</span>
          </div>
          <div v-if="activeOrder.bizType === 'LEAVE'" class="meta-item">
            <span class="meta-label">请假类型 / 天数</span>
            <span class="meta-value tabular-nums">{{ leaveTypeLabel(activeOrder.leaveType) }} · {{ activeOrder.days || 1 }} 天</span>
          </div>
          <div v-if="activeOrder.bizType === 'PURCHASE'" class="meta-item">
            <span class="meta-label">采购规格</span>
            <span class="meta-value">{{ activeOrder.itemSpec || '-' }}</span>
          </div>
          <div v-if="activeOrder.bizType === 'CONTRACT'" class="meta-item">
            <span class="meta-label">合同对方与付款条款</span>
            <span class="meta-value">{{ activeOrder.itemSpec || '-' }}</span>
          </div>
          <div class="meta-item">
            <span class="meta-label">提交时间</span>
            <span class="meta-value mono">{{ formatDateTime(activeOrder.createdAt) }}</span>
          </div>
        </div>

        <div v-if="activeFormDataEntries.length > 0" class="detail-block">
          <span class="block-label">动态表单结构化字段</span>
          <div class="meta-grid">
            <div v-for="entry in activeFormDataEntries" :key="entry.key" class="meta-item">
              <span class="meta-label">{{ entry.label }}</span>
              <span class="meta-value">{{ entry.value }}</span>
            </div>
          </div>
        </div>

        <div class="detail-block">
          <span class="block-label">申请事由</span>
          <p class="reason-text">{{ activeOrder.reason }}</p>
        </div>

        <div v-if="activeAttachments.length > 0" class="detail-block">
          <span class="block-label">随单附件 ({{ activeAttachments.length }})</span>
          <div class="attach-list">
            <div v-for="att in activeAttachments" :key="att.id" class="attach-chip">
              <AttachIcon size="14px" />
              <span class="attach-name" :title="att.name">{{ att.name }}</span>
              <t-link theme="primary" size="small" @click="downloadAttachment(att)">下载</t-link>
            </div>
          </div>
        </div>

        <div class="audit-box">
          <div class="audit-head">
            <div class="audit-head-left">
              <SecuredIcon size="16px" class="audit-icon" />
              <strong>AI 合规预审报告</strong>
              <span class="ys-risk-pill" :class="riskMeta(activeOrder.aiRiskLevel).cls">
                <span class="dot" />{{ riskMeta(activeOrder.aiRiskLevel).label }}
              </span>
            </div>
            <t-button size="small" variant="outline" :loading="reAuditing" @click="reAuditOrder">
              <template #icon><RefreshIcon /></template>
              重新 AI 复审
            </t-button>
          </div>

          <dl class="audit-dl">
            <div class="audit-row">
              <dt>风险结论</dt>
              <dd>{{ activeOrder.aiAuditSummary || '暂无结论' }}</dd>
            </div>
            <div class="audit-row">
              <dt>命中制度条款</dt>
              <dd>{{ activeOrder.aiMatchedRule || '未匹配到特定超标条款' }}</dd>
            </div>
            <div class="audit-row">
              <dt>审批处置建议</dt>
              <dd>{{ activeOrder.aiSuggestion || '-' }}</dd>
            </div>
          </dl>
        </div>

        <div v-if="diagram && diagram.nodes.length > 0" class="detail-block">
          <div class="diagram-head">
            <span class="block-label">流程实时状态图</span>
            <div class="diagram-legend">
              <span class="legend-item"><i class="dot done" />已完成</span>
              <span class="legend-item"><i class="dot active" />当前节点</span>
              <span class="legend-item"><i class="dot pending" />未到达</span>
            </div>
          </div>
          <div class="diagram-viewport">
            <svg
              class="diagram-svg"
              :width="diagramBox.width"
              :height="diagramBox.height"
              :viewBox="`0 0 ${diagramBox.width} ${diagramBox.height}`"
            >
              <defs>
                <marker id="oa-dg-arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto">
                  <path d="M 0 1.5 L 10 5 L 0 8.5 z" fill="#94a3b8" />
                </marker>
                <marker id="oa-dg-arrow-done" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto">
                  <path d="M 0 1.5 L 10 5 L 0 8.5 z" fill="#16a34a" />
                </marker>
              </defs>
              <g v-for="e in diagram.edges" :key="e.id">
                <path
                  :d="diagramEdgePath(e)"
                  fill="none"
                  :stroke="isDiagramEdgeDone(e) ? '#16a34a' : '#cbd5e1'"
                  :stroke-width="isDiagramEdgeDone(e) ? 2 : 1.5"
                  :marker-end="isDiagramEdgeDone(e) ? 'url(#oa-dg-arrow-done)' : 'url(#oa-dg-arrow)'"
                />
              </g>
              <g
                v-for="n in diagram.nodes"
                :key="n.id"
                :transform="`translate(${n.x - diagramBox.minX + 16}, ${n.y - diagramBox.minY + 16})`"
              >
                <rect
                  width="148"
                  height="46"
                  rx="8"
                  :class="['dg-node-rect', diagramNodeState(n.id)]"
                />
                <text x="74" y="21" text-anchor="middle" class="dg-node-title">
                  {{ n.label.length > 10 ? n.label.slice(0, 10) + '…' : n.label }}
                </text>
                <text x="74" y="36" text-anchor="middle" class="dg-node-sub">
                  {{ diagramNodeStateLabel(n.id) }}
                </text>
              </g>
            </svg>
          </div>
        </div>

        <div class="detail-block">
          <span class="block-label">Flowable 流程流转时间轴</span>
          <t-skeleton v-if="loadingTimeline" animation="flashed" :row-col="[{ height: '32px' }, { height: '32px' }]" />
          <t-timeline v-else-if="timeline.length > 0" mode="same" theme="dot" class="flow-timeline">
            <t-timeline-item
              v-for="(node, idx) in timeline"
              :key="`${node.activityId}-${idx}`"
              :dot-color="node.status === 'COMPLETED' ? 'primary' : node.status === 'ACTIVE' ? 'warning' : 'yellowgreen'"
              :label="formatDateTime(node.endTime || node.startTime)"
            >
              <div class="tl-node">
                <div class="tl-title">
                  <strong>{{ node.activityName || node.activityId }}</strong>
                  <t-tag size="small" variant="light" :theme="node.status === 'COMPLETED' ? 'success' : 'warning'">
                    {{ node.status === 'COMPLETED' ? '已完成' : '处理中' }}
                  </t-tag>
                </div>
                <div class="tl-meta">
                  <span v-if="node.assignee">处理人：{{ node.assignee }}</span>
                  <span v-if="node.comment">意见：{{ node.comment }}</span>
                </div>
              </div>
            </t-timeline-item>
          </t-timeline>
          <p v-else class="tl-empty">暂无流程节点记录</p>
        </div>

        <div v-if="activeTask" class="action-panel">
          <span class="block-label">当前待办办理（{{ activeTask.taskName }}）</span>
          <t-textarea
            v-model="taskComment"
            :autosize="{ minRows: 2, maxRows: 4 }"
            placeholder="填写审批意见或驳回原因..."
          />
          <div class="action-buttons">
            <t-button theme="primary" :loading="processingTask" @click="completeTask(true)">
              <template #icon><CheckCircleIcon /></template>
              同意通过
            </t-button>
            <t-button theme="warning" variant="outline" :loading="processingTask" @click="returnTask">
              <template #icon><RollbackIcon /></template>
              退回修改
            </t-button>
            <t-button theme="danger" variant="outline" :loading="processingTask" @click="completeTask(false)">
              <template #icon><CloseCircleIcon /></template>
              驳回单据
            </t-button>

            <div class="transfer-group">
              <t-select
                v-model="transferTarget"
                size="small"
                placeholder="选择转交人"
                style="width: 148px"
              >
                <t-option
                  v-for="u in transferCandidates"
                  :key="u.username"
                  :value="u.username"
                  :label="`${u.nickname} (${u.username})`"
                />
              </t-select>
              <t-button
                size="small"
                variant="outline"
                :loading="transferring"
                :disabled="!transferTarget"
                @click="transferTask"
              >
                <template #icon><SwapIcon /></template>
                转交
              </t-button>
            </div>
          </div>
        </div>

        <div
          v-else-if="activeOrder.status === 'PENDING' && (activeOrder.applicantId === authStore.user?.userId || authStore.user?.roleCode === 'ADMIN')"
          class="withdraw-bar"
        >
          <t-button variant="outline" :loading="reminding" @click="remindOrder">
            <template #icon><NotificationIcon /></template>
            一键催办
          </t-button>
          <t-popconfirm content="确认撤回该审批单并终止当前流程实例？" @confirm="withdrawOrder">
            <t-button theme="warning" variant="outline" :loading="withdrawing">
              <template #icon><RollbackIcon /></template>
              撤回此审批单
            </t-button>
          </t-popconfirm>
        </div>

        <div
          v-else-if="(activeOrder.status === 'RETURNED' || activeOrder.status === 'WITHDRAWN') && (activeOrder.applicantId === authStore.user?.userId || authStore.user?.roleCode === 'ADMIN')"
          class="withdraw-bar"
        >
          <t-button theme="primary" @click="resubmitFromOrder(activeOrder, true)">
            <template #icon><RefreshIcon /></template>
            原单修改并重提
          </t-button>
        </div>

        <div
          v-else-if="activeOrder.status === 'REJECTED' && activeOrder.applicantId === authStore.user?.userId"
          class="withdraw-bar"
        >
          <t-button theme="primary" variant="outline" @click="resubmitFromOrder(activeOrder, false)">
            <template #icon><AddIcon /></template>
            复制并重新发起
          </t-button>
        </div>
      </div>
    </t-drawer>

    <FlowCopilotDrawer
      v-model:visible="flowCopilotVisible"
      @action-executed="onCopilotActionExecuted"
    />
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin, type PrimaryTableCol, type RowEventContext, type TabValue } from 'tdesign-vue-next'
import {
  AddIcon,
  AttachIcon,
  CheckCircleIcon,
  CloseCircleIcon,
  DownloadIcon,
  ForkIcon,
  NotificationIcon,
  PrintIcon,
  RefreshIcon,
  RollbackIcon,
  SearchIcon,
  SecuredIcon,
  SwapIcon,
  TaskCheckedIcon,
  UploadIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import FlowCopilotDrawer from '@/components/FlowCopilotDrawer.vue'
import { useAuthStore } from '@/stores/auth'
import type {
  ApprovalTaskVO,
  OaApprovalOrder,
  OaAttachment,
  OaDiagramVO,
  OaStatsVO,
  OaTransferCandidate,
  ProcessDefinitionVO,
  ProcessTimelineVO,
  SysFileRecord,
  WorkflowEdge
} from '@/types/api'
import { bizTypeLabel, formatDateTime, formatMoney, orderStatusMeta, riskMeta } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const activeTab = ref<'todo' | 'done' | 'mine' | 'all' | 'processes'>('todo')
const loading = ref(false)
const loadingProcesses = ref(false)
const exporting = ref(false)
const batchApproving = ref(false)
const todoTasks = ref<ApprovalTaskVO[]>([])
const doneTasks = ref<ApprovalTaskVO[]>([])
const orders = ref<OaApprovalOrder[]>([])
const processes = ref<ProcessDefinitionVO[]>([])
const transferCandidates = ref<OaTransferCandidate[]>([])
const selectedOrderIds = ref<number[]>([])
const oaStats = reactive<OaStatsVO>({
  todoCount: 0,
  doneTodayCount: 0,
  highRiskPendingCount: 0,
  overdueCount: 0,
  myPendingCount: 0
})

const filters = reactive({
  bizType: '',
  status: '',
  riskLevel: '',
  keyword: ''
})

const pagination = reactive({
  current: 1,
  pageSize: 10
})

const newDrawerVisible = ref(false)
const flowCopilotVisible = ref(false)
const resubmittingOrderId = ref<number | null>(null)
const submittingOrder = ref(false)
const uploadingAttach = ref(false)
const attachInputRef = ref<HTMLInputElement | null>(null)
const newForm = reactive({
  bizType: 'EXPENSE',
  processKey: '',
  formTemplateId: undefined as number | undefined,
  title: '',
  amount: 1200,
  city: '上海',
  days: 2,
  leaveType: 'ANNUAL',
  itemSpec: '',
  reason: '',
  ccUserIds: [] as number[],
  attachments: [] as OaAttachment[]
})

interface DynamicFormField {
  key: string
  label: string
  type: 'input' | 'textarea' | 'number' | 'select' | 'radio' | 'date' | 'switch'
  required?: boolean
  placeholder?: string
  options?: string[]
  defaultValue?: any
  width?: 'half' | 'full'
  min?: number
}

interface DynamicFormTemplate {
  id: number
  formCode: string
  name: string
  processKey?: string
  schemaJson: string
  version: number
}

const dynamicForms = ref<DynamicFormTemplate[]>([])
const dynamicFormValues = reactive<Record<string, any>>({})

const activeDynamicFields = computed<DynamicFormField[]>(() => {
  const tpl = dynamicForms.value.find((f) => f.id === newForm.formTemplateId)
  if (!tpl) return []
  try {
    const parsed = JSON.parse(tpl.schemaJson)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
})

const activeFormDataEntries = computed(() => {
  if (!activeOrder.value?.formDataJson) return []
  try {
    const raw = JSON.parse(activeOrder.value.formDataJson)
    if (!raw || typeof raw !== 'object') return []
    const tpl = dynamicForms.value.find((f) => f.id === activeOrder.value?.formTemplateId)
    const labelMap: Record<string, string> = {}
    if (tpl) {
      try {
        const schema = JSON.parse(tpl.schemaJson)
        if (Array.isArray(schema)) {
          schema.forEach((f: any) => {
            if (f?.key && f?.label) labelMap[f.key] = f.label
          })
        }
      } catch {
        // ignore
      }
    }
    return Object.entries(raw).map(([k, v]) => ({
      key: k,
      label: labelMap[k] || k,
      value: typeof v === 'boolean' ? (v ? '是' : '否') : String(v ?? '-')
    }))
  } catch {
    return []
  }
})

async function loadDynamicForms() {
  try {
    const { data } = await request.get<ApiResult<DynamicFormTemplate[]>>('/oa/forms/enabled')
    dynamicForms.value = data.data || []
  } catch {
    dynamicForms.value = []
  }
}

function onDynamicFormChange(val: any) {
  Object.keys(dynamicFormValues).forEach((k) => delete dynamicFormValues[k])
  const tpl = dynamicForms.value.find((f) => f.id === val)
  if (!tpl) return
  if (tpl.processKey) {
    newForm.processKey = tpl.processKey
  }
  if (!newForm.title.trim()) {
    newForm.title = `${tpl.name}申请`
  }
  try {
    const fields: DynamicFormField[] = JSON.parse(tpl.schemaJson)
    fields.forEach((f) => {
      if (f.defaultValue !== undefined) {
        dynamicFormValues[f.key] = f.defaultValue
      }
    })
  } catch {
    // ignore
  }
}

const detailVisible = ref(false)
const activeOrder = ref<OaApprovalOrder | null>(null)
const timeline = ref<ProcessTimelineVO[]>([])
const diagram = ref<OaDiagramVO | null>(null)
const loadingTimeline = ref(false)
const reAuditing = ref(false)
const processingTask = ref(false)
const transferring = ref(false)
const withdrawing = ref(false)
const reminding = ref(false)
const taskComment = ref('')
const transferTarget = ref('')

const baseColumns: PrimaryTableCol<OaApprovalOrder>[] = [
  { colKey: 'orderNo', title: '单号', width: 176, ellipsis: true },
  { colKey: 'bizType', title: '类型', width: 96 },
  { colKey: 'title', title: '审批标题', minWidth: 180, ellipsis: true },
  { colKey: 'applicantName', title: '申请人', width: 108, ellipsis: true },
  { colKey: 'amount', title: '金额 / 天数', width: 124, align: 'right' },
  { colKey: 'aiRiskLevel', title: 'AI 风险', width: 100 },
  { colKey: 'currentNode', title: '当前节点', width: 132, ellipsis: true },
  { colKey: 'status', title: '状态', width: 88 },
  { colKey: 'createdAt', title: '提交时间', width: 156 },
  { colKey: 'op', title: '操作', width: 96, fixed: 'right' }
]

const activeColumns = computed<PrimaryTableCol<OaApprovalOrder>[]>(() => {
  if (activeTab.value === 'todo') {
    return [{ colKey: 'row-select', type: 'multiple', width: 46 }, ...baseColumns]
  }
  return baseColumns
})

const processColumns: PrimaryTableCol<ProcessDefinitionVO>[] = [
  { colKey: 'key', title: '流程标识 (Key)', width: 220, ellipsis: true },
  { colKey: 'name', title: '流程名称', minWidth: 220, ellipsis: true },
  { colKey: 'version', title: '版本', width: 92 },
  { colKey: 'activeInstances', title: '活跃运行实例', width: 132, align: 'right' },
  { colKey: 'deploymentId', title: '部署 ID', minWidth: 220, ellipsis: true }
]

const displayRows = computed<OaApprovalOrder[]>(() => {
  if (activeTab.value === 'todo') {
    return todoTasks.value.map((t) => t.order).filter(Boolean)
  }
  if (activeTab.value === 'done') {
    return doneTasks.value.map((t) => t.order).filter(Boolean)
  }
  return orders.value
})

const activeAttachments = computed<OaAttachment[]>(() => {
  const raw = activeOrder.value?.attachmentsJson
  if (!raw) return []
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
})

const diagramBox = computed(() => {
  const ns = diagram.value?.nodes || []
  if (ns.length === 0) return { minX: 0, minY: 0, width: 400, height: 120 }
  const minX = Math.min(...ns.map((n) => n.x))
  const minY = Math.min(...ns.map((n) => n.y))
  const maxX = Math.max(...ns.map((n) => n.x + 148))
  const maxY = Math.max(...ns.map((n) => n.y + 46))
  return {
    minX,
    minY,
    width: Math.max(400, maxX - minX + 36),
    height: Math.max(96, maxY - minY + 36)
  }
})

function diagramNodeState(nodeId: string): 'done' | 'active' | 'pending' {
  if (diagram.value?.activeActivityIds.includes(nodeId)) return 'active'
  if (diagram.value?.completedActivityIds.includes(nodeId)) return 'done'
  return 'pending'
}

function diagramNodeStateLabel(nodeId: string): string {
  const st = diagramNodeState(nodeId)
  if (st === 'active') return '当前处理中'
  if (st === 'done') return '已完成'
  return '待流转'
}

function diagramEdgePath(edge: WorkflowEdge): string {
  const ns = diagram.value?.nodes || []
  const src = ns.find((n) => n.id === edge.source)
  const tgt = ns.find((n) => n.id === edge.target)
  if (!src || !tgt) return ''
  const ox = diagramBox.value.minX - 16
  const oy = diagramBox.value.minY - 16
  const sx = src.x - ox + 148
  const sy = src.y - oy + 23
  const tx = tgt.x - ox
  const ty = tgt.y - oy + 23
  const dx = Math.max(24, Math.abs(tx - sx) * 0.45)
  return `M ${sx} ${sy} C ${sx + dx} ${sy}, ${tx - dx} ${ty}, ${tx} ${ty}`
}

function isDiagramEdgeDone(edge: WorkflowEdge): boolean {
  const srcDone = diagram.value?.completedActivityIds.includes(edge.source)
  const tgtDoneOrActive =
    diagram.value?.completedActivityIds.includes(edge.target) ||
    diagram.value?.activeActivityIds.includes(edge.target)
  return Boolean(srcDone && tgtDoneOrActive)
}

const pagedRows = computed<OaApprovalOrder[]>(() => {
  const start = (pagination.current - 1) * pagination.pageSize
  return displayRows.value.slice(start, start + pagination.pageSize)
})

const activeTask = computed(() => {
  if (!activeOrder.value) return null
  return findTaskForOrder(activeOrder.value.id)
})

function findTaskForOrder(orderId: number): ApprovalTaskVO | null {
  return todoTasks.value.find((t) => t.order?.id === orderId) || null
}

function onSelectChange(keys: Array<string | number>) {
  selectedOrderIds.value = keys.map((k) => Number(k)).filter((n) => !Number.isNaN(n))
}

function leaveTypeLabel(t?: string) {
  const map: Record<string, string> = {
    ANNUAL: '年假',
    SICK: '病假',
    PERSONAL: '事假',
    COMPENSATORY: '调休'
  }
  return t ? map[t] || t : '请假'
}

async function loadTodo() {
  const { data } = await request.get<ApiResult<ApprovalTaskVO[]>>('/oa/approvals/todo')
  todoTasks.value = data.data || []
  selectedOrderIds.value = []
}

async function loadDone() {
  const { data } = await request.get<ApiResult<ApprovalTaskVO[]>>('/oa/approvals/done')
  doneTasks.value = data.data || []
}

async function loadStats() {
  try {
    const { data } = await request.get<ApiResult<OaStatsVO>>('/oa/approvals/stats')
    if (data.data) {
      Object.assign(oaStats, data.data)
    }
  } catch {
    // ignore stats errors
  }
}

async function loadOrders() {
  if (activeTab.value === 'todo' || activeTab.value === 'done' || activeTab.value === 'processes') return
  loading.value = true
  try {
    const endpoint = activeTab.value === 'mine' ? '/oa/approvals/mine' : '/oa/approvals/all'
    const params: Record<string, string> = {}
    if (filters.bizType) params.bizType = filters.bizType
    if (filters.status) params.status = filters.status
    if (filters.riskLevel) params.riskLevel = filters.riskLevel
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    const { data } = await request.get<ApiResult<OaApprovalOrder[]>>(endpoint, { params })
    orders.value = data.data || []
    pagination.current = 1
  } finally {
    loading.value = false
  }
}

async function loadProcesses() {
  loadingProcesses.value = true
  try {
    const { data } = await request.get<ApiResult<ProcessDefinitionVO[]>>('/oa/processes')
    processes.value = data.data || []
  } finally {
    loadingProcesses.value = false
  }
}

async function loadCurrent() {
  loading.value = true
  try {
    await Promise.all([loadTodo(), loadDone(), loadStats()])
    if (activeTab.value === 'processes') {
      await loadProcesses()
    } else if (activeTab.value !== 'todo' && activeTab.value !== 'done') {
      await loadOrders()
    }
    pagination.current = 1
  } finally {
    loading.value = false
  }
}

function onTabChange(val: TabValue) {
  activeTab.value = String(val) as 'todo' | 'done' | 'mine' | 'all' | 'processes'
  selectedOrderIds.value = []
  pagination.current = 1
  loadCurrent()
}

function jumpHighRiskPending() {
  activeTab.value = 'all'
  filters.status = 'PENDING'
  filters.riskLevel = 'HIGH'
  loadCurrent()
}

async function batchApproveSelected() {
  const taskIds = selectedOrderIds.value
    .map((oid) => findTaskForOrder(oid)?.taskId)
    .filter((tid): tid is string => Boolean(tid))
  if (taskIds.length === 0) return

  batchApproving.value = true
  try {
    await request.post('/oa/approvals/tasks/batch-complete', {
      taskIds,
      approved: true,
      comment: '批量同意通过'
    })
    MessagePlugin.success(`已批量同意 ${taskIds.length} 项待办任务`)
    selectedOrderIds.value = []
    await Promise.all([loadCurrent(), loadProcesses()])
  } finally {
    batchApproving.value = false
  }
}

function openNewDrawer() {
  resubmittingOrderId.value = null
  newForm.bizType = 'EXPENSE'
  newForm.processKey = ''
  newForm.formTemplateId = undefined
  Object.keys(dynamicFormValues).forEach((k) => delete dynamicFormValues[k])
  newForm.title = ''
  newForm.amount = 1200
  newForm.city = '上海'
  newForm.days = 2
  newForm.leaveType = 'ANNUAL'
  newForm.itemSpec = ''
  newForm.reason = ''
  newForm.ccUserIds = []
  newForm.attachments = []
  newDrawerVisible.value = true
  if (processes.value.length === 0) {
    loadProcesses()
  }
}

function triggerAttachUpload() {
  attachInputRef.value?.click()
}

async function onAttachmentFilePicked(ev: Event) {
  const input = ev.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  uploadingAttach.value = true
  try {
    const fd = new FormData()
    fd.append('file', file)
    const { data } = await request.post<ApiResult<SysFileRecord>>('/oa/approvals/attachments', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    if (data.data) {
      newForm.attachments.push({
        id: data.data.id,
        name: data.data.originalName,
        size: data.data.fileSize,
        ext: data.data.fileExt
      })
      MessagePlugin.success(`附件 ${data.data.originalName} 已上传`)
    }
  } finally {
    uploadingAttach.value = false
    input.value = ''
  }
}

function removeNewAttachment(idx: number) {
  newForm.attachments.splice(idx, 1)
}

async function downloadAttachment(att: OaAttachment) {
  const res = await request.get(`/oa/approvals/attachments/${att.id}/download`, { responseType: 'blob' })
  const url = URL.createObjectURL(new Blob([res.data]))
  const a = document.createElement('a')
  a.href = url
  a.download = att.name
  a.click()
  URL.revokeObjectURL(url)
}

function resubmitFromOrder(order: OaApprovalOrder, inplace = false) {
  detailVisible.value = false
  openNewDrawer()
  resubmittingOrderId.value = inplace ? order.id : null
  newForm.bizType = order.bizType
  newForm.processKey = order.processKey || ''
  newForm.title = inplace ? order.title : (order.title.endsWith('（重提）') ? order.title : `${order.title}（重提）`)
  newForm.amount = Number(order.amount || 0)
  newForm.city = order.city || ''
  newForm.days = order.days || 1
  newForm.leaveType = order.leaveType || 'ANNUAL'
  newForm.itemSpec = order.itemSpec || ''
  newForm.reason = order.reason || ''
  try {
    const parsed = order.attachmentsJson ? JSON.parse(order.attachmentsJson) : []
    newForm.attachments = Array.isArray(parsed) ? parsed : []
  } catch {
    newForm.attachments = []
  }
}

async function submitOrder() {
  if (!newForm.title.trim() || !newForm.reason.trim()) {
    MessagePlugin.warning('请填写审批标题与申请事由')
    return
  }
  submittingOrder.value = true
  try {
    const payload = {
      bizType: newForm.bizType,
      processKey: newForm.processKey || undefined,
      formTemplateId: newForm.bizType === 'CUSTOM' ? newForm.formTemplateId : undefined,
      formDataJson: newForm.bizType === 'CUSTOM' ? JSON.stringify(dynamicFormValues) : undefined,
      title: newForm.title.trim(),
      amount: newForm.bizType === 'LEAVE' || newForm.bizType === 'CUSTOM' ? 0 : newForm.amount,
      city: newForm.bizType === 'EXPENSE' ? newForm.city.trim() : null,
      days: newForm.bizType === 'PURCHASE' || newForm.bizType === 'CONTRACT' || newForm.bizType === 'MAJOR_CONTRACT' ? 1 : newForm.days,
      leaveType: newForm.bizType === 'LEAVE' ? newForm.leaveType : null,
      itemSpec: newForm.bizType === 'PURCHASE' || newForm.bizType === 'CONTRACT' || newForm.bizType === 'MAJOR_CONTRACT' ? newForm.itemSpec.trim() : null,
      reason: newForm.reason.trim(),
      attachmentsJson: newForm.attachments.length > 0 ? JSON.stringify(newForm.attachments) : null,
      ccUserIds: newForm.ccUserIds.length > 0 ? newForm.ccUserIds.join(',') : null
    }
    const url = resubmittingOrderId.value ? `/oa/approvals/${resubmittingOrderId.value}/resubmit` : '/oa/approvals'
    const { data } = await request.post<ApiResult<OaApprovalOrder>>(url, payload)
    MessagePlugin.success(
      resubmittingOrderId.value
        ? `单据 ${data.data.orderNo} 已修改重提，AI 预审将在后台异步刷新`
        : `单据 ${data.data.orderNo} 已提交，AI 预审将在后台异步执行`
    )
    resubmittingOrderId.value = null
    newDrawerVisible.value = false
    activeTab.value = 'mine'
    await Promise.all([loadCurrent(), loadProcesses()])
    await openDetail(data.data)
  } finally {
    submittingOrder.value = false
  }
}

async function onCopilotActionExecuted() {
  await Promise.all([loadCurrent(), loadProcesses()])
}

async function returnTask() {
  if (!activeTask.value) return
  processingTask.value = true
  try {
    const { data } = await request.post<ApiResult<OaApprovalOrder>>(
      `/oa/approvals/tasks/${activeTask.value.taskId}/return`,
      { approved: false, comment: taskComment.value.trim() || '请补充材料后重新提交' }
    )
    activeOrder.value = data.data
    taskComment.value = ''
    MessagePlugin.success('已退回给申请人修改重提')
    await Promise.all([loadCurrent(), loadTimeline(data.data.id), loadDiagram(data.data.id)])
  } finally {
    processingTask.value = false
  }
}

function onRowClick(ctx: RowEventContext<OaApprovalOrder>) {
  openDetail(ctx.row)
}

let auditPollTimer: number | null = null

function stopAuditPolling() {
  if (auditPollTimer !== null) {
    window.clearInterval(auditPollTimer)
    auditPollTimer = null
  }
}

function startAuditPollingIfNeeded(order: OaApprovalOrder) {
  stopAuditPolling()
  if ((order.aiRiskLevel || '').toUpperCase() !== 'AUDITING') {
    return
  }
  let attempts = 0
  auditPollTimer = window.setInterval(async () => {
    attempts++
    if (!detailVisible.value || !activeOrder.value || activeOrder.value.id !== order.id || attempts > 8) {
      stopAuditPolling()
      return
    }
    try {
      const { data } = await request.get<ApiResult<OaApprovalOrder>>(`/oa/approvals/${order.id}`)
      if (data.data) {
        activeOrder.value = data.data
        if ((data.data.aiRiskLevel || '').toUpperCase() !== 'AUDITING') {
          stopAuditPolling()
          await loadCurrent()
        }
      }
    } catch {
      stopAuditPolling()
    }
  }, 2500)
}

watch(detailVisible, (open) => {
  if (!open) {
    stopAuditPolling()
  }
})

onBeforeUnmount(() => {
  stopAuditPolling()
})

async function openDetail(order: OaApprovalOrder) {
  activeOrder.value = order
  taskComment.value = ''
  transferTarget.value = ''
  diagram.value = null
  detailVisible.value = true
  await Promise.all([loadTimeline(order.id), loadDiagram(order.id)])
  startAuditPollingIfNeeded(order)
}

async function loadDiagram(orderId: number) {
  try {
    const { data } = await request.get<ApiResult<OaDiagramVO>>(`/oa/approvals/${orderId}/diagram`)
    diagram.value = data.data || null
  } catch {
    diagram.value = null
  }
}

async function remindOrder() {
  if (!activeOrder.value) return
  reminding.value = true
  try {
    await request.post(`/oa/approvals/${activeOrder.value.id}/remind`)
    MessagePlugin.success('已向当前审批节点发送催办提醒')
  } finally {
    reminding.value = false
  }
}

async function openDetailById(id: number) {
  const { data } = await request.get<ApiResult<OaApprovalOrder>>(`/oa/approvals/${id}`)
  if (data.data) {
    await openDetail(data.data)
  }
}

async function loadTimeline(orderId: number) {
  loadingTimeline.value = true
  try {
    const { data } = await request.get<ApiResult<ProcessTimelineVO[]>>(`/oa/approvals/${orderId}/timeline`)
    timeline.value = data.data || []
  } finally {
    loadingTimeline.value = false
  }
}

async function reAuditOrder() {
  if (!activeOrder.value) return
  reAuditing.value = true
  try {
    const { data } = await request.post<ApiResult<OaApprovalOrder>>(`/oa/approvals/${activeOrder.value.id}/re-audit`)
    activeOrder.value = data.data
    MessagePlugin.success('已重新完成 AI 合规预审')
    await loadCurrent()
  } finally {
    reAuditing.value = false
  }
}

async function completeTask(approved: boolean) {
  if (!activeTask.value) return
  processingTask.value = true
  try {
    const { data } = await request.post<ApiResult<OaApprovalOrder>>(
      `/oa/approvals/tasks/${activeTask.value.taskId}/complete`,
      { approved, comment: taskComment.value.trim() || (approved ? '同意' : '驳回') }
    )
    activeOrder.value = data.data
    taskComment.value = ''
    MessagePlugin.success(approved ? '已同意通过' : '已驳回该审批单')
    await Promise.all([loadCurrent(), loadProcesses()])
    await Promise.all([loadTimeline(data.data.id), loadDiagram(data.data.id)])
  } finally {
    processingTask.value = false
  }
}

async function transferTask() {
  if (!activeTask.value || !transferTarget.value) return
  transferring.value = true
  try {
    const { data } = await request.post<ApiResult<OaApprovalOrder>>(
      `/oa/approvals/tasks/${activeTask.value.taskId}/transfer`,
      { targetUsername: transferTarget.value, comment: taskComment.value.trim() || '任务转交处理' }
    )
    activeOrder.value = data.data
    transferTarget.value = ''
    MessagePlugin.success('审批任务已转交')
    await loadCurrent()
    await loadTimeline(data.data.id)
  } finally {
    transferring.value = false
  }
}

async function withdrawOrder() {
  if (!activeOrder.value) return
  withdrawing.value = true
  try {
    const { data } = await request.post<ApiResult<OaApprovalOrder>>(`/oa/approvals/${activeOrder.value.id}/withdraw`)
    activeOrder.value = data.data
    MessagePlugin.success('审批单已撤回')
    await Promise.all([loadCurrent(), loadProcesses()])
    await Promise.all([loadTimeline(data.data.id), loadDiagram(data.data.id)])
  } finally {
    withdrawing.value = false
  }
}

function escapeHtml(val?: string | number | null): string {
  return String(val ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function printApprovalArchive() {
  if (!activeOrder.value) return
  const o = activeOrder.value
  const win = window.open('', '_blank', 'width=860,height=920')
  if (!win) {
    MessagePlugin.warning('浏览器拦截了打印窗口，请允许弹窗后重试')
    return
  }

  const extraRow =
    o.bizType === 'EXPENSE'
      ? `<tr><th>出差城市</th><td>${escapeHtml(o.city || '-')}</td><th>住宿晚数</th><td>${escapeHtml(o.days || 1)} 晚</td></tr>`
      : o.bizType === 'LEAVE'
        ? `<tr><th>请假类型</th><td>${escapeHtml(leaveTypeLabel(o.leaveType))}</td><th>请假天数</th><td>${escapeHtml(o.days || 1)} 天</td></tr>`
        : `<tr><th>规格/条款</th><td colspan="3">${escapeHtml(o.itemSpec || '-')}</td></tr>`

  const tlRows =
    timeline.value.length > 0
      ? timeline.value
          .map(
            (n) => `<tr>
              <td>${escapeHtml(n.activityName || n.activityId)}</td>
              <td>${escapeHtml(n.status === 'COMPLETED' ? '已完成' : '处理中')}</td>
              <td>${escapeHtml(n.assignee || '-')}</td>
              <td>${escapeHtml(n.comment || '-')}</td>
              <td>${escapeHtml(formatDateTime(n.endTime || n.startTime))}</td>
            </tr>`
          )
          .join('')
      : '<tr><td colspan="5" style="text-align:center;color:#64748b">暂无流程节点记录</td></tr>'

  const html = `<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <title>OA 审批归档单 - ${escapeHtml(o.orderNo)}</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, "PingFang SC", "Microsoft YaHei", sans-serif; color: #0f172a; padding: 28px 36px; margin: 0; font-size: 13px; line-height: 1.6; }
    .head { display: flex; justify-content: space-between; align-items: flex-end; border-bottom: 2px solid #0f172a; padding-bottom: 12px; margin-bottom: 20px; }
    .head h1 { margin: 0; font-size: 20px; }
    .head-meta { font-size: 12px; color: #475569; text-align: right; }
    h2 { font-size: 14px; margin: 20px 0 8px; padding-left: 8px; border-left: 3px solid #0052d9; }
    table { width: 100%; border-collapse: collapse; margin-bottom: 12px; }
    th, td { border: 1px solid #cbd5e1; padding: 8px 10px; text-align: left; vertical-align: top; }
    th { background: #f8fafc; color: #334155; font-weight: 600; width: 16%; white-space: nowrap; }
    .reason { border: 1px solid #cbd5e1; padding: 10px 12px; background: #fff; white-space: pre-wrap; }
    .foot { margin-top: 28px; display: flex; justify-content: space-between; font-size: 12px; color: #64748b; border-top: 1px dashed #cbd5e1; padding-top: 10px; }
    @media print { body { padding: 0; } }
  </style>
</head>
<body>
  <div class="head">
    <div>
      <h1>YoosooRAG 企业 OA 审批归档单</h1>
      <div style="margin-top:4px;color:#475569;">${escapeHtml(o.title)}</div>
    </div>
    <div class="head-meta">
      <div>单号：${escapeHtml(o.orderNo)}</div>
      <div>打印时间：${escapeHtml(formatDateTime(new Date()))}</div>
    </div>
  </div>

  <h2>一、审批单基本信息</h2>
  <table>
    <tr>
      <th>业务类型</th><td>${escapeHtml(bizTypeLabel(o.bizType))}</td>
      <th>流程状态</th><td>${escapeHtml(orderStatusMeta(o.status).label)}</td>
    </tr>
    <tr>
      <th>申请人</th><td>${escapeHtml(o.applicantName || `#${o.applicantId}`)}</td>
      <th>当前节点</th><td>${escapeHtml(o.currentNode || '-')}</td>
    </tr>
    <tr>
      <th>${o.bizType === 'LEAVE' ? '请假天数' : '申请金额'}</th>
      <td>${escapeHtml(o.bizType === 'LEAVE' ? `${o.days || 1} 天` : formatMoney(o.amount))}</td>
      <th>提交时间</th><td>${escapeHtml(formatDateTime(o.createdAt))}</td>
    </tr>
    ${extraRow}
  </table>
  <div class="reason"><strong>申请事由：</strong>${escapeHtml(o.reason)}</div>

  <h2>二、AI 合规预审报告</h2>
  <table>
    <tr><th>风险评级</th><td colspan="3">${escapeHtml(riskMeta(o.aiRiskLevel).label)}</td></tr>
    <tr><th>风险结论</th><td colspan="3">${escapeHtml(o.aiAuditSummary || '暂无结论')}</td></tr>
    <tr><th>命中制度条款</th><td colspan="3">${escapeHtml(o.aiMatchedRule || '未匹配到特定超标条款')}</td></tr>
    <tr><th>审批处置建议</th><td colspan="3">${escapeHtml(o.aiSuggestion || '-')}</td></tr>
  </table>

  <h2>三、Flowable 流程流转时间轴</h2>
  <table>
    <thead>
      <tr>
        <th style="width:20%">流程节点</th>
        <th style="width:12%">状态</th>
        <th style="width:16%">处理人</th>
        <th>审批意见</th>
        <th style="width:20%">时间</th>
      </tr>
    </thead>
    <tbody>${tlRows}</tbody>
  </table>

  <div class="foot">
    <span>归档系统：YoosooRAG AI 制度与审批平台</span>
    <span>操作人：${escapeHtml(authStore.user?.nickname || authStore.user?.username || '-')}</span>
  </div>
</body>
</html>`

  win.document.open()
  win.document.write(html)
  win.document.close()
  win.focus()
  setTimeout(() => {
    win.print()
  }, 200)
}

async function exportCsv() {
  exporting.value = true
  try {
    const params: Record<string, string> = {}
    if (filters.bizType) params.bizType = filters.bizType
    if (filters.status) params.status = filters.status
    if (filters.riskLevel) params.riskLevel = filters.riskLevel
    if (filters.keyword.trim()) params.keyword = filters.keyword.trim()
    const res = await request.get('/oa/approvals/export', { params, responseType: 'blob' })
    const blob = new Blob([res.data], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'oa-approvals.csv'
    a.click()
    URL.revokeObjectURL(url)
    MessagePlugin.success('CSV 导出已开始')
  } finally {
    exporting.value = false
  }
}

async function loadUsersForTransfer() {
  try {
    const { data } = await request.get<ApiResult<OaTransferCandidate[]>>('/oa/approvals/transfer-candidates')
    transferCandidates.value = (data.data || []).filter((u) => !u.isSelf)
  } catch {
    transferCandidates.value = []
  }
}

onMounted(async () => {
  const tab = String(route.query.tab || '')
  if (tab === 'todo' || tab === 'done' || tab === 'mine' || tab === 'all' || tab === 'processes') {
    activeTab.value = tab
  }
  if (route.query.risk) {
    filters.riskLevel = String(route.query.risk)
  }
  await Promise.all([loadCurrent(), loadProcesses(), loadUsersForTransfer(), loadDynamicForms()])
  if (route.query.fromContract === '1') {
    openNewDrawer()
    const biz = String(route.query.bizType || 'CONTRACT')
    newForm.bizType = biz === 'MAJOR_CONTRACT' ? 'MAJOR_CONTRACT' : 'CONTRACT'
    newForm.title = String(route.query.title || '合同用印审批')
    newForm.amount = Number(route.query.amount || 50000)
    newForm.itemSpec = String(route.query.itemSpec || '')
    newForm.reason = '源自可视化合同画板一键发起，请结合合同条款与预算进行合规审批。'
  } else if (route.query.prefillTitle) {
    openNewDrawer()
    newForm.title = String(route.query.prefillTitle)
    const biz = String(route.query.prefillBizType || '')
    if (biz === 'EXPENSE' || biz === 'LEAVE' || biz === 'PURCHASE' || biz === 'CONTRACT') {
      newForm.bizType = biz
    }
    if (route.query.prefillReason) {
      newForm.reason = String(route.query.prefillReason)
    }
  } else if (route.query.new === '1') {
    openNewDrawer()
  }
  if (route.query.orderId) {
    const oid = Number(route.query.orderId)
    if (!Number.isNaN(oid)) {
      await openDetailById(oid)
    }
  }
})
</script>

<style scoped>
.top-bar {
  border-bottom: 1px solid var(--ys-border);
  padding-bottom: 8px;
  margin-bottom: 14px;
}

.tab-strip :deep(.t-tabs__nav-container.t-is-top::after) {
  display: none;
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.proc-desc {
  font-size: 13px;
  color: var(--ys-ink-secondary);
}

.time-cell {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.dyn-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 14px;
  padding: 12px;
  margin-bottom: 12px;
  background: #f8fafc;
  border: 1px dashed #cbd5e1;
  border-radius: 8px;
}

.oa-modal-scroll {
  max-height: 68vh;
  overflow-y: auto;
  padding: 2px 4px 4px 0;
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

.detail-drawer-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding-right: 12px;
}

.detail-drawer-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 15px;
  font-weight: 600;
}

.detail-stack {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.detail-meta-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 16px;
  padding: 14px 16px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
}

.meta-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.meta-label {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.meta-value {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ys-ink-primary);
}

.amount-strong {
  font-size: 15px;
  font-weight: 700;
}

.detail-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.block-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.reason-text {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--ys-ink-secondary);
  white-space: pre-wrap;
}

.audit-box {
  border: 1px solid var(--ys-border-strong);
  border-radius: 8px;
  padding: 14px 16px;
  background: var(--ys-bg-surface);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.audit-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.audit-head-left {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
}

.audit-icon {
  color: var(--ys-brand);
}

.audit-dl {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.audit-row {
  display: grid;
  grid-template-columns: 92px minmax(0, 1fr);
  gap: 10px;
  font-size: 13px;
}

.audit-row dt {
  color: var(--ys-ink-muted);
}

.audit-row dd {
  margin: 0;
  color: var(--ys-ink-primary);
  line-height: 1.55;
}

.flow-timeline {
  padding-top: 6px;
}

.tl-node {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.tl-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13.5px;
}

.tl-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
}

.tl-empty {
  margin: 0;
  font-size: 13px;
  color: var(--ys-ink-muted);
}

.action-panel {
  border-top: 1px solid var(--ys-border);
  padding-top: 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.action-buttons {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.transfer-group {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 6px;
}

.withdraw-bar {
  border-top: 1px solid var(--ys-border);
  padding-top: 14px;
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.oa-kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}

.oa-kpi-item {
  background: var(--ys-bg-surface);
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 12px 16px;
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  cursor: pointer;
  transition: border-color 0.16s ease, background 0.16s ease;
}

.oa-kpi-item:hover {
  border-color: var(--ys-brand);
}

.oa-kpi-label {
  font-size: 13px;
  color: var(--ys-ink-secondary);
}

.oa-kpi-val {
  font-size: 22px;
  font-weight: 700;
  color: var(--ys-ink-primary);
}

.oa-kpi-item.is-danger .oa-kpi-val {
  color: #d54941;
}

.oa-kpi-item.is-warn .oa-kpi-val {
  color: #e37318;
}

.attach-uploader {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.attach-hidden-input {
  display: none;
}

.attach-tip {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.attach-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-top: 8px;
  width: 100%;
}

.attach-chip {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 10px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 6px;
  font-size: 13px;
}

.attach-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.diagram-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.diagram-legend {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 12px;
  color: var(--ys-ink-secondary);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.legend-item .dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
}

.legend-item .dot.done {
  background: #16a34a;
}

.legend-item .dot.active {
  background: #0052d9;
}

.legend-item .dot.pending {
  background: #cbd5e1;
}

.diagram-viewport {
  overflow-x: auto;
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  background: var(--ys-bg-subtle);
  padding: 8px;
}

.diagram-svg {
  display: block;
}

.dg-node-rect {
  fill: #ffffff;
  stroke: #cbd5e1;
  stroke-width: 1.5;
}

.dg-node-rect.done {
  fill: #f0fdf4;
  stroke: #16a34a;
}

.dg-node-rect.active {
  fill: #eff6ff;
  stroke: #0052d9;
  stroke-width: 2;
}

.dg-node-title {
  font-size: 12px;
  font-weight: 600;
  fill: #0f172a;
}

.dg-node-sub {
  font-size: 10.5px;
  fill: #64748b;
}

@media (max-width: 760px) {
  .oa-kpi-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 540px) {
  .form-row-2,
  .detail-meta-grid {
    grid-template-columns: 1fr;
  }
}
</style>
