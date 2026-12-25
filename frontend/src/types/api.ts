export interface DashboardTrendItem {
  date: string
  chats?: number
  approvals?: number
  chatCount?: number
  approvalCount?: number
}

export interface DashboardHighRiskOrder {
  id: number
  orderNo: string
  bizType: string
  title: string
  applicantName?: string
  amount?: number
  status: string
  aiRiskLevel: string
  aiAuditSummary?: string
  createdAt?: string
}

export interface DashboardOverviewVO {
  docCount: number
  chunkCount: number
  sessionCount: number
  messageCount: number
  pendingOrderCount: number
  approvedOrderCount: number
  rejectedOrderCount: number
  highRiskCount: number
  myTodoCount: number
  recentHighRiskOrders: DashboardHighRiskOrder[]
  dailyTrend: DashboardTrendItem[]
}

export interface KbCategory {
  id: number
  name: string
  code: string
  description?: string
  sortOrder?: number
  createdAt?: string
}

export interface KnowledgeDoc {
  id: number
  categoryId: number
  title: string
  fileName: string
  fileType: string
  fileSize?: number
  deptId: number
  visibility: string
  securityLvl: string
  chunkSize?: number
  chunkOverlap?: number
  chunkCount: number
  status: string
  contentPreview?: string
  uploaderId: number
  createdAt?: string
  updatedAt?: string
}

export interface KbChunk {
  id: number
  docId: number
  categoryId: number
  deptId: number
  visibility: string
  chunkIndex: number
  content: string
  charCount: number
  createdAt?: string
  updatedAt?: string
}

export interface RagSession {
  id: number
  userId: number
  title: string
  categoryId?: number | null
  createdAt?: string
  updatedAt?: string
}

export interface RagCitation {
  docId: number
  chunkId?: number
  title: string
  visibility: string
  snippet: string
  score: number
}

export interface RagMessageVO {
  id?: number
  sessionId?: number
  role: 'user' | 'assistant'
  content: string
  citations?: RagCitation[]
  feedback?: 'UP' | 'DOWN' | string | null
  createdAt?: string
  streaming?: boolean
}

export interface RagPromptTemplate {
  id: number
  name: string
  category?: string
  description?: string
  promptTemplate: string
  isSystem?: boolean
  usageCount?: number
  creatorId?: number
  createdAt?: string
}

export interface RagDebugHitVO {
  chunkId: number
  docId: number
  title: string
  visibility: string
  deptId?: number
  score: number
  matchedTerms?: string[]
  snippet: string
}

export interface RagDebugSearchVO {
  latencyMs: number
  totalChunksScanned: number
  allowedChunks: number
  filteredOutCount: number
  simulatedRole: string
  simulatedDeptId?: number
  results: RagDebugHitVO[]
}

export interface SysNotification {
  id: number
  userId: number
  type: string
  title: string
  content: string
  bizType?: string
  bizId?: number
  isRead: boolean
  createdAt?: string
}

export interface AiDocDraft {
  id: number
  title: string
  docType: 'NOTICE' | 'REPORT' | 'POLICY' | 'CONTRACT' | string
  prompt?: string
  content: string
  complianceReport?: string
  status: 'DRAFT' | 'PUBLISHED_TO_KB' | string
  publishedDocId?: number | null
  authorId?: number
  deptId?: number
  createdAt?: string
  updatedAt?: string
}

export interface DocComplianceReviewVO {
  report: string
  citations: RagCitation[]
}

export interface ProcessDefinitionVO {
  id: string
  key: string
  name: string
  version: number
  deploymentId?: string
  description?: string
  activeInstanceCount?: number
  activeInstances?: number
  runningCount?: number
}

export interface OaDraftExtractVO {
  bizType: 'EXPENSE' | 'LEAVE' | 'PURCHASE' | 'CONTRACT' | string
  title: string
  amount: number
  city?: string
  days?: number
  leaveType?: string
  itemSpec?: string
  reason: string
}

export interface OaApprovalOrder {
  id: number
  orderNo: string
  bizType: string
  title: string
  applicantId: number
  applicantName?: string
  deptId: number
  amount: number
  city?: string
  days?: number
  leaveType?: string
  itemSpec?: string
  reason: string
  status: string
  currentNode?: string
  processInstanceId?: string
  aiRiskLevel?: string
  aiAuditSummary?: string
  aiMatchedRule?: string
  aiSuggestion?: string
  createdAt?: string
  updatedAt?: string
}

export interface ApprovalTaskVO {
  taskId: string
  taskName: string
  processInstanceId: string
  createTime: string
  order: OaApprovalOrder
}

export interface ProcessTimelineVO {
  activityId: string
  activityName: string
  activityType: string
  assignee?: string
  comment?: string
  startTime?: string
  endTime?: string
  durationMs?: number
  status: string
}

export interface SysDept {
  id: number
  parentId: number
  deptName: string
  deptCode: string
  leaderName?: string
  sortOrder?: number
  createdAt?: string
}

export interface UserVO {
  id: number
  username: string
  nickname: string
  email?: string
  phone?: string
  deptId: number
  deptName?: string
  roleCode: string
  enabled: boolean
  createdAt?: string
}

export interface SysConfig {
  id: number
  configKey: string
  configValue: string
  configGroup: string
  description?: string
  updatedBy?: string
  updatedAt?: string
}

export interface SysAuditLog {
  id: number
  operatorId?: number
  operator: string
  roleCode?: string
  module: string
  action: string
  targetId?: string
  detail?: string
  status: string
  createdAt?: string
}
