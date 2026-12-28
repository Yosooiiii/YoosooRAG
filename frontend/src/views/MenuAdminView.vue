<template>
  <div class="ys-page">
    <t-alert
      v-if="!authStore.isAdmin"
      theme="info"
      message="当前为只读视图，菜单目录、路由路径及按钮权限标识维护仅限系统管理员操作。"
    />

    <section class="ys-surface-pad">
      <div class="ys-toolbar filter-bar">
        <div class="ys-toolbar-group">
          <t-input
            v-model="keyword"
            clearable
            placeholder="搜索菜单名称、路由或权限标识..."
            style="width: 260px"
          >
            <template #prefix-icon><SearchIcon /></template>
          </t-input>

          <t-button variant="outline" size="medium" @click="expandAll">展开全部</t-button>
          <t-button variant="outline" size="medium" @click="collapseAll">折叠全部</t-button>
          <t-button variant="outline" :loading="loading" @click="loadMenus">
            <template #icon><RefreshIcon /></template>
            刷新
          </t-button>
        </div>

        <t-button
          v-if="authStore.isAdmin"
          v-perm="'sys:menu:edit'"
          theme="primary"
          @click="openMenuDrawer(undefined, 0)"
        >
          <template #icon><AddIcon /></template>
          新增菜单
        </t-button>
      </div>

      <t-skeleton
        v-if="loading && menuTree.length === 0"
        animation="flashed"
        :row-col="[{ height: '42px' }, { height: '42px' }, { height: '42px' }, { height: '42px' }]"
      />

      <div v-else-if="flatRows.length > 0" class="ys-table-wrap">
        <t-table
          row-key="id"
          :data="flatRows"
          :columns="columns"
          :loading="loading"
          hover
          size="medium"
        >
          <template #menuName="{ row }">
            <div class="tree-name-cell" :style="{ paddingLeft: `${row._level * 20}px` }">
              <button
                v-if="row._hasChildren"
                type="button"
                class="expand-toggle"
                :aria-label="expandedIds.has(row.id) ? '折叠' : '展开'"
                @click="toggleExpand(row.id)"
              >
                <ChevronDownIcon v-if="expandedIds.has(row.id)" size="14px" />
                <ChevronRightIcon v-else size="14px" />
              </button>
              <span v-else class="expand-spacer" />
              <span class="menu-name-text" :class="{ 'is-dir': row.menuType === 'M' }">{{ row.menuName }}</span>
            </div>
          </template>

          <template #menuType="{ row }">
            <t-tag size="small" variant="light" :theme="typeMeta(row.menuType).theme">
              {{ typeMeta(row.menuType).label }}
            </t-tag>
          </template>

          <template #path="{ row }">
            <span class="mono muted-cell">{{ row.path || '-' }}</span>
          </template>

          <template #perms="{ row }">
            <span v-if="row.perms" class="mono perm-badge">{{ row.perms }}</span>
            <span v-else class="muted-cell">-</span>
          </template>

          <template #sortOrder="{ row }">
            <span class="tabular-nums">{{ row.sortOrder ?? 0 }}</span>
          </template>

          <template #status="{ row }">
            <div class="status-pills">
              <t-tag size="small" variant="light" :theme="row.visible !== false ? 'primary' : 'default'">
                {{ row.visible !== false ? '显示' : '隐藏' }}
              </t-tag>
              <t-tag size="small" variant="light" :theme="row.enabled !== false ? 'success' : 'danger'">
                {{ row.enabled !== false ? '启用' : '停用' }}
              </t-tag>
            </div>
          </template>

          <template #op="{ row }">
            <div v-if="authStore.isAdmin" class="op-actions">
              <t-link
                v-if="row.menuType !== 'F'"
                theme="primary"
                hover="color"
                @click="openMenuDrawer(undefined, row.id)"
              >
                +子项
              </t-link>
              <t-link theme="primary" hover="color" @click="openMenuDrawer(row)">编辑</t-link>
              <t-popconfirm
                :content="`确认删除「${row.menuName}」？存在子菜单时将阻止删除。`"
                @confirm="deleteMenu(row.id)"
              >
                <t-link theme="danger" hover="color">删除</t-link>
              </t-popconfirm>
            </div>
            <span v-else class="read-only-tag">只读</span>
          </template>
        </t-table>
      </div>

      <div v-else class="ys-empty">
        <div class="ys-empty-icon"><MenuApplicationIcon size="20px" /></div>
        <p class="ys-empty-title">暂无匹配的菜单与权限项</p>
        <p class="ys-empty-desc">维护系统目录、前端路由菜单与按钮级权限标识符（如 sys:user:edit）。</p>
      </div>
    </section>

    <t-dialog
      v-model:visible="drawerVisible"
      :header="editingId ? '编辑菜单 / 权限项' : '新增菜单 / 权限项'"
      width="560px"
      placement="center"
      :close-btn="true"
    >
      <div class="ys-dialog-scroll">
        <t-form label-align="top" class="drawer-form">
        <t-form-item label="上级菜单">
          <t-tree-select
            v-model="form.parentId"
            :data="parentMenuOptions"
            :keys="menuTreeKeys"
            :tree-props="{ expandAll: true }"
            placeholder="选择上级目录或菜单"
          />
        </t-form-item>

        <t-form-item label="节点类型">
          <t-radio-group v-model="form.menuType" variant="default-filled">
            <t-radio-button value="M">目录 (M)</t-radio-button>
            <t-radio-button value="C">菜单 (C)</t-radio-button>
            <t-radio-button value="F">按钮权限 (F)</t-radio-button>
          </t-radio-group>
        </t-form-item>

        <t-form-item label="名称">
          <t-input v-model="form.menuName" placeholder="如 用户管理 / 编辑用户" />
        </t-form-item>

        <div v-if="form.menuType !== 'F'" class="form-row-2">
          <t-form-item label="路由路径 (Path)">
            <t-input v-model="form.path" placeholder="如 /admin/users" />
          </t-form-item>
          <t-form-item label="图标标识 (Icon)">
            <t-input v-model="form.icon" placeholder="如 usergroup" />
          </t-form-item>
        </div>

        <t-form-item v-if="form.menuType === 'C'" label="前端组件路径 (Component)">
          <t-input v-model="form.component" placeholder="如 views/OrgAdminView" />
        </t-form-item>

        <div class="form-row-2">
          <t-form-item label="权限标识 (Perms)">
            <t-input v-model="form.perms" placeholder="如 sys:user:edit" />
          </t-form-item>
          <t-form-item label="排序权重">
            <t-input-number v-model="form.sortOrder" theme="normal" :min="0" :max="999" style="width: 100%" />
          </t-form-item>
        </div>

        <div class="form-row-2">
          <t-form-item label="侧边栏显示">
            <t-switch v-model="form.visible" />
          </t-form-item>
          <t-form-item label="启用状态">
            <t-switch v-model="form.enabled" />
          </t-form-item>
        </div>
        </t-form>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <t-button variant="outline" @click="drawerVisible = false">取消</t-button>
          <t-button theme="primary" :loading="saving" @click="saveMenu">保存</t-button>
        </div>
      </template>
    </t-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { MessagePlugin, type PrimaryTableCol } from 'tdesign-vue-next'
