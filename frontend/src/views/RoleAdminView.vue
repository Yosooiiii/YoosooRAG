<template>
  <div class="ys-page">
    <t-alert
      v-if="!authStore.isAdmin"
      theme="info"
      message="当前为只读视图，角色维护与菜单权限分配仅限系统管理员操作。"
    />

    <section class="ys-surface-pad">
      <div class="ys-toolbar filter-bar">
        <div class="ys-toolbar-group">
          <t-input
            v-model="keyword"
            clearable
            placeholder="搜索角色名称或编码..."
            style="width: 240px"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>
          <t-button variant="outline" :loading="loading" @click="loadRoles">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-button
          v-if="authStore.isAdmin"
          v-perm="'sys:role:edit'"
          theme="primary"
          @click="openRoleDrawer()"
        >
          <template #icon><AddIcon /></template>
          新增角色
        </t-button>
      </div>

      <t-skeleton
        v-if="loading && roles.length === 0"
        animation="flashed"
        :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }]"
      />

      <div v-else-if="filteredRoles.length > 0" class="ys-table-wrap">
        <t-table
          row-key="id"
          :data="filteredRoles"
          :columns="columns"
          :loading="loading"
          hover
          size="medium"
        >
          <template #roleName="{ row }">
            <div class="role-name-cell">
              <span>{{ row.roleName }}</span>
              <t-tag v-if="row.isSystem" size="small" variant="outline" theme="default">系统内置</t-tag>
            </div>
          </template>

          <template #roleCode="{ row }">
            <span class="mono">{{ row.roleCode }}</span>
          </template>

          <template #dataScope="{ row }">
            <t-tag size="small" variant="light" :theme="scopeTheme(row.dataScope)">
              {{ dataScopeLabel(row.dataScope) }}
            </t-tag>
          </template>

          <template #enabled="{ row }">
            <t-switch
              :value="row.enabled"
              :disabled="!authStore.isAdmin || Boolean(row.isSystem)"
              size="small"
              @change="(v: unknown) => toggleEnabled(row, Boolean(v))"
            />
          </template>

          <template #op="{ row }">
            <div v-if="authStore.isAdmin" class="op-actions">
              <t-link theme="primary" hover="color" @click="openPermDrawer(row)">分配权限</t-link>
              <t-link theme="primary" hover="color" @click="openRoleDrawer(row)">编辑</t-link>
              <t-popconfirm
                v-if="!row.isSystem"
                :content="`确认删除角色「${row.roleName}」？`"
                @confirm="deleteRole(row.id)"
              >
                <t-link theme="danger" hover="color">删除</t-link>
              </t-popconfirm>
            </div>
            <span v-else class="read-only-tag">只读</span>
          </template>
        </t-table>
      </div>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><UserSafetyIcon size="20px" /></div>
        <p class="ys-empty-title">暂无匹配的角色数据</p>
        <p class="ys-empty-desc">配置 RBAC 角色与数据权限范围，精细化控制菜单与操作权限。</p>
      </div>
    </section>

    <t-dialog
      v-model:visible="roleDrawerVisible"
      :header="editingRoleId ? '编辑角色' : '新增角色'"
      width="540px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="角色名称">
          <t-input v-model="roleForm.roleName" placeholder="如 审计专员" />
        </t-form-item>
        <t-form-item label="角色编码">
          <t-input
            v-model="roleForm.roleCode"
            :disabled="editingRoleSystem"
            placeholder="大写英文与下划线，如 AUDITOR"
          />
        </t-form-item>
        <div class="form-row-2">
          <t-form-item label="数据权限范围">
            <t-select v-model="roleForm.dataScope">
              <t-option value="ALL" label="全部数据 (ALL)" />
              <t-option value="DEPT_AND_CHILD" label="本部门及以下 (DEPT_AND_CHILD)" />
              <t-option value="DEPT" label="仅本部门 (DEPT)" />
              <t-option value="SELF" label="仅本人 (SELF)" />
            </t-select>
          </t-form-item>
          <t-form-item label="排序权重">
            <t-input-number v-model="roleForm.sortOrder" theme="normal" :min="0" :max="999" style="width: 100%" />
          </t-form-item>
        </div>
        <t-form-item label="启用状态">
          <t-switch v-model="roleForm.enabled" :disabled="editingRoleSystem" />
        </t-form-item>
        <t-form-item label="备注说明">
          <t-textarea v-model="roleForm.remark" :autosize="{ minRows: 2, maxRows: 4 }" placeholder="描述角色职责边界" />
        </t-form-item>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="roleDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingRole" @click="saveRole">保存</t-button>
        </div>
      </template>
    </t-dialog>

    <t-dialog
      v-model:visible="permDrawerVisible"
      :header="authRole ? `分配权限 · ${authRole.roleName}` : '分配权限'"
      width="580px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll perm-drawer-body">
        <div class="perm-section">
          <label class="perm-label">数据权限范围</label>
          <t-select v-model="authDataScope" style="width: 100%">
            <t-option value="ALL" label="全部数据 (ALL)" />
            <t-option value="DEPT_AND_CHILD" label="本部门及以下 (DEPT_AND_CHILD)" />
            <t-option value="DEPT" label="仅本部门 (DEPT)" />
            <t-option value="SELF" label="仅本人 (SELF)" />
          </t-select>
        </div>

        <div class="perm-section">
          <div class="perm-tree-head">
            <span class="perm-label">菜单与按钮权限（已选 <strong class="tabular-nums">{{ checkedMenuIds.length }}</strong> 项）</span>
            <div class="perm-tree-tools">
              <label class="strict-toggle">
                <t-switch v-model="linkParentChild" size="small" />
                <span>父子联动</span>
              </label>
              <t-link size="small" theme="primary" @click="selectAllMenus">全选</t-link>
              <t-link size="small" theme="default" @click="checkedMenuIds = []">清空</t-link>
            </div>
          </div>

          <t-skeleton
            v-if="loadingPerms"
            animation="flashed"
            :row-col="[{ height: '32px' }, { height: '32px' }, { height: '32px' }, { height: '32px' }]"
          />

          <div v-else class="perm-tree-box">
            <t-tree
              v-model="checkedMenuIds"
              :data="menuTree"
              :keys="menuTreeKeys"
              :check-strictly="!linkParentChild"
              value-mode="all"
              checkable
              expand-all
              hover
            >
              <template #label="{ node }">
                <div class="menu-check-label">
                  <span>{{ node.label }}</span>
                  <t-tag
                    size="small"
                    variant="light"
                    :theme="menuTypeTheme((node.data as MenuTreeVO).menuType)"
                  >
                    {{ menuTypeShort((node.data as MenuTreeVO).menuType) }}
                  </t-tag>
                  <span v-if="(node.data as MenuTreeVO).perms" class="mono perm-code">
                    {{ (node.data as MenuTreeVO).perms }}
                  </span>
                </div>
              </template>
            </t-tree>
          </div>
        </div>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="permDrawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="savingPerms" @click="saveRoleMenus">保存授权</t-button>
        </div>
      </template>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import { AddIcon, RefreshIcon, SearchIcon, UserSafetyIcon } from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { MenuTreeVO, SysRole } from '@/types/api'
