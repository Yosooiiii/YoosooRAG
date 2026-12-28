<template>
  <div class="ys-page">
    <t-alert
      v-if="!authStore.isAdmin"
      theme="info"
      message="当前角色具备组织架构与人员只读权限；部门维护、成员编辑、账号解锁与密码重置仅限管理员操作。"
    />

    <div class="org-split">
      <aside class="ys-surface-pad dept-rail">
        <div class="rail-head">
          <span class="ys-section-title">组织架构</span>
          <t-button
            v-if="authStore.isAdmin"
            v-perm="'sys:dept:edit'"
            size="small"
            variant="text"
            theme="primary"
            @click="openDeptDrawer(undefined, 0)"
          >
            <template #icon><AddIcon /></template>
            根部门
          </t-button>
        </div>

        <t-input
          v-model="deptSearch"
          clearable
          size="small"
          placeholder="筛选部门名称或编码..."
          class="rail-search"
        >
          <template #prefix-icon><SearchIcon /></template>
        </t-input>

        <button
          type="button"
          class="all-dept-btn"
          :class="{ active: selectedDeptId === undefined }"
          @click="selectAllDepts"
        >
          <span class="all-dept-label">
            <FolderIcon size="15px" />
            <span>全部组织</span>
          </span>
          <span class="dept-count-pill tabular-nums">{{ totalDeptUsers }}</span>
        </button>

        <t-skeleton
          v-if="loadingDepts && deptTree.length === 0"
          animation="flashed"
          :row-col="[{ height: '28px' }, { height: '28px' }, { height: '28px' }]"
        />

        <div v-else class="dept-tree-wrap">
          <t-tree
            :data="deptTree"
            :keys="deptTreeKeys"
            :actived="selectedDeptId !== undefined ? [selectedDeptId] : []"
            :filter="deptTreeFilter"
            expand-all
            activable
            hover
            @active="onDeptActive"
          >
            <template #label="{ node }">
              <div class="tree-node-label">
                <span class="tree-node-name" :title="node.label">{{ node.label }}</span>
                <span class="dept-count-pill tabular-nums">{{ (node.data as DeptTreeVO).userCount ?? 0 }}</span>
              </div>
            </template>

            <template v-if="authStore.isAdmin" #operations="{ node }">
              <div class="tree-node-ops" @click.stop>
                <t-tooltip content="新增子部门">
                  <button
                    type="button"
                    class="tree-op-btn"
                    aria-label="新增子部门"
                    @click.stop="openDeptDrawer(undefined, Number(node.value))"
                  >
                    <AddIcon size="13px" />
                  </button>
                </t-tooltip>
                <t-tooltip content="编辑部门">
                  <button
                    type="button"
                    class="tree-op-btn"
                    aria-label="编辑部门"
                    @click.stop="openDeptDrawer(node.data as DeptTreeVO)"
                  >
                    <EditIcon size="13px" />
                  </button>
                </t-tooltip>
                <t-popconfirm
                  content="确认删除该部门？存在子部门、成员或文档时将被阻止。"
                  @confirm="deleteDept(Number(node.value))"
                >
                  <button
                    type="button"
                    class="tree-op-btn danger"
                    aria-label="删除部门"
                    @click.stop
                  >
                    <DeleteIcon size="13px" />
                  </button>
                </t-popconfirm>
              </div>
            </template>
          </t-tree>
        </div>
      </aside>

      <section class="ys-surface-pad user-panel">
        <div class="ys-section-head">
          <div class="panel-title-wrap">
            <h2 class="ys-section-title">{{ selectedDeptBreadcrumb }}</h2>
            <span class="ys-section-sub tabular-nums">共 {{ pagination.total }} 名成员</span>
          </div>
          <div v-if="authStore.isAdmin" class="ys-toolbar-group">
            <t-button
              v-perm="'sys:user:edit'"
              variant="outline"
              @click="openImportDrawer"
            >
              <template #icon><UploadIcon /></template>
              批量导入
            </t-button>
            <t-button
              v-perm="'sys:user:edit'"
              theme="primary"
              @click="openUserDrawer()"
            >
              <template #icon><AddIcon /></template>
              新增成员
            </t-button>
          </div>
        </div>

        <div class="filter-bar">
          <t-input
            v-model="userFilter.keyword"
            clearable
            placeholder="搜索用户名、姓名或邮箱..."
            style="width: 220px"
            @enter="resetAndLoadUsers"
            @clear="resetAndLoadUsers"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>

          <t-select
            v-model="userFilter.roleCode"
            clearable
            placeholder="全部角色"
            style="width: 144px"
            @change="resetAndLoadUsers"
          >
            <t-option v-for="r in roleOptions" :key="r.roleCode" :value="r.roleCode" :label="r.roleName" />
          </t-select>

          <t-select
            v-model="userFilter.enabled"
            clearable
            placeholder="账号状态"
            style="width: 120px"
            @change="resetAndLoadUsers"
          >
            <t-option :value="true" label="已启用" />
            <t-option :value="false" label="已停用" />
          </t-select>

          <t-button variant="outline" :loading="loadingUsers" @click="loadUsers">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-skeleton
          v-if="loadingUsers && users.length === 0"
          animation="flashed"
          :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }]"
        />

        <template v-else-if="users.length > 0">
          <div class="ys-table-wrap">
            <t-table
              row-key="id"
              :data="users"
              :columns="userColumns"
              :loading="loadingUsers"
              hover
              size="medium"
            >
              <template #username="{ row }">
                <span class="mono">{{ row.username }}</span>
              </template>
              <template #roleCode="{ row }">
                <t-tag
                  size="small"
                  variant="light"
                  :theme="roleTagTheme(row.roleCode)"
                >
                  {{ roleNameByCode(row.roleCode) }}
                </t-tag>
              </template>
              <template #enabled="{ row }">
                <t-switch
                  :value="row.enabled"
                  :disabled="!authStore.isAdmin || row.username === 'admin'"
                  size="small"
                  @change="(v: unknown) => toggleUserEnabled(row, Boolean(v))"
                />
              </template>
              <template #lockStatus="{ row }">
                <div v-if="row.locked" class="lock-cell">
                  <t-tag size="small" variant="light" theme="danger">
                    <template #icon><LockOnIcon /></template>
                    已锁定<span v-if="row.loginFailCount" class="tabular-nums">({{ row.loginFailCount }})</span>
                  </t-tag>
                  <t-popconfirm
                    v-if="authStore.isAdmin"
                    :content="`确认解锁账号 ${row.username} 并清空失败次数？`"
                    @confirm="unlockUser(row)"
                  >
                    <t-link theme="primary" size="small" hover="color">解锁</t-link>
                  </t-popconfirm>
                </div>
                <t-tag v-else size="small" variant="light" theme="success">正常</t-tag>
              </template>
              <template #lastLogin="{ row }">
                <div class="login-meta">
                  <span class="mono time-cell">{{ formatDateTime(row.lastLoginAt) }}</span>
                  <span v-if="row.lastLoginIp" class="mono ip-cell">{{ row.lastLoginIp }}</span>
                </div>
              </template>
              <template #op="{ row }">
                <div v-if="authStore.isAdmin" class="op-actions">
                  <t-link theme="primary" hover="color" @click="openUserDrawer(row)">编辑</t-link>
                  <t-popconfirm content="将重置该用户密码为默认 123456，确认执行？" @confirm="resetPassword(row)">
                    <t-link theme="warning" hover="color">重置密码</t-link>
                  </t-popconfirm>
                  <t-popconfirm v-if="row.username !== 'admin'" content="确认删除该成员账号？" @confirm="deleteUser(row.id)">
                    <t-link theme="danger" hover="color">删除</t-link>
                  </t-popconfirm>
                </div>
                <span v-else class="read-only-tag">只读</span>
              </template>
            </t-table>
          </div>

          <div class="ys-pagination-bar">
            <t-pagination
              v-model="pagination.pageNum"
              v-model:page-size="pagination.pageSize"
              :total="pagination.total"
              :page-size-options="[10, 20, 50]"
              size="small"
              show-jumper
              @change="loadUsers"
            />
          </div>
        </template>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><UsergroupIcon size="20px" /></div>
          <p class="ys-empty-title">未找到匹配的成员账号</p>
          <p class="ys-empty-desc">调整部门、角色或关键词筛选条件，或点击右上角新增企业成员。</p>
        </div>
      </section>
    </div>

    <t-dialog
      v-model:visible="userDrawerVisible"
      :header="editingUserId ? '编辑成员账号' : '新增成员账号'"
      width="560px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="登录用户名">
          <t-input v-model="userForm.username" :disabled="Boolean(editingUserId)" placeholder="英文字母或数字，如 li_ming" />
        </t-form-item>
        <t-form-item v-if="!editingUserId" label="初始密码">
          <t-input v-model="userForm.password" type="password" placeholder="留空默认 123456" />
        </t-form-item>
        <t-form-item label="姓名 / 昵称">
          <t-input v-model="userForm.nickname" placeholder="请输入真实姓名或岗位称呼" />
        </t-form-item>
        <div class="form-row-2">
          <t-form-item label="所属部门">
            <t-tree-select
              v-model="userForm.deptId"
              :data="deptTree"
              :keys="deptTreeKeys"
              :tree-props="{ expandAll: true }"
              filterable
              placeholder="选择所属部门"
            />
          </t-form-item>
          <t-form-item label="角色权限">
            <t-select v-model="userForm.roleCode">
              <t-option
                v-for="r in roleOptions"
                :key="r.roleCode"
                :value="r.roleCode"
                :label="`${r.roleName} (${r.roleCode})`"
              />
            </t-select>
          </t-form-item>
        </div>
        <div class="form-row-2">
          <t-form-item label="企业邮箱">
            <t-input v-model="userForm.email" placeholder="name@yosoo.cn" />
          </t-form-item>
          <t-form-item label="手机号">
            <t-input v-model="userForm.phone" placeholder="13800000000" />
          </t-form-item>
        </div>
        <t-form-item label="账号状态">
          <t-switch v-model="userForm.enabled" />
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="userDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingUser" @click="saveUser">保存</t-button>
        </div>
      </template>
    </t-dialog>

    <t-dialog
      v-model:visible="deptDrawerVisible"
      :header="editingDeptId ? '编辑部门信息' : '新增组织部门'"
      width="520px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="上级部门">
          <t-tree-select
            v-model="deptForm.parentId"
            :data="parentDeptOptions"
            :keys="deptTreeKeys"
            :tree-props="{ expandAll: true }"
            placeholder="选择上级部门"
          />
        </t-form-item>
        <t-form-item label="部门名称">
          <t-input v-model="deptForm.deptName" placeholder="如 质量管理部" />
        </t-form-item>
        <t-form-item label="部门编码">
          <t-input v-model="deptForm.deptCode" placeholder="唯一编码，如 QA_DEPT" />
        </t-form-item>
        <div class="form-row-2">
          <t-form-item label="负责人">
            <t-input v-model="deptForm.leaderName" placeholder="负责人姓名" />
          </t-form-item>
          <t-form-item label="排序权重">
            <t-input-number v-model="deptForm.sortOrder" theme="normal" :min="0" :max="999" style="width: 100%" />
          </t-form-item>
        </div>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="deptDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingDept" @click="saveDept">保存</t-button>
        </div>
      </template>
    </t-dialog>

    <t-dialog
      v-model:visible="importDrawerVisible"
      header="批量导入企业成员"
      width="560px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll import-wrap">
        <div class="import-step">
          <span class="import-step-title">1. 下载标准 CSV 导入模板</span>
          <p class="import-step-desc">按模板列格式填写用户名、姓名、部门编码、角色编码、邮箱与手机号。</p>
          <t-button variant="outline" size="small" :loading="downloadingTemplate" @click="downloadImportTemplate">
            <template #icon><DownloadIcon /></template>
            下载 CSV 导入模板
          </t-button>
        </div>

        <div class="import-step">
          <span class="import-step-title">2. 上传 CSV 文件执行导入</span>
          <div class="csv-dropzone" @click="csvInputRef?.click()">
            <input
              ref="csvInputRef"
              type="file"
              accept=".csv,text/csv"
              class="hidden-file"
              @change="onCsvSelected"
            />
            <UploadIcon size="20px" class="drop-icon" />
            <strong v-if="importFile">{{ importFile.name }}</strong>
            <strong v-else>点击选择 CSV 文件</strong>
            <span class="import-step-desc">仅支持 UTF-8 编码的 .csv 文件</span>
          </div>
        </div>

        <div v-if="importResult" class="import-result">
          <t-alert
            :theme="importResult.errors?.length ? 'warning' : 'success'"
            :message="`导入完成：成功 ${importResult.imported} 条 / 跳过 ${importResult.skipped} 条`"
          />
          <div v-if="importResult.errors?.length" class="import-errors">
            <div class="import-errors-title">异常行明细 ({{ importResult.errors.length }})</div>
            <ul class="import-errors-list">
              <li v-for="(err, idx) in importResult.errors" :key="idx" class="mono">{{ err }}</li>
            </ul>
          </div>
        </div>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="importDrawerVisible = false">关闭</t-button>
          <t-button theme="primary" :loading="importingUsers" :disabled="!importFile" @click="submitImportCsv">
            开始导入
          </t-button>
        </div>
      </template>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol, type TreeNodeModel, type TreeNodeValue } from 'tdesign-vue-next'
