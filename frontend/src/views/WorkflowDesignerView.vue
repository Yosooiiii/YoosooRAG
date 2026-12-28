<template>
  <div class="wf-studio">
    <header class="wf-toolbar">
      <div class="wf-toolbar-left">
        <t-select
          :value="modelSelectValue"
          size="small"
          style="width: 230px"
          placeholder="选择已保存流程模型"
          @change="onModelSelectChange"
        >
          <t-option value="__NEW__" label="+ 新建空白流程" />
          <t-option
            v-for="m in models"
            :key="m.id"
            :value="String(m.id)"
            :label="`${m.name}${m.deployed ? ` (v${m.version || 1})` : ' · 草稿'}`"
          />
        </t-select>

        <t-dropdown :options="templateDropdownOptions" trigger="click" @click="onTemplateClick">
          <t-button size="small" variant="outline">
            载入示范模板
            <template #suffix><ChevronDownIcon /></template>
          </t-button>
        </t-dropdown>

        <t-button size="small" theme="primary" variant="outline" @click="aiDrawerVisible = true">
          <template #icon><CpuIcon /></template>
          AI 生成流程
        </t-button>

        <t-tag v-if="meta.deployed" size="small" variant="light" theme="success">
          已部署 v{{ meta.version || 1 }}
        </t-tag>
        <t-tag v-else size="small" variant="light" theme="default">草稿</t-tag>
      </div>

      <div class="wf-toolbar-right">
        <div class="wf-zoom-group">
          <t-button size="small" variant="text" shape="square" title="缩小" @click="adjustZoom(-0.1)">
            <template #icon><ZoomOutIcon /></template>
          </t-button>
          <span class="wf-zoom-val tabular-nums">{{ Math.round(zoom * 100) }}%</span>
          <t-button size="small" variant="text" shape="square" title="放大" @click="adjustZoom(0.1)">
            <template #icon><ZoomInIcon /></template>
          </t-button>
          <t-button size="small" variant="text" title="重置视角" @click="resetView">
            <template #icon><FullscreenExitIcon /></template>
            重置视角
          </t-button>
        </div>

        <t-button size="small" variant="outline" @click="autoLayout">
          <template #icon><LayoutIcon /></template>
          自动排版
        </t-button>

        <t-button size="small" variant="outline" :loading="loadingXml" @click="previewBpmnXml">
          <template #icon><CodeIcon /></template>
          预览 BPMN XML
        </t-button>

        <t-button size="small" variant="outline" :loading="saving" @click="saveModel()">
          <template #icon><SaveIcon /></template>
          保存草稿
        </t-button>

        <t-button size="small" theme="primary" :loading="deploying" @click="deployModel">
          <template #icon><RocketIcon /></template>
          部署到 Flowable
        </t-button>
      </div>
    </header>

    <div class="wf-workspace">
      <aside class="wf-palette">
        <div class="wf-pane-head">节点组件库</div>
        <div class="wf-palette-list">
          <div
            v-for="item in paletteItems"
            :key="item.type"
            class="wf-palette-item"
            :class="`accent-${item.type}`"
            draggable="true"
            @click="addNodeAtCenter(item.type)"
            @dragstart="onPaletteDragStart($event, item.type)"
          >
            <div class="wf-palette-icon">
              <component :is="item.icon" size="16px" />
            </div>
            <div class="wf-palette-info">
              <div class="wf-palette-name">{{ item.title }}</div>
              <div class="wf-palette-desc">{{ item.desc }}</div>
            </div>
          </div>
        </div>

        <div class="wf-palette-hint">
          拖拽移动节点 · 点击节点右侧圆点拉线连接 · 点击连线或节点编辑属性
        </div>
      </aside>

      <main
        ref="canvasRef"
        class="wf-canvas"
        :class="{ 'is-panning': isPanning, 'is-connecting': Boolean(connectingFromId) }"
        :style="canvasGridStyle"
        @pointerdown="onCanvasPointerDown"
        @wheel.prevent="onCanvasWheel"
        @dragover.prevent
        @drop="onCanvasDrop"
      >
        <div
          class="wf-stage"
          :style="{ transform: `translate(${panX}px, ${panY}px) scale(${zoom})` }"
        >
          <svg class="wf-svg-layer" width="1" height="1" overflow="visible">
            <defs>
              <marker
                id="wf-arrow"
                viewBox="0 0 10 10"
                refX="9"
                refY="5"
                markerWidth="7"
                markerHeight="7"
                orient="auto-start-reverse"
              >
                <path d="M 0 1.5 L 10 5 L 0 8.5 z" fill="#7b8494" />
              </marker>
              <marker
                id="wf-arrow-active"
                viewBox="0 0 10 10"
                refX="9"
                refY="5"
                markerWidth="7"
                markerHeight="7"
                orient="auto-start-reverse"
              >
                <path d="M 0 1.5 L 10 5 L 0 8.5 z" fill="#0052d9" />
              </marker>
            </defs>

            <g v-for="edge in edges" :key="edge.id">
              <path
                :d="edgePath(edge)"
                class="wf-edge-hit"
                @pointerdown.stop
                @click.stop="selectEdge(edge.id)"
              />
              <path
                :d="edgePath(edge)"
                class="wf-edge-line"
                :class="{ selected: selectedEdgeId === edge.id }"
                :marker-end="selectedEdgeId === edge.id ? 'url(#wf-arrow-active)' : 'url(#wf-arrow)'"
              />
            </g>

            <path
              v-if="connectingPreviewPath"
              :d="connectingPreviewPath"
              class="wf-edge-preview"
              marker-end="url(#wf-arrow-active)"
            />
          </svg>

          <button
            v-for="edge in edges"
            :key="`pill-${edge.id}`"
            v-show="edge.label || edge.condition"
            type="button"
            class="wf-edge-pill"
            :class="{ selected: selectedEdgeId === edge.id }"
            :style="edgeMidStyle(edge)"
            @pointerdown.stop
            @click.stop="selectEdge(edge.id)"
          >
            {{ edge.label || edge.condition }}
          </button>

          <div
            v-for="node in nodes"
            :key="node.id"
            class="wf-node"
            :class="[`type-${node.type}`, { selected: selectedNodeId === node.id, 'connect-target': connectingFromId && connectingFromId !== node.id && node.type !== 'startEvent' }]"
            :style="{ left: `${node.x}px`, top: `${node.y}px`, width: `${NODE_W}px`, height: `${NODE_H}px` }"
            @pointerdown.stop="onNodePointerDown($event, node)"
            @click.stop="onNodeClick(node)"
          >
            <div
              v-if="node.type !== 'startEvent'"
              class="wf-port wf-port-in"
              title="连线入口"
              @pointerup.stop="finishConnectTo(node)"
            />

            <div class="wf-node-body">
              <div class="wf-node-icon">
                <component :is="nodeIcon(node.type)" size="15px" />
              </div>
              <div class="wf-node-text">
                <div class="wf-node-title" :title="node.label">{{ node.label }}</div>
                <div class="wf-node-sub" :title="nodeSubtitle(node)">{{ nodeSubtitle(node) }}</div>
              </div>
            </div>

            <div
              v-if="node.type !== 'endEvent'"
              class="wf-port wf-port-out"
              :class="{ active: connectingFromId === node.id }"
              title="拖拽或点击连线"
              @pointerdown.stop.prevent="startConnect($event, node)"
            />

            <button
              v-if="selectedNodeId === node.id"
              type="button"
              class="wf-node-del"
              title="删除节点"
              @pointerdown.stop
              @click.stop="deleteNode(node.id)"
            >
              <CloseCircleIcon size="15px" />
            </button>
          </div>
        </div>

        <div v-if="connectingFromId" class="wf-connect-banner">
          正在从「{{ findNode(connectingFromId)?.label }}」连线：点击或拖放至目标节点完成连接（Esc 取消）
        </div>
      </main>

      <aside class="wf-inspector">
        <template v-if="selectedNode">
          <div class="wf-pane-head">
            <span>节点属性</span>
            <t-tag size="small" variant="light" :theme="nodeTagTheme(selectedNode.type)">
              {{ nodeTypeLabel(selectedNode.type) }}
            </t-tag>
          </div>
          <div class="wf-inspector-body">
            <t-form label-align="top" class="wf-prop-form">
              <t-form-item label="节点 ID">
                <t-input :model-value="selectedNode.id" disabled class="mono" />
              </t-form-item>
              <t-form-item label="节点名称">
                <t-input v-model="selectedNode.label" placeholder="请输入节点名称" />
              </t-form-item>

              <template v-if="selectedNode.type === 'userTask'">
                <t-form-item label="审批候选角色组">
                  <t-select
                    :value="parseGroups(selectedNode.candidateGroups)"
                    multiple
                    clearable
                    placeholder="选择可办理该节点的角色"
                    @change="onCandidateGroupsChange"
                  >
                    <t-option v-for="r in roleOptions" :key="r.value" :value="r.value" :label="r.label" />
                  </t-select>
                </t-form-item>
                <t-form-item label="指定办理人（可选）">
                  <t-input v-model="selectedNode.assignee" clearable placeholder="留空则按角色组认领" />
                </t-form-item>
              </template>

              <template v-if="selectedNode.type === 'aiAudit'">
                <t-form-item label="Flowable ServiceTask 委托">
                  <div class="wf-delegate-box mono">
                    {{ selectedNode.delegateExpression || '${aiComplianceAuditDelegate}' }}
                  </div>
                </t-form-item>
              </template>
            </t-form>

            <div class="wf-inspector-foot">
              <t-button theme="danger" variant="outline" block @click="deleteNode(selectedNode.id)">
                <template #icon><DeleteIcon /></template>
                删除节点
              </t-button>
            </div>
          </div>
        </template>

        <template v-else-if="selectedEdge">
          <div class="wf-pane-head">
            <span>连线属性</span>
            <t-tag size="small" variant="light" theme="primary">流转条件</t-tag>
          </div>
          <div class="wf-inspector-body">
            <div class="wf-edge-route">
              <span>{{ findNode(selectedEdge.source)?.label || selectedEdge.source }}</span>
              <span class="wf-route-arrow">→</span>
              <span>{{ findNode(selectedEdge.target)?.label || selectedEdge.target }}</span>
            </div>

            <t-form label-align="top" class="wf-prop-form">
              <t-form-item label="连线标签">
                <t-input v-model="selectedEdge.label" clearable placeholder="如：同意 / 驳回 / 金额>5000" />
              </t-form-item>

              <t-form-item label="快捷条件模板">
                <div class="wf-chip-grid">
                  <button
                    v-for="chip in conditionChips"
                    :key="chip.expr"
                    type="button"
                    class="wf-chip"
                    :class="{ active: selectedEdge.condition === chip.expr }"
                    @click="applyConditionChip(selectedEdge, chip)"
                  >
                    {{ chip.label }}
                  </button>
                </div>
              </t-form-item>

              <t-form-item label="UEL 条件表达式">
                <t-input
                  v-model="selectedEdge.condition"
                  clearable
                  placeholder="例如：${approved && amount > 5000}"
                  class="mono"
                />
              </t-form-item>
            </t-form>

            <div class="wf-inspector-foot">
              <t-button theme="danger" variant="outline" block @click="deleteEdge(selectedEdge.id)">
                <template #icon><DeleteIcon /></template>
                删除连线
              </t-button>
            </div>
          </div>
        </template>

        <template v-else>
          <div class="wf-pane-head">
            <span>流程基础属性</span>
            <t-tag size="small" variant="light" :theme="meta.deployed ? 'success' : 'default'">
              {{ meta.deployed ? `v${meta.version || 1}` : '未部署' }}
            </t-tag>
          </div>
          <div class="wf-inspector-body">
            <t-form label-align="top" class="wf-prop-form">
              <t-form-item label="流程标识 (modelKey)">
                <t-input v-model="meta.modelKey" placeholder="如：expense_ai_custom" class="mono" />
              </t-form-item>
              <t-form-item label="流程名称">
                <t-input v-model="meta.name" placeholder="请输入流程名称" />
              </t-form-item>
              <t-form-item label="适用业务类型">
                <t-select v-model="meta.bizType">
                  <t-option value="EXPENSE" label="差旅报销 (EXPENSE)" />
                  <t-option value="LEAVE" label="考勤请假 (LEAVE)" />
                  <t-option value="PURCHASE" label="物资采购 (PURCHASE)" />
                  <t-option value="CONTRACT" label="合同用印 (CONTRACT)" />
                </t-select>
              </t-form-item>
              <t-form-item label="流程说明">
                <t-textarea
                  v-model="meta.description"
                  :autosize="{ minRows: 2, maxRows: 4 }"
                  placeholder="描述适用场景与分级审批规则"
                />
              </t-form-item>
            </t-form>

            <div v-if="meta.processDefinitionId" class="wf-deploy-meta">
              <span class="wf-deploy-label">Process Definition ID</span>
              <span class="wf-deploy-val mono">{{ meta.processDefinitionId }}</span>
            </div>

            <div v-if="currentModelId" class="wf-inspector-foot">
              <t-popconfirm content="确认删除该流程模型草稿？（不影响已运行的历史流程实例）" @confirm="deleteCurrentModel">
                <t-button theme="danger" variant="outline" block :loading="deletingModel">
                  <template #icon><DeleteIcon /></template>
                  删除模型
                </t-button>
              </t-popconfirm>
            </div>
          </div>
        </template>
      </aside>
    </div>

    <t-dialog
      v-model:visible="aiDrawerVisible"
      header="AI 自然语言自动画流程"
      width="580px"
      placement="center"
      :close-btn="true"
      :footer="false"
    >
      <div class="ys-dialog-scroll wf-ai-drawer">
        <p class="wf-ai-intro">
          直接用大白话描述你的审批流转规则（如审批角色、金额或天数条件、是否需要 AI 合规预审），DeepSeek 将自动生成可执行节点与条件连线并渲染到画板。
        </p>

        <div class="wf-ai-examples">
          <div class="wf-ai-label">快速填入需求示例</div>
          <div class="wf-ai-chip-list">
            <button
              v-for="ex in aiPromptExamples"
              :key="ex.title"
              type="button"
              class="wf-ai-chip"
              @click="aiForm.prompt = ex.prompt; aiForm.bizType = ex.bizType"
            >
              <span class="wf-ai-chip-title">{{ ex.title }}</span>
              <span class="wf-ai-chip-desc">{{ ex.prompt }}</span>
            </button>
          </div>
        </div>

        <t-form label-align="top" @submit="generateWorkflowWithAi">
          <t-form-item label="业务类型偏好（可选，留空由 AI 自动识别）">
            <t-select v-model="aiForm.bizType" clearable placeholder="自动识别">
              <t-option value="EXPENSE" label="差旅报销 (EXPENSE)" />
              <t-option value="LEAVE" label="请假申请 (LEAVE)" />
              <t-option value="PURCHASE" label="设备采购 (PURCHASE)" />
              <t-option value="CONTRACT" label="合同用印 (CONTRACT)" />
            </t-select>
          </t-form-item>

          <t-form-item label="描述你的审批流程需求" required-mark>
            <t-textarea
              v-model="aiForm.prompt"
              :autosize="{ minRows: 4, maxRows: 8 }"
              placeholder="例如：员工发起设备采购申请，先经过 AI 合规预审，再由部门经理审批；经理同意后如果金额超过 10000 元或 AI 判定高风险，则必须依次经过财务部复核和综合管理部终审，否则直接通过。"
            />
          </t-form-item>

          <t-button theme="primary" type="submit" block :loading="generatingAi">
            <template #icon><CpuIcon /></template>
            {{ generatingAi ? 'DeepSeek 正在编排节点与条件...' : 'AI 自动绘制流程图' }}
          </t-button>
        </t-form>

        <t-alert
          v-if="aiExplanation"
          theme="success"
          :message="aiExplanation"
          style="margin-top: 14px"
        />
      </div>
    </t-dialog>

    <t-drawer
      v-model:visible="xmlDrawerVisible"
      header="BPMN 2.0 XML 预览"
      size="640px"
      :close-btn="true"
      :footer="false"
    >
      <div class="wf-xml-wrap">
        <div class="wf-xml-bar">
          <span class="wf-xml-tip">由当前画板图结构实时编译生成，可直接部署至 Flowable 7 引擎</span>
          <t-button size="small" variant="outline" @click="copyXml">
            <template #icon><CopyIcon /></template>
            复制 XML
          </t-button>
        </div>
        <pre class="wf-xml-pre mono"><code>{{ previewXml }}</code></pre>
      </div>
    </t-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type DropdownOption, type SelectValue } from 'tdesign-vue-next'