import { dataScopeLabel } from '@/utils/format'

const authStore = useAuthStore()

const loading = ref(false)
const roles = ref<SysRole[]>([])
const keyword = ref('')

const roleDrawerVisible = ref(false)
const editingRoleId = ref<number | null>(null)
const editingRoleSystem = ref(false)
const savingRole = ref(false)
const roleForm = reactive({
  roleName: '',
  roleCode: '',
  dataScope: 'DEPT_AND_CHILD',
  sortOrder: 0,
  enabled: true,
  remark: ''
})

const permDrawerVisible = ref(false)
const loadingPerms = ref(false)
const savingPerms = ref(false)
const authRole = ref<SysRole | null>(null)
const authDataScope = ref('DEPT_AND_CHILD')
const menuTree = ref<MenuTreeVO[]>([])
const checkedMenuIds = ref<number[]>([])
const linkParentChild = ref(true)

const menuTreeKeys = { value: 'id', label: 'menuName', children: 'children' }

const columns: PrimaryTableCol<SysRole>[] = [
  { colKey: 'roleName', title: '角色名称', width: 200, ellipsis: true },
  { colKey: 'roleCode', title: '角色编码', width: 150, ellipsis: true },
  { colKey: 'dataScope', title: '数据权限', width: 140 },
  { colKey: 'enabled', title: '状态', width: 84 },
  { colKey: 'remark', title: '备注说明', minWidth: 200, ellipsis: true },
  { colKey: 'op', title: '操作', width: 196, fixed: 'right' }
]

const filteredRoles = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  if (!q) return roles.value
  return roles.value.filter(
    (r) =>
      r.roleName.toLowerCase().includes(q) ||
      r.roleCode.toLowerCase().includes(q) ||
      (r.remark || '').toLowerCase().includes(q)
  )
})

function scopeTheme(scope?: string): 'danger' | 'primary' | 'warning' | 'default' {
  if (scope === 'ALL') return 'danger'
  if (scope === 'DEPT_AND_CHILD') return 'primary'
  if (scope === 'DEPT') return 'warning'
  return 'default'
}

function menuTypeTheme(t?: string): 'primary' | 'success' | 'warning' | 'default' {
  if (t === 'M') return 'primary'
  if (t === 'C') return 'success'
  if (t === 'F') return 'warning'
  return 'default'
}

function menuTypeShort(t?: string): string {
  if (t === 'M') return '目录'
  if (t === 'C') return '菜单'
  if (t === 'F') return '按钮'
  return t || '-'
}