import {
  AddIcon,
  DeleteIcon,
  DownloadIcon,
  EditIcon,
  FolderIcon,
  LockOnIcon,
  RefreshIcon,
  SearchIcon,
  UploadIcon,
  UsergroupIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { DeptTreeVO, PageResult, SysRole, UserImportResultVO, UserVO } from '@/types/api'
import { formatDateTime, roleLabel } from '@/utils/format'

const authStore = useAuthStore()

const deptTree = ref<DeptTreeVO[]>([])
const loadingDepts = ref(false)
const deptSearch = ref('')
const selectedDeptId = ref<number | undefined>(undefined)

const users = ref<UserVO[]>([])
const loadingUsers = ref(false)
const roles = ref<SysRole[]>([])

const userFilter = reactive<{
  keyword: string
  roleCode: string | undefined
  enabled: boolean | undefined
}>({
  keyword: '',
  roleCode: undefined,
  enabled: undefined
})

const pagination = reactive({
  pageNum: 1,
  pageSize: 10,
  total: 0
})

const deptTreeKeys = { value: 'id', label: 'deptName', children: 'children' }

const userDrawerVisible = ref(false)
const editingUserId = ref<number | null>(null)
const savingUser = ref(false)
const userForm = reactive({
  username: '',
  password: '',
  nickname: '',
  email: '',
  phone: '',
  deptId: 1,
  roleCode: 'EMPLOYEE',
  enabled: true
})

const deptDrawerVisible = ref(false)
const editingDeptId = ref<number | null>(null)
const savingDept = ref(false)
const deptForm = reactive({
  parentId: 0,
  deptName: '',
  deptCode: '',
  leaderName: '',
  sortOrder: 0
})

const importDrawerVisible = ref(false)
const downloadingTemplate = ref(false)
const importingUsers = ref(false)
const csvInputRef = ref<HTMLInputElement | null>(null)
const importFile = ref<File | null>(null)
const importResult = ref<UserImportResultVO | null>(null)

const defaultRoles: Array<{ roleCode: string; roleName: string }> = [
  { roleCode: 'EMPLOYEE', roleName: '普通员工' },
  { roleCode: 'MANAGER', roleName: '部门经理' },
  { roleCode: 'FINANCE', roleName: '财务复核' },
  { roleCode: 'HR', roleName: '人事专员' },
  { roleCode: 'ADMIN', roleName: '系统管理员' }
]

const roleOptions = computed(() => (roles.value.length > 0 ? roles.value : defaultRoles))

const userColumns: PrimaryTableCol<UserVO>[] = [
  { colKey: 'username', title: '用户名', width: 120, ellipsis: true },
  { colKey: 'nickname', title: '姓名', width: 112, ellipsis: true },
  { colKey: 'deptName', title: '所属部门', minWidth: 136, ellipsis: true },
  { colKey: 'roleCode', title: '角色', width: 112 },
  { colKey: 'enabled', title: '启用', width: 76 },
  { colKey: 'lockStatus', title: '锁定状态', width: 146 },
  { colKey: 'lastLogin', title: '最近登录 / IP', width: 164 },
  { colKey: 'op', title: '操作', width: 176, fixed: 'right' }
]

const totalDeptUsers = computed(() => {
  const sum = (nodes: DeptTreeVO[]): number =>
    nodes.reduce((acc, n) => acc + (n.userCount || 0) + (n.children ? sum(n.children) : 0), 0)
  return sum(deptTree.value)
})

function findDeptPath(nodes: DeptTreeVO[], targetId: number, trail: string[] = []): string[] | null {
  for (const node of nodes) {
    const next = [...trail, node.deptName]
    if (node.id === targetId) return next
    if (node.children?.length) {
      const hit = findDeptPath(node.children, targetId, next)
      if (hit) return hit
    }
  }
  return null
}

const selectedDeptBreadcrumb = computed(() => {
  if (selectedDeptId.value === undefined) return '全部组织成员'
  const path = findDeptPath(deptTree.value, selectedDeptId.value)
  return path ? path.join(' / ') : `部门 #${selectedDeptId.value}`
})

const deptTreeFilter = computed(() => {
  const q = deptSearch.value.trim().toLowerCase()
  if (!q) return undefined
  return (node: TreeNodeModel) => {
    const d = node.data as DeptTreeVO
    return (
      (d.deptName || '').toLowerCase().includes(q) ||
      (d.deptCode || '').toLowerCase().includes(q)
    )
  }
})

function pruneDeptBranch(nodes: DeptTreeVO[], excludeId: number | null): DeptTreeVO[] {
  return nodes
    .filter((n) => n.id !== excludeId)
    .map((n) => ({
      ...n,
      children: n.children ? pruneDeptBranch(n.children, excludeId) : undefined
    }))
}

const parentDeptOptions = computed<DeptTreeVO[]>(() => [
  { id: 0, parentId: -1, deptName: '顶级组织（无上级）', deptCode: 'ROOT' },
  ...pruneDeptBranch(deptTree.value, editingDeptId.value)
])

function roleNameByCode(code?: string) {
  if (!code) return '-'
  const found = roles.value.find((r) => r.roleCode === code)
  return found ? found.roleName : roleLabel(code)
}

function roleTagTheme(code?: string): 'danger' | 'primary' | 'warning' | 'default' {
  if (code === 'ADMIN') return 'danger'
  if (code === 'MANAGER') return 'primary'
  if (code === 'FINANCE') return 'warning'
  return 'default'
}

async function loadDeptTree() {
  loadingDepts.value = true
  try {
    const { data } = await request.get<ApiResult<DeptTreeVO[]>>('/admin/depts/tree')
    deptTree.value = data.data || []
  } finally {
    loadingDepts.value = false
  }
}

async function loadRoles() {
  if (!authStore.hasPerm('sys:role:list')) {
    roles.value = []
    return
  }
  try {
    const { data } = await request.get<ApiResult<SysRole[]>>('/admin/roles')
    roles.value = data.data || []
  } catch {
    roles.value = []
  }
}

async function loadUsers() {
  loadingUsers.value = true
  try {
    const params: Record<string, unknown> = {
      pageNum: pagination.pageNum,
      pageSize: pagination.pageSize
    }
    if (selectedDeptId.value !== undefined) params.deptId = selectedDeptId.value
    if (userFilter.keyword.trim()) params.keyword = userFilter.keyword.trim()
    if (userFilter.roleCode) params.roleCode = userFilter.roleCode
    if (userFilter.enabled !== undefined) params.enabled = userFilter.enabled

    const { data } = await request.get<ApiResult<PageResult<UserVO> | UserVO[]>>('/admin/users', { params })
    const payload = data.data
    if (Array.isArray(payload)) {
      users.value = payload
      pagination.total = payload.length
    } else {
      users.value = payload?.records || []
      pagination.total = Number(payload?.total ?? 0)
    }
  } finally {
    loadingUsers.value = false
  }
}

function resetAndLoadUsers() {
  pagination.pageNum = 1
  loadUsers()
}

function selectAllDepts() {
  selectedDeptId.value = undefined
  resetAndLoadUsers()
}

function onDeptActive(values: Array<TreeNodeValue>) {
  const next = values.length > 0 ? Number(values[0]) : undefined
  selectedDeptId.value = Number.isNaN(next) ? undefined : next
  resetAndLoadUsers()
}

function firstDeptId(): number {
  return deptTree.value[0]?.id || 1
}

function openUserDrawer(row?: UserVO) {
  if (row) {
    editingUserId.value = row.id
    userForm.username = row.username
    userForm.password = ''
    userForm.nickname = row.nickname
    userForm.email = row.email || ''
    userForm.phone = row.phone || ''
    userForm.deptId = row.deptId
    userForm.roleCode = row.roleCode
    userForm.enabled = row.enabled
  } else {
    editingUserId.value = null
    userForm.username = ''
    userForm.password = ''
    userForm.nickname = ''
    userForm.email = ''
    userForm.phone = ''
    userForm.deptId = selectedDeptId.value ?? firstDeptId()
    userForm.roleCode = 'EMPLOYEE'
    userForm.enabled = true
  }
  userDrawerVisible.value = true
}

async function saveUser() {
  if (!userForm.nickname.trim() || (!editingUserId.value && !userForm.username.trim())) {
    MessagePlugin.warning('请填写用户名和姓名')
    return
  }
  savingUser.value = true
  try {
    const payload = {
      username: userForm.username.trim(),
      password: userForm.password || undefined,
      nickname: userForm.nickname.trim(),
      email: userForm.email.trim(),
      phone: userForm.phone.trim(),
      deptId: userForm.deptId,
      roleCode: userForm.roleCode,
      enabled: userForm.enabled
    }
    if (editingUserId.value) {
      await request.put(`/admin/users/${editingUserId.value}`, payload)
      MessagePlugin.success('成员信息已更新')
    } else {
      await request.post('/admin/users', payload)
      MessagePlugin.success('成员账号已创建')
    }
    userDrawerVisible.value = false
    await Promise.all([loadUsers(), loadDeptTree()])
  } finally {
    savingUser.value = false
  }
}

async function toggleUserEnabled(row: UserVO, enabled: boolean) {
  await request.put(`/admin/users/${row.id}`, {
    nickname: row.nickname,
    email: row.email,
    phone: row.phone,
    deptId: row.deptId,
    roleCode: row.roleCode,
    enabled
  })
  row.enabled = enabled
  MessagePlugin.success(enabled ? '账号已启用' : '账号已停用')
}

async function unlockUser(row: UserVO) {
  await request.post(`/admin/users/${row.id}/unlock`)
  row.locked = false
  row.loginFailCount = 0
  MessagePlugin.success(`账号 ${row.username} 已解锁`)
}

async function resetPassword(row: UserVO) {
  await request.post(`/admin/users/${row.id}/reset-password`, { password: '123456' })
  MessagePlugin.success(`已将 ${row.username} 的密码重置为 123456`)
}

async function deleteUser(id: number) {
  await request.delete(`/admin/users/${id}`)
  MessagePlugin.success('成员账号已删除')
  await Promise.all([loadUsers(), loadDeptTree()])
}

function openDeptDrawer(row?: DeptTreeVO, presetParentId?: number) {
  if (row) {
    editingDeptId.value = row.id
    deptForm.parentId = row.parentId ?? 0
    deptForm.deptName = row.deptName
    deptForm.deptCode = row.deptCode
    deptForm.leaderName = row.leaderName || ''
    deptForm.sortOrder = row.sortOrder ?? 0
  } else {
    editingDeptId.value = null
    deptForm.parentId = presetParentId ?? 0
    deptForm.deptName = ''
    deptForm.deptCode = ''
    deptForm.leaderName = ''
    deptForm.sortOrder = 0
  }
  deptDrawerVisible.value = true
}

async function saveDept() {
  if (!deptForm.deptName.trim() || !deptForm.deptCode.trim()) {
    MessagePlugin.warning('请填写部门名称和部门编码')
    return
  }
  savingDept.value = true
  try {
    const payload = {
      parentId: deptForm.parentId ?? 0,
      deptName: deptForm.deptName.trim(),
      deptCode: deptForm.deptCode.trim().toUpperCase(),
      leaderName: deptForm.leaderName.trim(),
      sortOrder: deptForm.sortOrder
    }
    if (editingDeptId.value) {
      await request.put(`/admin/depts/${editingDeptId.value}`, payload)
      MessagePlugin.success('部门信息已更新')
    } else {
      await request.post('/admin/depts', payload)
      MessagePlugin.success('部门已创建')
    }
    deptDrawerVisible.value = false
    await loadDeptTree()
  } finally {
    savingDept.value = false
  }
}

async function deleteDept(id: number) {
  await request.delete(`/admin/depts/${id}`)
  MessagePlugin.success('部门已删除')
  if (selectedDeptId.value === id) {
    selectedDeptId.value = undefined
  }
  await Promise.all([loadDeptTree(), loadUsers()])
}

function openImportDrawer() {
  importFile.value = null
  importResult.value = null
  importDrawerVisible.value = true
}

function onCsvSelected(e: Event) {
  const input = e.target as HTMLInputElement
  importFile.value = input.files?.[0] || null
  importResult.value = null
  input.value = ''
}

async function downloadImportTemplate() {
  downloadingTemplate.value = true
  try {
    const res = await request.get('/admin/users/import-template', { responseType: 'blob' })
    const blob = new Blob([res.data], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = 'user-import-template.csv'
    a.click()
    URL.revokeObjectURL(url)
    MessagePlugin.success('模板下载已开始')
  } finally {
    downloadingTemplate.value = false
  }
}

async function submitImportCsv() {
  if (!importFile.value) {
    MessagePlugin.warning('请先选择 CSV 文件')
    return
  }
  importingUsers.value = true
  try {
    const fd = new FormData()
    fd.append('file', importFile.value)
    const { data } = await request.post<ApiResult<UserImportResultVO>>('/admin/users/import', fd, {
      headers: { 'Content-Type': 'multipart/form-data' }
    })
    importResult.value = data.data
    MessagePlugin.success(`导入完成：成功 ${data.data.imported} 条，跳过 ${data.data.skipped} 条`)
    if (data.data.imported > 0) {
      await Promise.all([loadUsers(), loadDeptTree()])
    }
  } finally {
    importingUsers.value = false
  }
}

onMounted(async () => {
  await Promise.all([loadDeptTree(), loadRoles(), loadUsers()])
})
</script>

<style scoped>
.org-split {
  display: grid;
  grid-template-columns: 300px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
  width: 100%;
  min-width: 0;
}

.dept-rail {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}

.rail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.rail-search {
  width: 100%;
}

.all-dept-btn {
  width: 100%;
  border: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  border-radius: var(--ys-radius-control);
  padding: 7px 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  cursor: pointer;
  font-size: 13px;
  font-weight: 500;
  color: var(--ys-ink-primary);
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.all-dept-btn:hover {
  border-color: var(--ys-border-strong);
  background: #ffffff;
}

.all-dept-btn.active {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
  color: var(--ys-brand);
}

.all-dept-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.dept-tree-wrap {
  max-height: calc(100vh - 280px);
  overflow-y: auto;
  overflow-x: auto;
}

.dept-tree-wrap :deep(.t-tree__item) {
  position: relative;
  padding-right: 8px;
}

.dept-tree-wrap :deep(.t-tree__label) {
  flex: 1;
  min-width: 0;
  padding-right: 4px;
}

.dept-tree-wrap :deep(.t-tree__operations) {
  position: absolute;
  right: 4px;
  top: 50%;
  transform: translateY(-50%);
  background: rgba(255, 255, 255, 0.96);
  box-shadow: -10px 0 12px rgba(255, 255, 255, 0.94);
  padding: 2px 4px;
  border-radius: 4px;
  opacity: 0;
  pointer-events: none;
  transition: opacity var(--ys-transition);
  z-index: 2;
}

.dept-tree-wrap :deep(.t-tree__item:hover .t-tree__operations),
.dept-tree-wrap :deep(.t-tree__item:focus-within .t-tree__operations) {
  opacity: 1;
  pointer-events: auto;
}

.tree-node-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  max-width: 100%;
}

.tree-node-name {
  white-space: nowrap;
  font-size: 13px;
}

.dept-count-pill {
  font-size: 11px;
  line-height: 16px;
  padding: 0 6px;
  border-radius: 999px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  color: var(--ys-ink-muted);
  flex-shrink: 0;
}

.tree-node-ops {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}

.tree-op-btn {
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

.tree-op-btn:hover {
  background: var(--ys-bg-subtle);
  color: var(--ys-brand);
}

.tree-op-btn.danger:hover {
  color: var(--ys-danger);
}

.user-panel {
  min-width: 0;
  overflow: hidden;
}

.panel-title-wrap {
  display: flex;
  align-items: baseline;
  gap: 10px;
  min-width: 0;
  flex: 1;
  flex-wrap: wrap;
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.lock-cell {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.login-meta {
  display: flex;
  flex-direction: column;
  line-height: 1.35;
}

.time-cell {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.ip-cell {
  font-size: 11.5px;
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

.import-wrap {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.import-step {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
}

.import-step-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.import-step-desc {
  margin: 0;
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.csv-dropzone {
  width: 100%;
  border: 1px dashed var(--ys-border-strong);
  border-radius: 8px;
  background: var(--ys-bg-subtle);
  padding: 20px 16px;
  text-align: center;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--ys-ink-primary);
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.csv-dropzone:hover {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.hidden-file {
  display: none;
}

.drop-icon {
  color: var(--ys-brand);
}

.import-result {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.import-errors {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 10px 12px;
  background: var(--ys-bg-subtle);
}

.import-errors-title {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ys-danger);
  margin-bottom: 6px;
}

.import-errors-list {
  margin: 0;
  padding-left: 18px;
  max-height: 180px;
  overflow-y: auto;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ys-ink-secondary);
}

@media (max-width: 900px) {
  .org-split {
    grid-template-columns: 1fr;
  }
  .dept-tree-wrap {
    max-height: 260px;
  }
}

@media (max-width: 540px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