import {
  ChevronDownIcon,
  CloseCircleIcon,
  CodeIcon,
  CopyIcon,
  CpuIcon,
  DeleteIcon,
  ForkIcon,
  FullscreenExitIcon,
  LayoutIcon,
  PlayCircleIcon,
  RocketIcon,
  SaveIcon,
  StopCircleIcon,
  UserCheckedIcon,
  ZoomInIcon,
  ZoomOutIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import type { OaProcessModel, WorkflowEdge, WorkflowGraph, WorkflowNode } from '@/types/api'

const NODE_W = 176
const NODE_H = 64

type NodeType = WorkflowNode['type']

interface PresetTemplate {
  key: string
  name: string
  bizType: string
  description: string
  graph: WorkflowGraph
}

const paletteItems = [
  { type: 'startEvent' as NodeType, title: '开始节点', desc: '流程发起起点', icon: PlayCircleIcon },
  { type: 'aiAudit' as NodeType, title: 'AI 合规预审', desc: '自动调用制度风控引擎', icon: CpuIcon },
  { type: 'userTask' as NodeType, title: '人工审批节点', desc: '按角色组或指定人审批', icon: UserCheckedIcon },
  { type: 'exclusiveGateway' as NodeType, title: '条件分支网关', desc: '按金额/天数/风险路由', icon: ForkIcon },
  { type: 'endEvent' as NodeType, title: '结束节点', desc: '流程归档终点', icon: StopCircleIcon }
]

const roleOptions = [
  { value: 'MANAGER', label: '部门经理 (MANAGER)' },
  { value: 'FINANCE', label: '财务审计 (FINANCE)' },
  { value: 'ADMIN', label: '系统管理员 (ADMIN)' },
  { value: 'EMPLOYEE', label: '普通员工 (EMPLOYEE)' }
]

const conditionChips = [
  { label: '同意', expr: '${approved}' },
  { label: '驳回', expr: '${!approved}' },
  { label: '金额>5000', expr: '${approved && amount > 5000}' },
  { label: '高风险', expr: "${approved && aiRiskLevel == 'HIGH'}" },
  { label: '请假>3天', expr: '${approved && days > 3}' }
]

const presetTemplates: PresetTemplate[] = [
  {
    key: 'expense_ai_custom',
    name: '差旅报销 AI 风控流',
    bizType: 'EXPENSE',
    description: 'AI 合规预审后进入部门经理审批，金额超 5000 或高风险自动转财务复核',
    graph: {
      nodes: [
        { id: 'start_1', type: 'startEvent', label: '发起报销', x: 40, y: 180 },
        { id: 'ai_1', type: 'aiAudit', label: 'AI 合规预审', x: 260, y: 180, delegateExpression: '${aiComplianceAuditDelegate}' },
        { id: 'task_mgr', type: 'userTask', label: '部门经理审批', x: 480, y: 180, candidateGroups: 'MANAGER,ADMIN' },
        { id: 'gw_1', type: 'exclusiveGateway', label: '金额与风险判断', x: 700, y: 180 },
        { id: 'task_fin', type: 'userTask', label: '财务合规复核', x: 940, y: 80, candidateGroups: 'FINANCE,ADMIN' },
        { id: 'end_1', type: 'endEvent', label: '流程结束', x: 1180, y: 180 }
      ],
      edges: [
        { id: 'e_1', source: 'start_1', target: 'ai_1' },
        { id: 'e_2', source: 'ai_1', target: 'task_mgr' },
        { id: 'e_3', source: 'task_mgr', target: 'gw_1' },
        { id: 'e_4', source: 'gw_1', target: 'task_fin', label: '金额>5000', condition: '${approved && amount > 5000}' },
        { id: 'e_5', source: 'gw_1', target: 'end_1', label: '常规通过/驳回', condition: '${!approved || amount <= 5000}' },
        { id: 'e_6', source: 'task_fin', target: 'end_1', label: '复核归档' }
      ]
    }
  },
  {
    key: 'leave_graded_custom',
    name: '请假分级审批流',
    bizType: 'LEAVE',
    description: '3 天以内部门经理直批，超过 3 天自动流转管理员终审',
    graph: {
      nodes: [
        { id: 'start_1', type: 'startEvent', label: '发起请假', x: 40, y: 180 },
        { id: 'ai_1', type: 'aiAudit', label: 'AI 考勤规则预审', x: 260, y: 180, delegateExpression: '${aiComplianceAuditDelegate}' },
        { id: 'task_mgr', type: 'userTask', label: '部门经理审批', x: 480, y: 180, candidateGroups: 'MANAGER,ADMIN' },
        { id: 'gw_1', type: 'exclusiveGateway', label: '请假天数分支', x: 700, y: 180 },
        { id: 'task_adm', type: 'userTask', label: '行政总监复核', x: 940, y: 80, candidateGroups: 'ADMIN' },
        { id: 'end_1', type: 'endEvent', label: '归档结束', x: 1180, y: 180 }
      ],
      edges: [
        { id: 'e_1', source: 'start_1', target: 'ai_1' },
        { id: 'e_2', source: 'ai_1', target: 'task_mgr' },
        { id: 'e_3', source: 'task_mgr', target: 'gw_1' },
        { id: 'e_4', source: 'gw_1', target: 'task_adm', label: '请假>3天', condition: '${approved && days > 3}' },
        { id: 'e_5', source: 'gw_1', target: 'end_1', label: '常规结束', condition: '${!approved || days <= 3}' },
        { id: 'e_6', source: 'task_adm', target: 'end_1', label: '终审完成' }
      ]
    }
  },
  {
    key: 'purchase_dual_custom',
    name: '采购双审流',
    bizType: 'PURCHASE',
    description: '物资采购经 AI 比价合规预审，部门经理同意后必须经财务复核',
    graph: {
      nodes: [
        { id: 'start_1', type: 'startEvent', label: '发起采购', x: 40, y: 180 },
        { id: 'ai_1', type: 'aiAudit', label: 'AI 采购合规预审', x: 260, y: 180, delegateExpression: '${aiComplianceAuditDelegate}' },
        { id: 'task_mgr', type: 'userTask', label: '部门经理审批', x: 480, y: 180, candidateGroups: 'MANAGER,ADMIN' },
        { id: 'gw_1', type: 'exclusiveGateway', label: '经理审批结果', x: 700, y: 180 },
        { id: 'task_fin', type: 'userTask', label: '财务预算复核', x: 940, y: 80, candidateGroups: 'FINANCE,ADMIN' },
        { id: 'end_1', type: 'endEvent', label: '采购归档', x: 1180, y: 180 }
      ],
      edges: [
        { id: 'e_1', source: 'start_1', target: 'ai_1' },
        { id: 'e_2', source: 'ai_1', target: 'task_mgr' },
        { id: 'e_3', source: 'task_mgr', target: 'gw_1' },
        { id: 'e_4', source: 'gw_1', target: 'task_fin', label: '同意', condition: '${approved}' },
        { id: 'e_5', source: 'gw_1', target: 'end_1', label: '驳回', condition: '${!approved}' },
        { id: 'e_6', source: 'task_fin', target: 'end_1', label: '复核完成' }
      ]
    }
  },
  {
    key: 'contract_triple_custom',
    name: '合同三审用印流',
    bizType: 'CONTRACT',
    description: 'AI 合同风险预审 → 部门经理 → 财务复核 → 高管终审用印',
    graph: {
      nodes: [
        { id: 'start_1', type: 'startEvent', label: '发起用印', x: 40, y: 180 },
        { id: 'ai_1', type: 'aiAudit', label: 'AI 合同法务预审', x: 250, y: 180, delegateExpression: '${aiComplianceAuditDelegate}' },
        { id: 'task_mgr', type: 'userTask', label: '部门经理初审', x: 460, y: 180, candidateGroups: 'MANAGER,ADMIN' },
        { id: 'gw_1', type: 'exclusiveGateway', label: '初审网关', x: 670, y: 180 },
        { id: 'task_fin', type: 'userTask', label: '财务合规复核', x: 880, y: 90, candidateGroups: 'FINANCE,ADMIN' },
        { id: 'gw_2', type: 'exclusiveGateway', label: '复核网关', x: 1090, y: 90 },
        { id: 'task_adm', type: 'userTask', label: '高管终审用印', x: 1300, y: 90, candidateGroups: 'ADMIN' },
        { id: 'end_1', type: 'endEvent', label: '用印归档', x: 1510, y: 180 }
      ],
      edges: [
        { id: 'e_1', source: 'start_1', target: 'ai_1' },
        { id: 'e_2', source: 'ai_1', target: 'task_mgr' },
        { id: 'e_3', source: 'task_mgr', target: 'gw_1' },
        { id: 'e_4', source: 'gw_1', target: 'task_fin', label: '同意', condition: '${approved}' },
        { id: 'e_5', source: 'gw_1', target: 'end_1', label: '驳回', condition: '${!approved}' },
        { id: 'e_6', source: 'task_fin', target: 'gw_2' },
        { id: 'e_7', source: 'gw_2', target: 'task_adm', label: '同意', condition: '${approved}' },
        { id: 'e_8', source: 'gw_2', target: 'end_1', label: '驳回', condition: '${!approved}' },
        { id: 'e_9', source: 'task_adm', target: 'end_1', label: '终审完成' }
      ]
    }
  }
]

const templateDropdownOptions: DropdownOption[] = presetTemplates.map((t, idx) => ({
  content: `${idx + 1}. ${t.name}`,
  value: t.key
}))

const models = ref<OaProcessModel[]>([])
const currentModelId = ref<number | null>(null)
const meta = reactive({
  modelKey: 'expense_ai_custom',
  name: '差旅报销 AI 风控流',
  bizType: 'EXPENSE',
  description: '',
  deployed: false,
  version: 0,
  processDefinitionId: ''
})

const nodes = ref<WorkflowNode[]>([])
const edges = ref<WorkflowEdge[]>([])
const selectedNodeId = ref<string | null>(null)
const selectedEdgeId = ref<string | null>(null)

const canvasRef = ref<HTMLElement | null>(null)
const zoom = ref(1)
const panX = ref(24)
const panY = ref(24)
const isPanning = ref(false)

const connectingFromId = ref<string | null>(null)
const connectPointer = reactive({ x: 0, y: 0 })

const saving = ref(false)
const deploying = ref(false)
const deletingModel = ref(false)
const loadingXml = ref(false)
const xmlDrawerVisible = ref(false)
const previewXml = ref('')

let dragState: {
  mode: 'node' | 'pan' | 'connect'
  nodeId?: string
  startClientX: number
  startClientY: number
  origX: number
  origY: number
  moved: boolean
} | null = null

const modelSelectValue = computed(() => (currentModelId.value ? String(currentModelId.value) : '__NEW__'))
const selectedNode = computed(() => (selectedNodeId.value ? findNode(selectedNodeId.value) : null))
const selectedEdge = computed(() => (selectedEdgeId.value ? edges.value.find((e) => e.id === selectedEdgeId.value) || null : null))

const canvasGridStyle = computed(() => {
  const step = 20 * zoom.value
  return {
    backgroundSize: `${step}px ${step}px`,
    backgroundPosition: `${panX.value}px ${panY.value}px`
  }
})

const connectingPreviewPath = computed(() => {
  if (!connectingFromId.value) return ''
  const src = findNode(connectingFromId.value)
  if (!src) return ''
  const sx = src.x + NODE_W
  const sy = src.y + NODE_H / 2
  return buildBezier(sx, sy, connectPointer.x, connectPointer.y)
})

function findNode(id: string): WorkflowNode | null {
  return nodes.value.find((n) => n.id === id) || null
}

function nodeIcon(type: NodeType) {
  switch (type) {
    case 'startEvent': return PlayCircleIcon
    case 'aiAudit': return CpuIcon
    case 'userTask': return UserCheckedIcon
    case 'exclusiveGateway': return ForkIcon
    case 'endEvent': return StopCircleIcon
  }
}

function nodeTypeLabel(type: NodeType) {
  switch (type) {
    case 'startEvent': return '开始节点'
    case 'aiAudit': return 'AI 预审'
    case 'userTask': return '人工审批'
    case 'exclusiveGateway': return '条件网关'
    case 'endEvent': return '结束节点'
  }
}

function nodeTagTheme(type: NodeType): 'success' | 'primary' | 'warning' | 'danger' | 'default' {
  switch (type) {
    case 'startEvent': return 'success'
    case 'aiAudit': return 'primary'
    case 'userTask': return 'primary'
    case 'exclusiveGateway': return 'warning'
    case 'endEvent': return 'danger'
  }
}

function nodeSubtitle(node: WorkflowNode) {
  if (node.type === 'startEvent') return '流程起点'
  if (node.type === 'endEvent') return '流程终点'
  if (node.type === 'aiAudit') return 'AI 制度合规预审'
  if (node.type === 'exclusiveGateway') return '条件路由分支'
  if (node.assignee) return `指派: ${node.assignee}`
  return node.candidateGroups || '未配置审批组'
}

function buildBezier(sx: number, sy: number, tx: number, ty: number) {
  const dx = Math.max(48, Math.abs(tx - sx) * 0.45)
  return `M ${sx} ${sy} C ${sx + dx} ${sy}, ${tx - dx} ${ty}, ${tx} ${ty}`
}

function edgeEndpoints(edge: WorkflowEdge) {
  const src = findNode(edge.source)
  const tgt = findNode(edge.target)
  if (!src || !tgt) return null
  return {
    sx: src.x + NODE_W,
    sy: src.y + NODE_H / 2,
    tx: tgt.x,
    ty: tgt.y + NODE_H / 2
  }
}

function edgePath(edge: WorkflowEdge) {
  const pts = edgeEndpoints(edge)
  if (!pts) return ''
  return buildBezier(pts.sx, pts.sy, pts.tx, pts.ty)
}

function edgeMidStyle(edge: WorkflowEdge) {
  const pts = edgeEndpoints(edge)
  if (!pts) return { display: 'none' }
  const dx = Math.max(48, Math.abs(pts.tx - pts.sx) * 0.45)
  const mx = 0.125 * pts.sx + 0.375 * (pts.sx + dx) + 0.375 * (pts.tx - dx) + 0.125 * pts.tx
  const my = (pts.sy + pts.ty) / 2
  return { left: `${mx}px`, top: `${my}px` }
}

function clientToCanvas(clientX: number, clientY: number) {
  const rect = canvasRef.value?.getBoundingClientRect()
  if (!rect) return { x: 0, y: 0 }
  return {
    x: (clientX - rect.left - panX.value) / zoom.value,
    y: (clientY - rect.top - panY.value) / zoom.value
  }
}

function nextNodeId(type: NodeType) {
  const prefixMap: Record<NodeType, string> = {
    startEvent: 'start',
    aiAudit: 'ai',
    userTask: 'task',
    exclusiveGateway: 'gw',
    endEvent: 'end'
  }
  const prefix = prefixMap[type]
  let idx = 1
  while (nodes.value.some((n) => n.id === `${prefix}_${idx}`)) {
    idx += 1
  }
  return `${prefix}_${idx}`
}

function createNode(type: NodeType, x: number, y: number): WorkflowNode {
  const id = nextNodeId(type)
  const base: WorkflowNode = {
    id,
    type,
    label: nodeTypeLabel(type),
    x: Math.round(x),
    y: Math.round(y)
  }
  if (type === 'userTask') {
    base.candidateGroups = 'MANAGER,ADMIN'
    base.label = '人工审批'
  } else if (type === 'aiAudit') {
    base.delegateExpression = '${aiComplianceAuditDelegate}'
    base.label = 'AI 合规预审'
  }
  return base
}

function addNodeAtCenter(type: NodeType) {
  const rect = canvasRef.value?.getBoundingClientRect()
  const cx = rect ? (rect.width / 2 - panX.value) / zoom.value - NODE_W / 2 : 260
  const cy = rect ? (rect.height / 2 - panY.value) / zoom.value - NODE_H / 2 : 180
  const jitter = (nodes.value.length % 5) * 24
  const node = createNode(type, cx + jitter, cy + jitter)
  nodes.value.push(node)
  selectedNodeId.value = node.id
  selectedEdgeId.value = null
}

function onPaletteDragStart(e: DragEvent, type: NodeType) {
  e.dataTransfer?.setData('application/x-wf-node', type)
}

function onCanvasDrop(e: DragEvent) {
  const type = e.dataTransfer?.getData('application/x-wf-node') as NodeType | ''
  if (!type) return
  const pt = clientToCanvas(e.clientX, e.clientY)
  const node = createNode(type, pt.x - NODE_W / 2, pt.y - NODE_H / 2)
  nodes.value.push(node)
  selectedNodeId.value = node.id
  selectedEdgeId.value = null
}

function onCanvasPointerDown(e: PointerEvent) {
  if (e.button !== 0) return
  if (connectingFromId.value) {
    connectingFromId.value = null
    return
  }
  selectedNodeId.value = null
  selectedEdgeId.value = null
  isPanning.value = true
  dragState = {
    mode: 'pan',
    startClientX: e.clientX,
    startClientY: e.clientY,
    origX: panX.value,
    origY: panY.value,
    moved: false
  }
}

function onNodePointerDown(e: PointerEvent, node: WorkflowNode) {
  if (e.button !== 0) return
  if (connectingFromId.value && connectingFromId.value !== node.id) {
    return
  }
  selectedNodeId.value = node.id
  selectedEdgeId.value = null
  dragState = {
    mode: 'node',
    nodeId: node.id,
    startClientX: e.clientX,
    startClientY: e.clientY,
    origX: node.x,
    origY: node.y,
    moved: false
  }
}

function onNodeClick(node: WorkflowNode) {
  if (connectingFromId.value) {
    finishConnectTo(node)
    return
  }
  selectedNodeId.value = node.id
  selectedEdgeId.value = null
}

function startConnect(e: PointerEvent, node: WorkflowNode) {
  connectingFromId.value = node.id
  const pt = clientToCanvas(e.clientX, e.clientY)
  connectPointer.x = pt.x
  connectPointer.y = pt.y
  dragState = {
    mode: 'connect',
    nodeId: node.id,
    startClientX: e.clientX,
    startClientY: e.clientY,
    origX: pt.x,
    origY: pt.y,
    moved: false
  }
}

function finishConnectTo(target: WorkflowNode) {
  const srcId = connectingFromId.value
  connectingFromId.value = null
  if (!srcId || srcId === target.id || target.type === 'startEvent') return
  if (edges.value.some((e) => e.source === srcId && e.target === target.id)) {
    MessagePlugin.warning('这两个节点之间已存在连线')
    return
  }
  let idx = edges.value.length + 1
  while (edges.value.some((e) => e.id === `e_${idx}`)) idx += 1
  const edge: WorkflowEdge = { id: `e_${idx}`, source: srcId, target: target.id }
  edges.value.push(edge)
  selectedEdgeId.value = edge.id
  selectedNodeId.value = null
}

function onWindowPointerMove(e: PointerEvent) {
  if (connectingFromId.value && (!dragState || dragState.mode === 'connect')) {
    const pt = clientToCanvas(e.clientX, e.clientY)
    connectPointer.x = pt.x
    connectPointer.y = pt.y
  }
  if (!dragState) return
  const dx = e.clientX - dragState.startClientX
  const dy = e.clientY - dragState.startClientY
  if (Math.abs(dx) > 4 || Math.abs(dy) > 4) {
    dragState.moved = true
  }
  if (dragState.mode === 'pan') {
    panX.value = Math.round(dragState.origX + dx)
    panY.value = Math.round(dragState.origY + dy)
  } else if (dragState.mode === 'node' && dragState.nodeId) {
    const node = findNode(dragState.nodeId)
    if (node) {
      node.x = Math.round(dragState.origX + dx / zoom.value)
      node.y = Math.round(dragState.origY + dy / zoom.value)
    }
  }
}

function onWindowPointerUp(e: PointerEvent) {
  if (!dragState) return
  const state = dragState
  dragState = null
  isPanning.value = false

  if (state.mode === 'connect' && state.moved && connectingFromId.value) {
    const pt = clientToCanvas(e.clientX, e.clientY)
    const hit = nodes.value.find(
      (n) =>
        n.id !== connectingFromId.value &&
        n.type !== 'startEvent' &&
        pt.x >= n.x - 16 &&
        pt.x <= n.x + NODE_W + 16 &&
        pt.y >= n.y - 16 &&
        pt.y <= n.y + NODE_H + 16
    )
    if (hit) {
      finishConnectTo(hit)
    } else {
      connectingFromId.value = null
    }
  }
}

function onWindowKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape') {
    connectingFromId.value = null
    selectedNodeId.value = null
    selectedEdgeId.value = null
    return
  }
  const tag = (e.target as HTMLElement | null)?.tagName?.toLowerCase()
  if (tag === 'input' || tag === 'textarea' || (e.target as HTMLElement | null)?.isContentEditable) return
  if (e.key === 'Delete' || e.key === 'Backspace') {
    if (selectedNodeId.value) {
      deleteNode(selectedNodeId.value)
    } else if (selectedEdgeId.value) {
      deleteEdge(selectedEdgeId.value)
    }
  }
}