function collectAllMenuIds(nodes: MenuTreeVO[]): number[] {
  const ids: number[] = []
  const walk = (list: MenuTreeVO[]) => {
    for (const item of list) {
      ids.push(item.id)
      if (item.children?.length) walk(item.children)
    }
  }
  walk(nodes)
  return ids
}

function selectAllMenus() {
  checkedMenuIds.value = collectAllMenuIds(menuTree.value)
}

async function loadRoles() {
  loading.value = true
  try {
    const { data } = await request.get<ApiResult<SysRole[]>>('/admin/roles')
    roles.value = data.data || []
  } finally {
    loading.value = false
  }
}

async function ensureMenuTree() {
  if (menuTree.value.length > 0) return
  const { data } = await request.get<ApiResult<MenuTreeVO[]>>('/admin/menus/tree')
  menuTree.value = data.data || []
}

function openRoleDrawer(row?: SysRole) {
  if (row) {
    editingRoleId.value = row.id
    editingRoleSystem.value = Boolean(row.isSystem)
    roleForm.roleName = row.roleName
    roleForm.roleCode = row.roleCode
    roleForm.dataScope = row.dataScope || 'DEPT_AND_CHILD'
    roleForm.sortOrder = row.sortOrder ?? 0
    roleForm.enabled = row.enabled
    roleForm.remark = row.remark || ''
  } else {
    editingRoleId.value = null
    editingRoleSystem.value = false
    roleForm.roleName = ''
    roleForm.roleCode = ''
    roleForm.dataScope = 'DEPT_AND_CHILD'
    roleForm.sortOrder = roles.value.length + 1
    roleForm.enabled = true
    roleForm.remark = ''
  }
  roleDrawerVisible.value = true
}

async function saveRole() {
  if (!roleForm.roleName.trim() || !roleForm.roleCode.trim()) {
    MessagePlugin.warning('请填写角色名称和角色编码')
    return
  }
  savingRole.value = true
  try {
    const payload = {
      roleName: roleForm.roleName.trim(),
      roleCode: roleForm.roleCode.trim().toUpperCase(),
      dataScope: roleForm.dataScope,
      sortOrder: roleForm.sortOrder,
      enabled: roleForm.enabled,
      remark: roleForm.remark.trim()
    }
    if (editingRoleId.value) {
      await request.put(`/admin/roles/${editingRoleId.value}`, payload)
      MessagePlugin.success('角色信息已更新')
    } else {
      await request.post('/admin/roles', payload)
      MessagePlugin.success('角色已创建')
    }
    roleDrawerVisible.value = false
    await loadRoles()
  } finally {
    savingRole.value = false
  }
}

async function toggleEnabled(row: SysRole, enabled: boolean) {
  await request.put(`/admin/roles/${row.id}`, {
    roleName: row.roleName,
    roleCode: row.roleCode,
    dataScope: row.dataScope,
    sortOrder: row.sortOrder,
    enabled,
    remark: row.remark
  })
  row.enabled = enabled
  MessagePlugin.success(enabled ? '角色已启用' : '角色已停用')
}

async function deleteRole(id: number) {
  await request.delete(`/admin/roles/${id}`)
  MessagePlugin.success('角色已删除')
  await loadRoles()
}

async function openPermDrawer(row: SysRole) {
  authRole.value = row
  authDataScope.value = row.dataScope || 'DEPT_AND_CHILD'
  checkedMenuIds.value = []
  permDrawerVisible.value = true
  loadingPerms.value = true
  try {
    await ensureMenuTree()
    const { data } = await request.get<ApiResult<number[]>>(`/admin/roles/${row.id}/menus`)
    checkedMenuIds.value = (data.data || []).map((n) => Number(n))
  } finally {
    loadingPerms.value = false
  }
}

async function saveRoleMenus() {
  if (!authRole.value) return
  savingPerms.value = true
  try {
    await request.put(`/admin/roles/${authRole.value.id}/menus`, {
      menuIds: checkedMenuIds.value.map((n) => Number(n)),
      dataScope: authDataScope.value
    })
    MessagePlugin.success(`已更新角色「${authRole.value.roleName}」的权限配置`)
    permDrawerVisible.value = false
    await Promise.all([loadRoles(), authStore.refreshMenus().catch(() => {})])
  } finally {
    savingPerms.value = false
  }
}

onMounted(loadRoles)
</script>

<style scoped>
.filter-bar {
  margin-bottom: 14px;
}

.role-name-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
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

.perm-drawer-body {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.perm-section {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.perm-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.perm-tree-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.perm-tree-tools {
  display: flex;
  align-items: center;
  gap: 10px;
}

.strict-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--ys-ink-secondary);
}

.perm-tree-box {
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  padding: 10px 8px;
  max-height: calc(100vh - 290px);
  overflow-y: auto;
}

.menu-check-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}

.perm-code {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

@media (max-width: 540px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
