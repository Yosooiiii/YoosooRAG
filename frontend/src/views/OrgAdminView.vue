<template>
  <div class="ys-page">
    <t-alert
      v-if="!authStore.isAdmin"
      theme="info"
      message="当前角色具备组织架构与人员只读权限；新增、编辑、启停账号与密码重置仅限系统管理员操作。"
    />

    <section class="ys-surface-pad">
      <div class="ys-toolbar tab-bar">
        <t-tabs v-model="activeTab" class="clean-tabs">
          <t-tab-panel value="users" :label="`成员管理 (${users.length})`" />
          <t-tab-panel value="depts" :label="`组织部门 (${depts.length})`" />
        </t-tabs>

        <div class="ys-toolbar-group">
          <t-button v-if="activeTab === 'users' && authStore.isAdmin" theme="primary" @click="openUserDrawer()">
            <template #icon><AddIcon /></template>
            新增成员
          </t-button>
          <t-button v-if="activeTab === 'depts' && authStore.isAdmin" theme="primary" @click="openDeptDrawer()">
            <template #icon><AddIcon /></template>
            新增部门
          </t-button>
        </div>
      </div>

      <template v-if="activeTab === 'users'">
        <div class="filter-bar">
          <t-input
            v-model="userFilter.keyword"
            clearable
            placeholder="搜索用户名、姓名或邮箱..."
            style="width: 240px"
            @enter="loadUsers"
            @clear="loadUsers"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>

          <t-select
            v-model="userFilter.deptId"
            clearable
            placeholder="按部门筛选"
            style="width: 180px"
            @change="loadUsers"
          >
            <t-option v-for="d in depts" :key="d.id" :value="d.id" :label="d.deptName" />
          </t-select>

          <t-button variant="outline" @click="loadUsers">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-skeleton v-if="loadingUsers && !users.length" animation="flashed" :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }]" />

        <div v-else-if="users.length > 0" class="ys-table-wrap">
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
                :theme="row.roleCode === 'ADMIN' ? 'danger' : row.roleCode === 'MANAGER' ? 'primary' : row.roleCode === 'FINANCE' ? 'warning' : 'default'"
              >
                {{ roleLabel(row.roleCode) }}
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
            <template #createdAt="{ row }">
              <span class="mono time-cell">{{ formatDateTime(row.createdAt) }}</span>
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

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><UsergroupIcon size="20px" /></div>
          <p class="ys-empty-title">未找到匹配的成员账号</p>
          <p class="ys-empty-desc">调整关键词或部门筛选条件，或点击右上角新增企业成员。</p>
        </div>
      </template>

      <template v-else>
        <t-skeleton v-if="loadingDepts && !depts.length" animation="flashed" :row-col="[{ height: '42px' }, { height: '42px' }]" />

        <div v-else-if="depts.length > 0" class="ys-table-wrap">
          <t-table
            row-key="id"
            :data="depts"
            :columns="deptColumns"
            :loading="loadingDepts"
            hover
            size="medium"
          >
            <template #deptCode="{ row }">
              <span class="mono">{{ row.deptCode }}</span>
            </template>
            <template #parentId="{ row }">
              <span>{{ deptName(row.parentId) }}</span>
            </template>
            <template #sortOrder="{ row }">
              <span class="tabular-nums">{{ row.sortOrder ?? 0 }}</span>
            </template>
            <template #op="{ row }">
              <div v-if="authStore.isAdmin" class="op-actions">
                <t-link theme="primary" hover="color" @click="openDeptDrawer(row)">编辑</t-link>
                <t-popconfirm content="确认删除该部门？部门下存在成员或文档时将阻止删除。" @confirm="deleteDept(row.id)">
                  <t-link theme="danger" hover="color">删除</t-link>
                </t-popconfirm>
              </div>
              <span v-else class="read-only-tag">只读</span>
            </template>
          </t-table>
        </div>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><FolderIcon size="20px" /></div>
          <p class="ys-empty-title">暂无组织部门数据</p>
          <p class="ys-empty-desc">配置企业组织部门用于文档 ACL 权限隔离与 OA 审批路由。</p>
        </div>
      </template>
    </section>

    <t-drawer v-model:visible="userDrawerVisible" :header="editingUserId ? '编辑成员账号' : '新增成员账号'" size="460px" :close-btn="true">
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
            <t-select v-model="userForm.deptId">
              <t-option v-for="d in depts" :key="d.id" :value="d.id" :label="d.deptName" />
            </t-select>
          </t-form-item>
          <t-form-item label="角色权限">
            <t-select v-model="userForm.roleCode">
              <t-option value="EMPLOYEE" label="普通员工 (EMPLOYEE)" />
              <t-option value="MANAGER" label="部门经理 (MANAGER)" />
              <t-option value="FINANCE" label="财务复核 (FINANCE)" />
              <t-option value="ADMIN" label="系统管理员 (ADMIN)" />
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

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="userDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingUser" @click="saveUser">保存</t-button>
        </div>
      </template>
    </t-drawer>

    <t-drawer v-model:visible="deptDrawerVisible" :header="editingDeptId ? '编辑部门信息' : '新增组织部门'" size="440px" :close-btn="true">
      <t-form label-align="top" class="drawer-form">
        <t-form-item label="上级部门">
          <t-select v-model="deptForm.parentId">
            <t-option :value="0" label="顶级组织（无上级）" />
            <t-option
              v-for="d in depts.filter((x) => x.id !== editingDeptId)"
              :key="d.id"
              :value="d.id"
              :label="d.deptName"
            />
          </t-select>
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

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="deptDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingDept" @click="saveDept">保存</t-button>
        </div>
      </template>
    </t-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import { AddIcon, FolderIcon, RefreshIcon, SearchIcon, UsergroupIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { SysDept, UserVO } from '@/types/api'
import { formatDateTime, roleLabel } from '@/utils/format'

const authStore = useAuthStore()

const activeTab = ref('users')
const users = ref<UserVO[]>([])
const depts = ref<SysDept[]>([])
const loadingUsers = ref(false)
const loadingDepts = ref(false)

const userFilter = reactive<{ keyword: string; deptId: number | undefined }>({
  keyword: '',
  deptId: undefined
})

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

const userColumns: PrimaryTableCol<UserVO>[] = [
  { colKey: 'username', title: '用户名', width: 128, ellipsis: true },
  { colKey: 'nickname', title: '姓名', width: 128, ellipsis: true },
  { colKey: 'deptName', title: '所属部门', minWidth: 150, ellipsis: true },
  { colKey: 'roleCode', title: '角色', width: 118 },
  { colKey: 'email', title: '邮箱', minWidth: 170, ellipsis: true },
  { colKey: 'enabled', title: '状态', width: 84 },
  { colKey: 'createdAt', title: '创建时间', width: 156 },
  { colKey: 'op', title: '操作', width: 180, fixed: 'right' }
]

const deptColumns: PrimaryTableCol<SysDept>[] = [
  { colKey: 'deptName', title: '部门名称', minWidth: 180, ellipsis: true },
  { colKey: 'deptCode', title: '部门编码', width: 148, ellipsis: true },
  { colKey: 'parentId', title: '上级部门', minWidth: 150, ellipsis: true },
  { colKey: 'leaderName', title: '负责人', width: 120, ellipsis: true },
  { colKey: 'sortOrder', title: '排序', width: 84, align: 'right' },
  { colKey: 'op', title: '操作', width: 132, fixed: 'right' }
]

function deptName(parentId?: number) {
  if (!parentId) return '顶级组织'
  return depts.value.find((d) => d.id === parentId)?.deptName || `#${parentId}`
}

async function loadDepts() {
  loadingDepts.value = true
  try {
    const { data } = await request.get<ApiResult<SysDept[]>>('/admin/depts')
    depts.value = data.data || []
  } finally {
    loadingDepts.value = false
  }
}

async function loadUsers() {
  loadingUsers.value = true
  try {
    const params: Record<string, unknown> = {}
    if (userFilter.keyword.trim()) params.keyword = userFilter.keyword.trim()
    if (userFilter.deptId) params.deptId = userFilter.deptId
    const { data } = await request.get<ApiResult<UserVO[]>>('/admin/users', { params })
    users.value = data.data || []
  } finally {
    loadingUsers.value = false
  }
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
    userForm.deptId = depts.value[0]?.id || 1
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
    await loadUsers()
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

async function resetPassword(row: UserVO) {
  await request.post(`/admin/users/${row.id}/reset-password`, { password: '123456' })
  MessagePlugin.success(`已将 ${row.username} 的密码重置为 123456`)
}

async function deleteUser(id: number) {
  await request.delete(`/admin/users/${id}`)
  MessagePlugin.success('成员账号已删除')
  await loadUsers()
}

function openDeptDrawer(row?: SysDept) {
  if (row) {
    editingDeptId.value = row.id
    deptForm.parentId = row.parentId || 0
    deptForm.deptName = row.deptName
    deptForm.deptCode = row.deptCode
    deptForm.leaderName = row.leaderName || ''
    deptForm.sortOrder = row.sortOrder || 0
  } else {
    editingDeptId.value = null
    deptForm.parentId = depts.value[0]?.id || 0
    deptForm.deptName = ''
    deptForm.deptCode = ''
    deptForm.leaderName = ''
    deptForm.sortOrder = depts.value.length + 1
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
      parentId: deptForm.parentId,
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
    await loadDepts()
  } finally {
    savingDept.value = false
  }
}

async function deleteDept(id: number) {
  await request.delete(`/admin/depts/${id}`)
  MessagePlugin.success('部门已删除')
  await loadDepts()
}

onMounted(async () => {
  await loadDepts()
  await loadUsers()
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

.filter-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 14px;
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
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 540px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