function selectEdge(id: string) {
  selectedEdgeId.value = id
  selectedNodeId.value = null
}

function deleteNode(id: string) {
  nodes.value = nodes.value.filter((n) => n.id !== id)
  edges.value = edges.value.filter((e) => e.source !== id && e.target !== id)
  if (selectedNodeId.value === id) selectedNodeId.value = null
}

function deleteEdge(id: string) {
  edges.value = edges.value.filter((e) => e.id !== id)
  if (selectedEdgeId.value === id) selectedEdgeId.value = null
}

function parseGroups(val?: string): string[] {
  return (val || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean)
}

function onCandidateGroupsChange(val: SelectValue) {
  if (!selectedNode.value) return
  const arr = Array.isArray(val) ? val.map(String) : val ? [String(val)] : []
  selectedNode.value.candidateGroups = arr.join(',')
}

function applyConditionChip(edge: WorkflowEdge, chip: { label: string; expr: string }) {
  edge.condition = chip.expr
  if (!edge.label || conditionChips.some((c) => c.label === edge.label)) {
    edge.label = chip.label
  }
}

function adjustZoom(delta: number) {
  zoom.value = Math.min(1.4, Math.max(0.6, Math.round((zoom.value + delta) * 10) / 10))
}

function onCanvasWheel(e: WheelEvent) {
  adjustZoom(e.deltaY < 0 ? 0.1 : -0.1)
}

