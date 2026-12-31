export interface PageResult<T> {
  records: T[]
  total: number
  pageNum: number
  pageSize: number
}

export interface UserProfile {
  token: string
  userId: number
  username: string
  nickname: string
  email?: string
  phone?: string
  deptId: number
  deptName: string
  roleCode: string
  permissions?: string[]
}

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
  version?: string
  effectiveStatus?: 'ACTIVE' | 'DEPRECATED' | string
  effectiveDate?: string
  expiryDate?: string
  fileHash?: string
  contentPreview?: string
  uploaderId: number
  createdAt?: string
  updatedAt?: string
}

export interface RagHealthDownvotedQuery {
  id: number
  username: string
  scene: string
  question: string
  createdAt?: string
}

export interface RagHealthVO {
  totalDocs: number
  activeDocs: number
  deprecatedDocs: number
  expiringSoonDocs: number
  zeroChunkDocs: number
  recentDownvotedQueries: RagHealthDownvotedQuery[]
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

export interface WorkflowNode {
  id: string
  type: 'startEvent' | 'aiAudit' | 'userTask' | 'exclusiveGateway' | 'endEvent'
  label: string
  x: number
  y: number
  candidateGroups?: string
  assignee?: string
  delegateExpression?: string
}

export interface WorkflowEdge {
  id: string
  source: string
  target: string
  label?: string
  condition?: string
}

export interface WorkflowGraph {
  nodes: WorkflowNode[]
  edges: WorkflowEdge[]
}

export interface OaProcessModel {
  id: number
  modelKey: string
  name: string
  bizType: string
  description?: string
  graphJson: string
  bpmnXml?: string
  deployed: boolean
  deploymentId?: string
  processDefinitionId?: string
  version?: number
  createdBy?: string
  createdAt?: string
  updatedAt?: string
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
  processKey?: string
  processInstanceId?: string
  formTemplateId?: number
  formDataJson?: string
  attachmentsJson?: string
  ccUserIds?: string
  aiRiskLevel?: string
  aiAuditSummary?: string
  aiMatchedRule?: string
  aiSuggestion?: string
  createdAt?: string
  updatedAt?: string
}

export interface OaAttachment {
  id: number
  name: string
  size?: number
  ext?: string
}

export interface OaStatsVO {
  todoCount: number
  doneTodayCount: number
  highRiskPendingCount: number
  overdueCount: number
  myPendingCount: number
}

export interface OaDiagramVO {
  processKey?: string
  nodes: WorkflowNode[]
  edges: WorkflowEdge[]
  completedActivityIds: string[]
  activeActivityIds: string[]
}

export interface OaTransferCandidate {
  id: number
  username: string
  nickname: string
  deptId?: number
  roleCode?: string
  isSelf?: boolean
}

export interface ApprovalTaskVO {
  taskId: string
  taskName: string
  assignee?: string
  processInstanceId: string
  createTime: string
  endTime?: string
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

export interface DeptTreeVO {
  id: number
  parentId: number
  deptName: string
  deptCode: string
  leaderName?: string
  sortOrder?: number
  userCount?: number
  children?: DeptTreeVO[]
}

export interface MenuTreeVO {
  id: number
  parentId: number
  menuName: string
  menuType: 'M' | 'C' | 'F' | string
  path?: string
  component?: string
  perms?: string
  icon?: string
  sortOrder?: number
  visible?: boolean
  enabled?: boolean
  children?: MenuTreeVO[]
}

export interface AuthMenusVO {
  menus: MenuTreeVO[]
  permissions: string[]
}

export interface SysRole {
  id: number
  roleCode: string
  roleName: string
  dataScope: 'ALL' | 'DEPT_AND_CHILD' | 'DEPT' | 'SELF' | string
  enabled: boolean
  isSystem?: boolean
  remark?: string
  sortOrder?: number
  createdAt?: string
  updatedAt?: string
}

export interface SysDictType {
  id: number
  dictType: string
  dictName: string
  enabled: boolean
  isSystem?: boolean
  remark?: string
  createdAt?: string
  updatedAt?: string
}

export interface SysDictData {
  id: number
  dictType: string
  dictLabel: string
  dictValue: string
  tagTheme?: 'default' | 'primary' | 'success' | 'warning' | 'danger' | string
  sortOrder?: number
  enabled: boolean
  isDefault?: boolean
  remark?: string
  createdAt?: string
  updatedAt?: string
}

export interface SysStorageConfig {
  id: number
  name: string
  provider: 'LOCAL' | 'MINIO' | 'ALIYUN_OSS' | 'TENCENT_COS' | string
  endpoint?: string
  bucket?: string
  region?: string
  accessKey?: string
  secretKey?: string
  basePath?: string
  publicDomain?: string
  isDefault: boolean
  enabled: boolean
  remark?: string
  updatedAt?: string
}

export interface SysFileRecord {
  id: number
  originalName: string
  storedName?: string
  fileExt?: string
  fileSize?: number
  sha256?: string
  storageProvider?: string
  storagePath?: string
  bizModule?: string
  uploaderId?: number
  uploaderName?: string
  createdAt?: string
}

export interface FileStatsVO {
  totalFiles: number
  totalSizeBytes: number
  byExt: Record<string, number>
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
  locked?: boolean
  loginFailCount?: number
  lastLoginAt?: string
  lastLoginIp?: string
  createdAt?: string
}

export interface UserImportResultVO {
  imported: number
  skipped: number
  errors: string[]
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
  traceId?: string
  operatorId?: number
  operator: string
  roleCode?: string
  module: string
  action: string
  targetId?: string
  detail?: string
  httpMethod?: string
  requestUri?: string
  clientIp?: string
  requestParams?: string
  costMs?: number
  status: string
  errorMsg?: string
  createdAt?: string
}

export interface OnlineSession {
  tokenId: string
  userId: number
  username: string
  nickname?: string
  deptName?: string
  roleCode?: string
  clientIp?: string
  browser?: string
  os?: string
  loginTime?: string
  lastActiveAt?: string
  expireAt?: string
  current?: boolean
}

export interface LoginLog {
  id: number
  traceId?: string
  username: string
  clientIp?: string
  browser?: string
  os?: string
  status: string
  message?: string
  costMs?: number
  createdAt: string
}

export interface LoginLogStats {
  successCount: number
  failCount: number
  topFailIps: { ip: string; count: number }[]
  perDay: { date: string; success: number; fail: number }[]
}

export interface AiQueryLog {
  id: number
  traceId?: string
  username: string
  deptId?: number
  roleCode?: string
  scene: string
  question?: string
  answerPreview?: string
  matchedDocCount?: number
  aclFilteredCount?: number
  promptTokens?: number
  completionTokens?: number
  totalTokens?: number
  costMs?: number
  feedback?: string
  status: string
  errorMsg?: string
  createdAt: string
}

export interface AiQueryStats {
  totalQueries: number
  successRate: number
  avgCostMs: number
  totalTokens: number
  aclBlockedTotal: number
  downvoteCount: number
  upvoteCount: number
  topUsers: { username: string; count: number }[]
  perDay: { date: string; count: number; tokens: number }[]
  byScene: { scene: string; count: number }[]
}

export interface ServerMetrics {
  status: string
  collectedAt: string
  jvm: {
    uptimeMs: number
    startTime?: string
    javaVersion?: string
    vmName?: string
    heapUsedMb: number
    heapCommittedMb?: number
    heapMaxMb: number
    nonHeapUsedMb: number
    nonHeapCommittedMb?: number
  }
  cpu: { processCpuLoad: number; systemCpuLoad: number; availableProcessors: number; systemLoadAverage: number }
  threads: { live: number; peak: number; daemon: number; virtualThreadsEnabled: boolean }
  gc: { name: string; count: number; timeMs: number }[]
  disk: { totalGb: number; freeGb: number; usedPercent?: number }
  hikari: { active?: number; idle?: number; total?: number; waiting?: number; maxPoolSize?: number }
  caches: { name: string; estimatedSize: number; hitCount: number; missCount: number; hitRate: number; evictionCount: number }[]
  rateLimit: { totalBlocked: number }
  flowable: { deployedDefinitions: number; runningInstances: number; openTasks: number }
  business: { users: number; documents: number; chunks: number; onlineSessions: number; orders: number; unreadNotifications: number }
}

export interface ServerHistoryPoint {
  time: number
  heapUsedMb: number
  cpuLoad: number
  liveThreads: number
  hikariActive: number
}

export interface AiAgent {
  id: number
  agentCode: string
  name: string
  avatarColor: string
  description?: string
  systemPrompt: string
  modelName: string
  temperature: number
  maxTokens: number
  topK: number
  similarityThreshold: number
  enableRag: boolean
  strictRagOnly: boolean
  enablePiiMask: boolean
  categoryIds?: string
  visibility: 'PUBLIC' | 'DEPT' | 'ADMIN_ONLY' | string
  deptId?: number | null
  welcomeMessage?: string
  starterPromptsJson?: string
  enabled: boolean
  isDefault: boolean
  usageCount: number
  createdBy?: string
  createdAt?: string
  updatedAt?: string
}

export interface LlmProvider {
  id: number
  providerCode: string
  name: string
  providerType: string
  baseUrl: string
  apiKey?: string | null
  chatModel: string
  availableModels?: string | null
  isDefault: boolean
  enabled: boolean
  remark?: string | null
  updatedAt?: string
}

export interface LlmProviderTestResult {
  ok: boolean
  latencyMs: number
  reply?: string
  model?: string
  error?: string
}