import {
  AddIcon,
  ChevronDownIcon,
  ChevronRightIcon,
  MenuApplicationIcon,
  RefreshIcon,
  SearchIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { MenuTreeVO } from '@/types/api'

interface FlatMenuRow extends MenuTreeVO {
  _level: number
  _hasChildren: boolean
}

const authStore = useAuthStore()

const loading = ref(false)
const menuTree = ref<MenuTreeVO[]>([])
const keyword = ref('')
const expandedIds = ref<Set<number>>(new Set())

const drawerVisible = ref(false)
const editingId = ref<number | null>(null)
const saving = ref(false)
const form = reactive({
  parentId: 0,
  menuType: 'C',
  menuName: '',
  path: '',
  component: '',
  perms: '',
  icon: '',
  sortOrder: 0,
  visible: true,
  enabled: true
})

const menuTreeKeys = { value: 'id', label: 'menuName', children: 'children' }

const columns: PrimaryTableCol<FlatMenuRow>[] = [
  { colKey: 'menuName', title: '菜单 / 权限名称', minWidth: 240, ellipsis: true },
  { colKey: 'menuType', title: '类型', width: 92 },
  { colKey: 'path', title: '路由路径', width: 160, ellipsis: true },
  { colKey: 'perms', title: '权限标识', width: 184, ellipsis: true },
  { colKey: 'sortOrder', title: '排序', width: 72, align: 'right' },
  { colKey: 'status', title: '状态', width: 132 },
  { colKey: 'op', title: '操作', width: 176, fixed: 'right' }
]

function typeMeta(t?: string): { label: string; theme: 'primary' | 'success' | 'warning' | 'default' } {
  if (t === 'M') return { label: '目录 M', theme: 'primary' }
  if (t === 'C') return { label: '菜单 C', theme: 'success' }
  if (t === 'F') return { label: '按钮 F', theme: 'warning' }
  return { label: t || '-', theme: 'default' }
}

function filterTree(nodes: MenuTreeVO[], q: string): MenuTreeVO[] {
  const result: MenuTreeVO[] = []
  for (const node of nodes) {
    const matchedChildren = node.children ? filterTree(node.children, q) : []
    const selfMatch =
      node.menuName.toLowerCase().includes(q) ||
      (node.path || '').toLowerCase().includes(q) ||
      (node.perms || '').toLowerCase().includes(q)
    if (selfMatch || matchedChildren.length > 0) {
      result.push({ ...node, children: matchedChildren })
    }
  }
  return result
}

const flatRows = computed<FlatMenuRow[]>(() => {
  const q = keyword.value.trim().toLowerCase()
  const source = q ? filterTree(menuTree.value, q) : menuTree.value
  const rows: FlatMenuRow[] = []

  const walk = (nodes: MenuTreeVO[], level: number) => {
    for (const node of nodes) {
      const hasChildren = Boolean(node.children && node.children.length > 0)
      rows.push({ ...node, _level: level, _hasChildren: hasChildren })
      if (hasChildren && (q || expandedIds.value.has(node.id))) {
        walk(node.children!, level + 1)
      }
    }
  }
  walk(source, 0)
  return rows
})

function buildParentOptions(nodes: MenuTreeVO[], excludeId: number | null): MenuTreeVO[] {
  return nodes
    .filter((n) => n.id !== excludeId && n.menuType !== 'F')
    .map((n) => ({
      ...n,
      children: n.children ? buildParentOptions(n.children, excludeId) : undefined
    }))
}

const parentMenuOptions = computed<MenuTreeVO[]>(() => [
  { id: 0, parentId: -1, menuName: '顶级目录（根目录）', menuType: 'M' },
  ...buildParentOptions(menuTree.value, editingId.value)
])

function toggleExpand(id: number) {
  const next = new Set(expandedIds.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  expandedIds.value = next
}

function collectExpandableIds(nodes: MenuTreeVO[], out: Set<number>) {
  for (const n of nodes) {
    if (n.children?.length) {
      out.add(n.id)
      collectExpandableIds(n.children, out)
    }
  }
}

function expandAll() {
  const next = new Set<number>()
  collectExpandableIds(menuTree.value, next)
  expandedIds.value = next
}

function collapseAll() {
  expandedIds.value = new Set()
}

async function loadMenus() {
  loading.value = true
  try {
    const { data } = await request.get<ApiResult<MenuTreeVO[]>>('/admin/menus/tree')
    menuTree.value = data.data || []
    expandAll()
  } finally {
    loading.value = false
  }
}

function openMenuDrawer(row?: MenuTreeVO, presetParentId?: number) {
  if (row) {
    editingId.value = row.id
    form.parentId = row.parentId ?? 0
    form.menuType = row.menuType || 'C'
    form.menuName = row.menuName
    form.path = row.path || ''
    form.component = row.component || ''
    form.perms = row.perms || ''
    form.icon = row.icon || ''
    form.sortOrder = row.sortOrder ?? 0
    form.visible = row.visible !== false
    form.enabled = row.enabled !== false
  } else {
    editingId.value = null
    form.parentId = presetParentId ?? 0
    form.menuType = presetParentId ? 'F' : 'C'
    form.menuName = ''
    form.path = ''
    form.component = ''
    form.perms = ''
    form.icon = ''
    form.sortOrder = 0
    form.visible = true
    form.enabled = true
  }
  drawerVisible.value = true
}

async function saveMenu() {
  if (!form.menuName.trim()) {
    MessagePlugin.warning('请填写菜单或权限名称')
    return
  }
  saving.value = true
  try {
    const payload = {
      parentId: form.parentId ?? 0,
      menuType: form.menuType,
      menuName: form.menuName.trim(),
      path: form.menuType === 'F' ? '' : form.path.trim(),
      component: form.menuType === 'C' ? form.component.trim() : '',
      perms: form.perms.trim(),
      icon: form.menuType === 'F' ? '' : form.icon.trim(),
      sortOrder: form.sortOrder,
      visible: form.visible,
      enabled: form.enabled
    }
    if (editingId.value) {
      await request.put(`/admin/menus/${editingId.value}`, payload)
      MessagePlugin.success('菜单配置已更新')
    } else {
      await request.post('/admin/menus', payload)
      MessagePlugin.success('菜单项已创建')
    }
    drawerVisible.value = false
    await loadMenus()
  } finally {
    saving.value = false
  }
}

async function deleteMenu(id: number) {
  await request.delete(`/admin/menus/${id}`)
  MessagePlugin.success('菜单项已删除')
  await loadMenus()
}

onMounted(loadMenus)
</script>

<style scoped>
.filter-bar {
  margin-bottom: 14px;
}

.tree-name-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.expand-toggle {
  width: 20px;
  height: 20px;
  border: none;
  border-radius: 4px;
  background: transparent;
  color: var(--ys-ink-secondary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex-shrink: 0;
}

.expand-toggle:hover {
  background: var(--ys-bg-subtle);
  color: var(--ys-brand);
}

.expand-spacer {
  width: 20px;
  flex-shrink: 0;
}

.menu-name-text.is-dir {
  font-weight: 600;
}

.muted-cell {
  font-size: 12.5px;
  color: var(--ys-ink-muted);
}

.perm-badge {
  display: inline-block;
  font-size: 12px;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  color: var(--ys-ink-primary);
}

.status-pills {
  display: inline-flex;
  align-items: center;
  gap: 4px;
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

@media (max-width: 540px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