function resetView() {
  zoom.value = 1
  panX.value = 24
  panY.value = 24
}

function autoLayout() {
  if (nodes.value.length === 0) return
  const layerMap = new Map<string, number>()
  const starts = nodes.value.filter((n) => n.type === 'startEvent')
  const queue: string[] = starts.length > 0 ? starts.map((n) => n.id) : [nodes.value[0].id]
  queue.forEach((id) => layerMap.set(id, 0))

  while (queue.length > 0) {
    const cur = queue.shift()!
    const curLayer = layerMap.get(cur) || 0
    edges.value
      .filter((e) => e.source === cur)
      .forEach((e) => {
        const nextLayer = curLayer + 1
        if (!layerMap.has(e.target) || (layerMap.get(e.target) || 0) < nextLayer) {
          layerMap.set(e.target, nextLayer)
          queue.push(e.target)
        }
      })
  }

  let maxLayer = Math.max(0, ...Array.from(layerMap.values()))
  nodes.value.forEach((n) => {
    if (!layerMap.has(n.id)) {
      maxLayer += 1
      layerMap.set(n.id, maxLayer)
    }
  })

  const columns = new Map<number, WorkflowNode[]>()
  nodes.value.forEach((n) => {
    const col = layerMap.get(n.id) || 0
    if (!columns.has(col)) columns.set(col, [])
    columns.get(col)!.push(n)
  })

  const maxRows = Math.max(...Array.from(columns.values()).map((c) => c.length))
  const totalHeight = maxRows * 124
  columns.forEach((colNodes, colIdx) => {
    const colHeight = colNodes.length * 124
    const yOffset = Math.max(40, (totalHeight - colHeight) / 2 + 40)
    colNodes.forEach((n, rowIdx) => {
      n.x = 40 + colIdx * 224
      n.y = Math.round(yOffset + rowIdx * 124)
    })
  })
  resetView()
  MessagePlugin.success('已完成自动排版')
}

function applyTemplate(tpl: PresetTemplate, forceMeta = true) {
  nodes.value = tpl.graph.nodes.map((n) => ({ ...n }))
  edges.value = tpl.graph.edges.map((e) => ({ ...e }))
  selectedNodeId.value = null
  selectedEdgeId.value = null
  if (forceMeta || !currentModelId.value) {
    currentModelId.value = null
    meta.modelKey = tpl.key
    meta.name = tpl.name
    meta.bizType = tpl.bizType
    meta.description = tpl.description
    meta.deployed = false
    meta.version = 0
    meta.processDefinitionId = ''
  }
  resetView()
}

function onTemplateClick(opt: DropdownOption) {
  const tpl = presetTemplates.find((t) => t.key === opt.value)
  if (!tpl) return
  applyTemplate(tpl, !currentModelId.value)
  MessagePlugin.success(`已载入示范模板：${tpl.name}`)
}

function loadModelIntoCanvas(model: OaProcessModel) {
  currentModelId.value = model.id
  meta.modelKey = model.modelKey
  meta.name = model.name
  meta.bizType = model.bizType || 'EXPENSE'
  meta.description = model.description || ''
  meta.deployed = Boolean(model.deployed)
  meta.version = model.version || 0
  meta.processDefinitionId = model.processDefinitionId || ''
  selectedNodeId.value = null
  selectedEdgeId.value = null
  try {
    const parsed = JSON.parse(model.graphJson) as WorkflowGraph
    nodes.value = Array.isArray(parsed?.nodes) ? parsed.nodes : []
    edges.value = Array.isArray(parsed?.edges) ? parsed.edges : []
  } catch {
    nodes.value = []
    edges.value = []
  }
  resetView()
}

function startNewBlankModel() {
  currentModelId.value = null
  meta.modelKey = `custom_flow_${Date.now().toString().slice(-4)}`
  meta.name = '新建自定义审批流'
  meta.bizType = 'EXPENSE'
  meta.description = ''
  meta.deployed = false
  meta.version = 0
  meta.processDefinitionId = ''
  selectedNodeId.value = null
  selectedEdgeId.value = null
  nodes.value = [
    { id: 'start_1', type: 'startEvent', label: '开始节点', x: 80, y: 180 },
    { id: 'end_1', type: 'endEvent', label: '结束节点', x: 560, y: 180 }
  ]
  edges.value = []
  resetView()
}

function onModelSelectChange(val: SelectValue) {
  const v = String(val)
  if (v === '__NEW__') {
    startNewBlankModel()
    return
  }
  const found = models.value.find((m) => String(m.id) === v)
  if (found) loadModelIntoCanvas(found)
}

function buildPayload() {
  return {
    modelKey: meta.modelKey.trim(),
    name: meta.name.trim(),
    bizType: meta.bizType,
    description: meta.description.trim(),
    graphJson: JSON.stringify({ nodes: nodes.value, edges: edges.value })
  }
}

async function fetchModels() {
  const { data } = await request.get<ApiResult<OaProcessModel[]>>('/oa/models')
  models.value = data.data || []
}

async function saveModel(silent = false): Promise<OaProcessModel | null> {
  if (!meta.modelKey.trim() || !meta.name.trim()) {
    MessagePlugin.warning('请填写流程标识 (modelKey) 与流程名称')
    return null
  }
  if (nodes.value.length === 0) {
    MessagePlugin.warning('画板为空，请至少添加一个流程节点')
    return null
  }
  saving.value = true
  try {
    const payload = buildPayload()
    const res = currentModelId.value
      ? await request.put<ApiResult<OaProcessModel>>(`/oa/models/${currentModelId.value}`, payload)
      : await request.post<ApiResult<OaProcessModel>>('/oa/models', payload)
    const saved = res.data.data
    currentModelId.value = saved.id
    meta.deployed = Boolean(saved.deployed)
    meta.version = saved.version || 0
    meta.processDefinitionId = saved.processDefinitionId || ''
    await fetchModels()
    if (!silent) MessagePlugin.success('流程模型草稿已保存')
    return saved
  } finally {
    saving.value = false
  }
}

async function deployModel() {
  deploying.value = true
  try {
    const saved = await saveModel(true)
    if (!saved) return
    const { data } = await request.post<ApiResult<OaProcessModel>>(`/oa/models/${saved.id}/deploy`)
    const deployed = data.data
    meta.deployed = Boolean(deployed.deployed)
    meta.version = deployed.version || 1
    meta.processDefinitionId = deployed.processDefinitionId || ''
    await fetchModels()
    MessagePlugin.success(`部署成功：${deployed.processDefinitionId || deployed.modelKey} (v${meta.version})`)
  } finally {
    deploying.value = false
  }
}

async function deleteCurrentModel() {
  if (!currentModelId.value) return
  deletingModel.value = true
  try {
    await request.delete(`/oa/models/${currentModelId.value}`)
    MessagePlugin.success('流程模型已删除')
    await fetchModels()
    if (models.value.length > 0) {
      loadModelIntoCanvas(models.value[0])
    } else {
      startNewBlankModel()
    }
  } finally {
    deletingModel.value = false
  }
}

async function previewBpmnXml() {
  if (!meta.modelKey.trim() || !meta.name.trim()) {
    MessagePlugin.warning('请先填写流程标识与流程名称')
    return
  }
  loadingXml.value = true
  try {
    const { data } = await request.post<ApiResult<{ bpmnXml: string }>>('/oa/models/preview-xml', buildPayload())
    previewXml.value = data.data?.bpmnXml || ''
    xmlDrawerVisible.value = true
  } finally {
    loadingXml.value = false
  }
}

const aiDrawerVisible = ref(false)
const generatingAi = ref(false)
const aiExplanation = ref('')
const aiForm = reactive({
  prompt: '',
  bizType: ''
})

const aiPromptExamples = [
  {
    title: '大额采购风控三级流',
    bizType: 'PURCHASE',
    prompt: '员工发起设备采购申请，先经过 AI 合规预审，再由部门经理审批；经理同意后如果金额超过 10000 元或 AI 判定高风险，须依次经过财务部复核和综合管理部总监终审，否则直接通过。'
  },
  {
    title: '出差报销智能分流',
    bizType: 'EXPENSE',
    prompt: '出差报销先由 AI 核对住宿费标准，接着部门经理审批；经理同意且金额超过 3000 元或 AI 标记高风险时转财务复核，否则经理同意后直接归档通过。'
  },
  {
    title: '长假分级审批流',
    bizType: 'LEAVE',
    prompt: '员工请假先走 AI 考勤制度预审，部门经理审批；3 天以内经理同意即通过，超过 3 天或高风险须追加综合管理部总监复核。'
  },
  {
    title: '合同用印严控流',
    bizType: 'CONTRACT',
    prompt: '合同用印申请先由 AI 做合同法务与付款风险预审，依次经过业务部门经理初审、财务部款项复核、综合管理部终审用印，任一节点驳回则直接结束。'
  }
]

async function generateWorkflowWithAi() {
  if (!aiForm.prompt.trim()) {
    MessagePlugin.warning('请先描述你的审批流程需求')
    return
  }
  generatingAi.value = true
  aiExplanation.value = ''
  try {
    const { data } = await request.post<ApiResult<{
      modelKey: string
      name: string
      bizType: string
      description: string
      explanation: string
      graph: WorkflowGraph
      mockMode: boolean
    }>>('/oa/models/ai-generate', {
      prompt: aiForm.prompt.trim(),
      bizType: aiForm.bizType || undefined
    })
    const res = data.data
    currentModelId.value = null
    meta.modelKey = res.modelKey || `custom_ai_${Date.now() % 10000}`
    meta.name = res.name || 'AI 生成流程'
    meta.bizType = res.bizType || 'EXPENSE'
    meta.description = res.description || ''
    meta.deployed = false
    meta.version = 1
    meta.processDefinitionId = ''
    nodes.value = (res.graph?.nodes || []).map((n) => ({ ...n }))
    edges.value = (res.graph?.edges || []).map((e) => ({ ...e }))
    selectedNodeId.value = null
    selectedEdgeId.value = null
    autoLayout()
    resetView()
    aiExplanation.value = res.explanation || '流程图已生成，可直接微调节点或一键部署至 Flowable 7。'
    MessagePlugin.success(res.mockMode ? '已通过规则引擎自动绘制流程图' : 'DeepSeek 已自动绘制流程图！可继续微调或一键部署')
    aiDrawerVisible.value = false
  } finally {
    generatingAi.value = false
  }
}

async function copyXml() {
  if (!previewXml.value) return
  try {
    await navigator.clipboard.writeText(previewXml.value)
    MessagePlugin.success('BPMN XML 已复制到剪贴板')
  } catch {
    MessagePlugin.warning('复制失败，请手动选中复制')
  }
}

onMounted(async () => {
  window.addEventListener('pointermove', onWindowPointerMove)
  window.addEventListener('pointerup', onWindowPointerUp)
  window.addEventListener('keydown', onWindowKeydown)
  try {
    await fetchModels()
    if (models.value.length > 0) {
      loadModelIntoCanvas(models.value[0])
    } else {
      applyTemplate(presetTemplates[0], true)
    }
  } catch {
    applyTemplate(presetTemplates[0], true)
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('pointermove', onWindowPointerMove)
  window.removeEventListener('pointerup', onWindowPointerUp)
  window.removeEventListener('keydown', onWindowKeydown)
})
</script>

<style scoped>
.wf-studio {
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--ys-bg-surface);
  border: 1px solid var(--ys-border);
  border-radius: var(--ys-radius-card);
  overflow: hidden;
  min-width: 0;
}

.wf-toolbar {
  min-height: 50px;
  padding: 8px 14px;
  border-bottom: 1px solid var(--ys-border);
  background: var(--ys-bg-surface);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  flex-shrink: 0;
}

.wf-toolbar-left,
.wf-toolbar-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.wf-zoom-group {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 0 4px;
  border: 1px solid var(--ys-border);
  border-radius: var(--ys-radius-control);
  background: var(--ys-bg-subtle);
}

.wf-zoom-val {
  min-width: 40px;
  text-align: center;
  font-size: 12px;
  color: var(--ys-ink-secondary);
}

.wf-workspace {
  flex: 1;
  min-height: 0;
  display: flex;
  overflow: hidden;
}

.wf-palette {
  width: 200px;
  flex-shrink: 0;
  border-right: 1px solid var(--ys-border);
  background: var(--ys-bg-surface);
  display: flex;
  flex-direction: column;
}

.wf-pane-head {
  height: 42px;
  padding: 0 14px;
  border-bottom: 1px solid var(--ys-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  flex-shrink: 0;
}

.wf-palette-list {
  flex: 1;
  padding: 12px 10px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  overflow-y: auto;
}

.wf-palette-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border: 1px solid var(--ys-border);
  border-left-width: 3px;
  border-radius: 7px;
  background: var(--ys-bg-surface);
  cursor: grab;
  user-select: none;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.wf-palette-item:hover {
  background: var(--ys-bg-subtle);
  border-color: var(--ys-border-strong);
}

.wf-palette-item.accent-startEvent { border-left-color: #1f8a5b; }
.wf-palette-item.accent-aiAudit { border-left-color: #5b46e8; }
.wf-palette-item.accent-userTask { border-left-color: #0052d9; }
.wf-palette-item.accent-exclusiveGateway { border-left-color: #d99b1e; }
.wf-palette-item.accent-endEvent { border-left-color: #c43728; }

.wf-palette-icon {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  background: var(--ys-bg-subtle);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  color: var(--ys-ink-primary);
}

.accent-startEvent .wf-palette-icon { background: #eaf7f1; color: #1f8a5b; }
.accent-aiAudit .wf-palette-icon { background: #f1effe; color: #5b46e8; }
.accent-userTask .wf-palette-icon { background: #eef4ff; color: #0052d9; }
.accent-exclusiveGateway .wf-palette-icon { background: #fef7e6; color: #b4690e; }
.accent-endEvent .wf-palette-icon { background: #fdeeee; color: #c43728; }

.wf-palette-info {
  min-width: 0;
}

.wf-palette-name {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  line-height: 1.3;
}

.wf-palette-desc {
  font-size: 11px;
  color: var(--ys-ink-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.wf-palette-hint {
  padding: 10px 12px;
  border-top: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  font-size: 11.5px;
  line-height: 1.5;
  color: var(--ys-ink-muted);
}

.wf-canvas {
  flex: 1;
  min-width: 0;
  position: relative;
  overflow: hidden;
  background-color: #f8f9fb;
  background-image: radial-gradient(#d1d6e0 1px, transparent 1px);
  cursor: grab;
  user-select: none;
}

.wf-canvas.is-panning {
  cursor: grabbing;
}

.wf-canvas.is-connecting {
  cursor: crosshair;
}

.wf-stage {
  position: absolute;
  left: 0;
  top: 0;
  transform-origin: 0 0;
}

.wf-svg-layer {
  position: absolute;
  left: 0;
  top: 0;
  pointer-events: none;
}

.wf-edge-hit {
  fill: none;
  stroke: transparent;
  stroke-width: 14;
  pointer-events: stroke;
  cursor: pointer;
}

.wf-edge-line {
  fill: none;
  stroke: #8c95a6;
  stroke-width: 2;
  pointer-events: none;
  transition: stroke 120ms ease;
}

.wf-edge-line.selected {
  stroke: #0052d9;
  stroke-width: 2.5;
}

.wf-edge-preview {
  fill: none;
  stroke: #0052d9;
  stroke-width: 2;
  stroke-dasharray: 6 4;
  pointer-events: none;
}

.wf-edge-pill {
  position: absolute;
  transform: translate(-50%, -50%);
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid var(--ys-border-strong);
  background: #ffffff;
  color: var(--ys-ink-secondary);
  font-size: 11.5px;
  line-height: 1.4;
  white-space: nowrap;
  max-width: 180px;
  overflow: hidden;
  text-overflow: ellipsis;
  cursor: pointer;
  z-index: 3;
}

.wf-edge-pill:hover,
.wf-edge-pill.selected {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
  color: var(--ys-brand);
}

.wf-node {
  position: absolute;
  border: 1px solid var(--ys-border-strong);
  border-top-width: 3px;
  border-radius: 8px;
  background: #ffffff;
  box-shadow: 0 2px 6px rgba(20, 22, 26, 0.05);
  cursor: move;
  z-index: 4;
  display: flex;
  align-items: center;
  transition: box-shadow 120ms ease, border-color 120ms ease;
}

.wf-node.type-startEvent { border-top-color: #1f8a5b; }
.wf-node.type-aiAudit { border-top-color: #5b46e8; }
.wf-node.type-userTask { border-top-color: #0052d9; }
.wf-node.type-exclusiveGateway { border-top-color: #d99b1e; }
.wf-node.type-endEvent { border-top-color: #c43728; }

.wf-node.selected {
  border-color: var(--ys-brand);
  box-shadow: 0 0 0 3px rgba(0, 82, 217, 0.16);
  z-index: 6;
}

.wf-node.connect-target:hover {
  border-color: var(--ys-brand);
  box-shadow: 0 0 0 3px rgba(0, 82, 217, 0.22);
}

.wf-node-body {
  width: 100%;
  padding: 0 12px;
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
}

.wf-node-icon {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.type-startEvent .wf-node-icon { background: #eaf7f1; color: #1f8a5b; }
.type-aiAudit .wf-node-icon { background: #f1effe; color: #5b46e8; }
.type-userTask .wf-node-icon { background: #eef4ff; color: #0052d9; }
.type-exclusiveGateway .wf-node-icon { background: #fef7e6; color: #b4690e; }
.type-endEvent .wf-node-icon { background: #fdeeee; color: #c43728; }

.wf-node-text {
  min-width: 0;
  flex: 1;
}

.wf-node-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.wf-node-sub {
  font-size: 11px;
  color: var(--ys-ink-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.wf-port {
  position: absolute;
  top: 50%;
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: #ffffff;
  border: 2px solid #8c95a6;
  transform: translateY(-50%);
  transition: transform 120ms ease, border-color 120ms ease, background-color 120ms ease;
  z-index: 5;
}

.wf-port-in {
  left: -6px;
}

.wf-port-out {
  right: -6px;
  cursor: crosshair;
}

.wf-port-out:hover,
.wf-port-out.active {
  border-color: var(--ys-brand);
  background: var(--ys-brand);
  transform: translateY(-50%) scale(1.2);
}

.wf-node-del {
  position: absolute;
  top: -10px;
  right: -10px;
  width: 20px;
  height: 20px;
  border: none;
  border-radius: 50%;
  background: #ffffff;
  color: var(--ys-danger);
  padding: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  z-index: 7;
}

.wf-connect-banner {
  position: absolute;
  left: 50%;
  bottom: 14px;
  transform: translateX(-50%);
  padding: 6px 14px;
  border-radius: 999px;
  background: #14161a;
  color: #ffffff;
  font-size: 12px;
  pointer-events: none;
  z-index: 10;
}

.wf-inspector {
  width: 300px;
  flex-shrink: 0;
  border-left: 1px solid var(--ys-border);
  background: var(--ys-bg-surface);
  display: flex;
  flex-direction: column;
}

.wf-inspector-body {
  flex: 1;
  padding: 14px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.wf-prop-form {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.wf-delegate-box {
  width: 100%;
  padding: 8px 10px;
  border-radius: var(--ys-radius-control);
  border: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  font-size: 12px;
  color: #5b46e8;
  word-break: break-all;
}

.wf-edge-route {
  padding: 8px 10px;
  border-radius: var(--ys-radius-control);
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  font-size: 12.5px;
  font-weight: 500;
  color: var(--ys-ink-primary);
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.wf-route-arrow {
  color: var(--ys-brand);
}

.wf-chip-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.wf-chip {
  padding: 3px 9px;
  border-radius: 999px;
  border: 1px solid var(--ys-border-strong);
  background: var(--ys-bg-surface);
  color: var(--ys-ink-secondary);
  font-size: 12px;
  cursor: pointer;
  transition: all 120ms ease;
}

.wf-chip:hover,
.wf-chip.active {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
  color: var(--ys-brand);
}

.wf-deploy-meta {
  padding: 10px 12px;
  border-radius: var(--ys-radius-control);
  border: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.wf-deploy-label {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

.wf-deploy-val {
  font-size: 12px;
  color: var(--ys-ink-primary);
  word-break: break-all;
}

.wf-inspector-foot {
  margin-top: auto;
  padding-top: 12px;
  border-top: 1px solid var(--ys-border);
}

.wf-xml-wrap {
  display: flex;
  flex-direction: column;
  gap: 12px;
  height: 100%;
}

.wf-xml-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.wf-xml-tip {
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
}

.wf-xml-pre {
  margin: 0;
  padding: 14px;
  border-radius: 8px;
  background: #14161a;
  color: #e6edf7;
  font-size: 12px;
  line-height: 1.55;
  overflow: auto;
  max-height: calc(100vh - 160px);
}

.wf-ai-drawer {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.wf-ai-intro {
  margin: 0;
  font-size: 13px;
  color: var(--ys-ink-secondary);
  line-height: 1.6;
}

.wf-ai-examples {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.wf-ai-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--ys-ink-secondary);
}

.wf-ai-chip-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.wf-ai-chip {
  text-align: left;
  padding: 8px 10px;
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  background: var(--ys-bg-subtle);
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 3px;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.wf-ai-chip:hover {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.wf-ai-chip-title {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.wf-ai-chip-desc {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  line-height: 1.4;
}
</style>
