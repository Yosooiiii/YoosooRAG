<template>
  <div v-if="isEmbedMode" class="ys-embed-root">
    <router-view />
  </div>
  <t-layout v-else class="ys-shell">
    <t-aside
      :width="collapsed ? '64px' : '232px'"
      :style="{ width: collapsed ? '64px' : '232px' }"
      class="ys-aside"
    >
      <div class="ys-brand" :class="{ collapsed }" @click="router.push('/dashboard')">
        <BrandLogo :size="30" class="ys-logo-mark" />
        <div v-if="!collapsed" class="ys-brand-text">
          <span class="ys-brand-name">YoosooRAG</span>
          <span class="ys-brand-sub">AI 制度与审批平台</span>
        </div>
      </div>

      <t-menu
        theme="light"
        :value="activePath"
        :collapsed="collapsed"
        class="ys-nav-menu"
        @change="handleMenuChange"
      >
        <t-menu-group title="业务协同">
          <t-menu-item value="/dashboard">
            <template #icon><DashboardIcon /></template>
            工作台
          </t-menu-item>
          <t-menu-item value="/bi-dashboard">
            <template #icon><ChartLineIcon /></template>
            智能 BI 看板
          </t-menu-item>
          <t-menu-item value="/embed-center">
            <template #icon><ForkIcon /></template>
            开放嵌入中心
          </t-menu-item>
          <t-menu-item value="/knowledge">
            <template #icon><BookOpenIcon /></template>
            知识库中心
          </t-menu-item>
          <t-menu-item value="/chat">
            <template #icon><ChatMessageIcon /></template>
            AI 制度问答
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('doc:studio:use')" value="/doc-studio">
            <template #icon><FileEditIcon /></template>
            AI 公文与合规
          </t-menu-item>
          <t-menu-item value="/contracts">
            <template #icon><CatalogIcon /></template>
            合同模板管理
          </t-menu-item>
          <t-menu-item value="/contract-studio">
            <template #icon><FileEditIcon /></template>
            可视化合同画板
          </t-menu-item>
          <t-menu-item value="/component-studio">
            <template #icon><CpuIcon /></template>
            原子组件工坊
          </t-menu-item>
          <t-menu-item value="/approvals">
            <template #icon><TaskCheckedIcon /></template>
            OA 审批中心
          </t-menu-item>
          <t-menu-item value="/oa/form-designer">
            <template #icon><CatalogIcon /></template>
            动态表单设计器
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('oa:process:design')" value="/oa/designer">
            <template #icon><ForkIcon /></template>
            流程画板设计器
          </t-menu-item>
        </t-menu-group>

        <t-menu-group v-if="showSystemGroup" title="系统管理">
          <t-menu-item v-if="authStore.hasPerm('sys:user:list')" value="/admin/org">
            <template #icon><UsergroupIcon /></template>
            用户与部门
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('sys:role:list')" value="/admin/roles">
            <template #icon><UserSafetyIcon /></template>
            角色权限
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('sys:menu:list')" value="/admin/menus">
            <template #icon><MenuApplicationIcon /></template>
            菜单管理
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('sys:dict:list')" value="/admin/dicts">
            <template #icon><CatalogIcon /></template>
            数据字典
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('sys:agent:list')" value="/admin/agents">
            <template #icon><CpuIcon /></template>
            智能体配置
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('sys:config:list')" value="/settings">
            <template #icon><AdjustmentIcon /></template>
            参数与 AI 配置
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('sys:storage:list')" value="/admin/storage">
            <template #icon><HardDiskStorageIcon /></template>
            存储与文件
          </t-menu-item>
        </t-menu-group>

        <t-menu-group v-if="showMonitorGroup" title="系统监控">
          <t-menu-item v-if="authStore.hasPerm('monitor:online:list')" value="/monitor/online">
            <template #icon><UserListIcon /></template>
            在线会话
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('monitor:login:list')" value="/monitor/login-logs">
            <template #icon><LoginIcon /></template>
            登录日志
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('monitor:ai:list')" value="/monitor/ai-logs">
            <template #icon><ChartLineIcon /></template>
            AI 提问审计
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('monitor:server:list')" value="/monitor/server">
            <template #icon><ServerIcon /></template>
            服务运行监控
          </t-menu-item>
          <t-menu-item v-if="authStore.hasPerm('monitor:audit:list')" value="/admin/audit">
            <template #icon><HistoryIcon /></template>
            操作审计日志
          </t-menu-item>
        </t-menu-group>

        <t-menu-group title="个人中心">
          <t-menu-item value="/account">
            <template #icon><UserIcon /></template>
            账号设置
          </t-menu-item>
        </t-menu-group>
      </t-menu>
    </t-aside>

    <t-layout class="ys-main-wrap">
      <t-header class="ys-header">
        <div class="ys-header-left">
          <t-button variant="text" shape="square" @click="collapsed = !collapsed">
            <template #icon>
              <MenuUnfoldIcon v-if="collapsed" />
              <MenuFoldIcon v-else />
            </template>
          </t-button>
          <h1 class="ys-page-title">{{ currentTitle }}</h1>
        </div>

        <div class="ys-header-right">
          <button type="button" class="ys-cmd-trigger" @click="openCommandPalette">
            <SearchIcon size="15px" />
            <span class="ys-cmd-text">搜索 / 快捷指令</span>
            <kbd class="ys-cmd-kbd">Ctrl K</kbd>
          </button>

          <t-badge :count="unreadCount" :max-count="99" size="small">
            <t-button variant="text" shape="square" aria-label="消息通知" @click="openNotifyDrawer">
              <template #icon><NotificationIcon /></template>
            </t-button>
          </t-badge>

          <t-tag variant="light-outline" theme="primary" size="small" class="ys-role-tag">
            {{ roleLabel(authStore.user?.roleCode) }}
          </t-tag>
          <span class="ys-dept-label">{{ authStore.user?.deptName || '总部' }}</span>

          <t-button variant="text" class="ys-user-trigger" @click="router.push('/account')">
            <template #icon><UserIcon /></template>
            <span class="ys-user-name">{{ authStore.user?.nickname || authStore.user?.username }}</span>
          </t-button>

          <t-button variant="text" theme="default" @click="handleLogout">
            <template #icon><LogoutIcon /></template>
            <span class="ys-logout-text">退出</span>
          </t-button>
        </div>
      </t-header>

      <t-content
        class="ys-content"
        :class="{
          'ys-content-flush': route.path === '/chat' || route.path === '/doc-studio' || route.path === '/oa/designer' || route.path === '/oa/form-designer',
          'ys-content-studio': route.path === '/component-studio' || route.path.startsWith('/contract-studio')
        }"
      >
        <router-view />
      </t-content>
    </t-layout>

    <t-drawer
      v-model:visible="notifyDrawerVisible"
      header="站内消息通知"
      size="420px"
      :close-btn="true"
      :footer="false"
    >
      <div class="notify-wrap">
        <div class="notify-bar">
          <t-radio-group v-model="notifyFilter" variant="default-filled" size="small" @change="loadNotifications">
            <t-radio-button value="unread">未读 ({{ unreadCount }})</t-radio-button>
            <t-radio-button value="all">全部通知</t-radio-button>
          </t-radio-group>

          <t-button
            size="small"
            variant="text"
            theme="primary"
            :disabled="unreadCount === 0"
            :loading="markingAll"
            @click="markAllNotificationsRead"
          >
            <template #icon><CheckDoubleIcon /></template>
            全部已读
          </t-button>
        </div>

        <t-skeleton v-if="loadingNotify" animation="flashed" :row-col="[{ height: '56px' }, { height: '56px' }, { height: '56px' }]" />

        <div v-else-if="notifications.length > 0" class="notify-list">
          <button
            v-for="item in notifications"
            :key="item.id"
            type="button"
            class="notify-item"
            :class="{ unread: !item.isRead }"
            @click="handleNotificationClick(item)"
          >
            <div class="notify-item-top">
              <span class="notify-title">
                <i v-if="!item.isRead" class="notify-dot" />
                {{ item.title }}
              </span>
              <span class="mono notify-time">{{ formatDateTime(item.createdAt) }}</span>
            </div>
            <p class="notify-desc">{{ item.content }}</p>
            <div class="notify-item-foot">
              <t-tag size="small" variant="light" :theme="item.type?.includes('RISK') ? 'danger' : 'primary'">
                {{ item.bizType || item.type || '系统消息' }}
              </t-tag>
              <span v-if="!item.isRead" class="notify-read-link" @click.stop="markSingleRead(item)">标为已读</span>
            </div>
          </button>
        </div>

        <div v-else class="ys-empty">
          <div class="ys-empty-icon"><NotificationIcon size="20px" /></div>
          <p class="ys-empty-title">{{ notifyFilter === 'unread' ? '暂无未读通知' : '暂无消息记录' }}</p>
          <p class="ys-empty-desc">审批流转提醒、AI 高风险拦截预警和系统协同事件将自动推送至此处。</p>
        </div>
      </div>
    </t-drawer>

    <t-dialog
      v-model:visible="cmdVisible"
      :header="false"
      :footer="false"
      width="540px"
      placement="top"
      top="12vh"
      class="ys-cmd-dialog"
    >
      <div class="cmd-panel">
        <div class="cmd-input-row">
          <SearchIcon size="18px" class="cmd-search-icon" />
          <input
            ref="cmdInputRef"
            v-model="cmdQuery"
            type="text"
            class="cmd-input"
            placeholder="输入页面名称或快捷操作（如：公文、审批、上传、审计）..."
            @keydown.down.prevent="moveCmdSelection(1)"
            @keydown.up.prevent="moveCmdSelection(-1)"
            @keydown.enter.prevent="runSelectedCommand"
            @keydown.esc.prevent="cmdVisible = false"
          />
          <kbd class="ys-cmd-kbd">ESC</kbd>
        </div>

        <div class="cmd-list">
          <div v-if="filteredCommands.length === 0" class="cmd-empty">未匹配到对应功能或快捷指令</div>
          <button
            v-for="(cmd, idx) in filteredCommands"
            :key="cmd.id"
            type="button"
            class="cmd-item"
            :class="{ active: idx === cmdActiveIndex }"
            @mouseenter="cmdActiveIndex = idx"
            @click="executeCommand(cmd)"
          >
            <div class="cmd-item-left">
              <span class="cmd-group-tag">{{ cmd.group }}</span>
              <span class="cmd-label">{{ cmd.label }}</span>
            </div>
            <span class="cmd-hint">{{ cmd.desc }}</span>
          </button>
        </div>
      </div>
    </t-dialog>

    <t-dialog
      v-model:visible="profileDrawerVisible"
      header="个人资料与安全"
      width="520px"
      placement="center"
      :close-btn="true"
      :footer="false"
    >
      <div class="ys-dialog-scroll">
        <t-tabs v-model="profileTab">
        <t-tab-panel value="profile" label="基本资料">
          <t-form class="ys-drawer-form" label-align="top" @submit="saveProfile">
            <t-form-item label="登录账号">
              <t-input :model-value="authStore.user?.username" disabled />
            </t-form-item>
            <t-form-item label="所属部门与角色">
              <t-input
                :model-value="`${authStore.user?.deptName || '-'} · ${roleLabel(authStore.user?.roleCode)}`"
                disabled
              />
            </t-form-item>
            <t-form-item label="姓名 / 昵称">
              <t-input v-model="profileForm.nickname" placeholder="请输入姓名或昵称" />
            </t-form-item>
            <t-form-item label="企业邮箱">
              <t-input v-model="profileForm.email" placeholder="name@company.cn" />
            </t-form-item>
            <t-form-item label="联系电话">
              <t-input v-model="profileForm.phone" placeholder="请输入手机号" />
            </t-form-item>
            <t-form-item>
              <t-button theme="primary" type="submit" :loading="savingProfile" block>保存资料</t-button>
            </t-form-item>
          </t-form>
        </t-tab-panel>

        <t-tab-panel value="password" label="修改密码">
          <t-form class="ys-drawer-form" label-align="top" @submit="savePassword">
            <t-form-item label="原密码">
              <t-input v-model="pwdForm.oldPassword" type="password" placeholder="请输入当前密码" />
            </t-form-item>
            <t-form-item label="新密码">
              <t-input v-model="pwdForm.newPassword" type="password" placeholder="6~64 位字符" />
            </t-form-item>
            <t-form-item label="确认新密码">
              <t-input v-model="pwdForm.confirmPassword" type="password" placeholder="再次输入新密码" />
            </t-form-item>
            <t-form-item>
              <t-button theme="primary" type="submit" :loading="savingPwd" block>更新登录密码</t-button>
            </t-form-item>
          </t-form>
        </t-tab-panel>
        </t-tabs>
      </div>
    </t-dialog>
  </t-layout>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import BrandLogo from '@/components/BrandLogo.vue'
import { useRoute, useRouter } from 'vue-router'
import { MessagePlugin, type MenuValue } from 'tdesign-vue-next'
import {
  AdjustmentIcon,
  BookOpenIcon,
  CatalogIcon,
  ChatMessageIcon,
  CheckDoubleIcon,
  CpuIcon,
  DashboardIcon,
  FileEditIcon,
  ForkIcon,
  HardDiskStorageIcon,
  HistoryIcon,
  UserListIcon,
  LoginIcon,
  ChartLineIcon,
  ServerIcon,
  LogoutIcon,
  MenuApplicationIcon,
  MenuFoldIcon,
  MenuUnfoldIcon,
  NotificationIcon,
  SearchIcon,
  TaskCheckedIcon,
  UserIcon,
  UserSafetyIcon,
  UsergroupIcon
} from 'tdesign-icons-vue-next'
import request, { type ApiResult } from '@/api/request'
import { useAuthStore } from '@/stores/auth'
import type { SysNotification, UserVO } from '@/types/api'
import { formatDateTime, roleLabel } from '@/utils/format'

interface CommandItem {
  id: string
  group: string
  label: string
  desc: string
  keywords: string
  perm?: string
  action: () => void
}

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const isEmbedMode = computed(() => route.query.embed === '1' || route.query.embed === 'true')

const collapsed = ref(window.innerWidth < 1024)
const profileDrawerVisible = ref(false)
const profileTab = ref('profile')
const savingProfile = ref(false)
const savingPwd = ref(false)

const notifyDrawerVisible = ref(false)
const notifyFilter = ref<'unread' | 'all'>('unread')
const loadingNotify = ref(false)
const markingAll = ref(false)
const unreadCount = ref(0)
const notifications = ref<SysNotification[]>([])
let unreadTimer: number | null = null

const cmdVisible = ref(false)
const cmdQuery = ref('')
const cmdActiveIndex = ref(0)
const cmdInputRef = ref<HTMLInputElement | null>(null)

const profileForm = reactive({ nickname: '', email: '', phone: '' })
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })

const activePath = computed(() => route.path)
const currentTitle = computed(() => String(route.meta.title || '工作台'))

const showSystemGroup = computed(() =>
  [
    'sys:user:list',
    'sys:role:list',
    'sys:menu:list',
    'sys:dict:list',
    'sys:agent:list',
    'sys:config:list',
    'sys:storage:list'
  ].some((p) => authStore.hasPerm(p))
)

const showMonitorGroup = computed(() =>
  [
    'monitor:online:list',
    'monitor:login:list',
    'monitor:ai:list',
    'monitor:server:list',
    'monitor:audit:list'
  ].some((p) => authStore.hasPerm(p))
)

const allCommands: CommandItem[] = [
  { id: 'act-contract', group: '快捷操作', label: '新建空白合同模板', desc: '进入可视化合同画板，从零空白画布拖拽搭建', keywords: 'xinjian hetong kongbai contract studio new', action: () => router.push('/contract-studio?new=1') },
  { id: 'act-comp', group: '快捷操作', label: '新建空白原子组件', desc: '进入原子组件工坊，用底层原子设计可复用组件', keywords: 'xinjian zujian yuanzi component studio new', action: () => router.push('/component-studio') },
  { id: 'act-doc', group: '快捷操作', label: '新建公文 / AI 起草', desc: '进入 AI 公文工作台创建新稿件', keywords: 'xinjian gongwen qicao draft doc studio', perm: 'doc:studio:use', action: () => router.push('/doc-studio?new=1') },
  { id: 'act-oa', group: '快捷操作', label: '发起 OA 审批', desc: '报销、请假、采购或合同用印审批', keywords: 'faqi shenpi approval expense leave purchase contract', action: () => router.push('/approvals?new=1') },
  { id: 'act-upload', group: '快捷操作', label: '上传制度文档', desc: '上传 PDF/Word/Markdown 并切片入库', keywords: 'shangchuan zhidu upload knowledge kb', perm: 'rag:doc:add', action: () => router.push('/knowledge?upload=1') },
  { id: 'nav-dash', group: '页面跳转', label: '工作台', desc: '全局经营指标与高风险拦截总览', keywords: 'gongzuotai dashboard', action: () => router.push('/dashboard') },
  { id: 'nav-bi', group: '页面跳转', label: '智能 BI 看板', desc: '帆软浅蓝风格经营驾驶舱与 AI 智能问数 (Text-to-SQL)', keywords: 'bi kanban shuju baobiao finebi echarts ai sql dashboard', action: () => router.push('/bi-dashboard') },
  { id: 'nav-embed', group: '页面跳转', label: '开放嵌入中心', desc: '查看可独立抽取与 iframe 免登嵌入其他系统的全部业务模块', keywords: 'qianru embed iframe sdk module kaifang', action: () => router.push('/embed-center') },
  { id: 'nav-kb', group: '页面跳转', label: '知识库中心', desc: '制度文档管理、在线建稿、Chunk Studio 与调试实验室', keywords: 'zhishiku knowledge rag chunk debug', action: () => router.push('/knowledge') },
  { id: 'nav-chat', group: '页面跳转', label: 'AI 制度问答', desc: 'ACL 权限隔离多轮对话与 Prompt 模板库', keywords: 'wenda chat rag prompt', action: () => router.push('/chat') },
  { id: 'nav-doc', group: '页面跳转', label: 'AI 公文与合规', desc: 'AI 起草通知制度、法务合规审查与一键入库', keywords: 'gongwen hegui doc studio review', perm: 'doc:studio:use', action: () => router.push('/doc-studio') },
  { id: 'nav-contracts', group: '页面跳转', label: '合同模板管理', desc: '统一管理合同范本、复制业务引用地址与 iframe 嵌入码', keywords: 'hetong guanli contract manage template jimu', action: () => router.push('/contracts') },
  { id: 'nav-contract-studio', group: '页面跳转', label: '可视化合同画板', desc: '拖拽搭建 A4 合同模板、SQL/API 联动与公式计算', keywords: 'hetong huaban contract studio editor', action: () => router.push('/contract-studio') },
  { id: 'nav-comp-studio', group: '页面跳转', label: '原子组件工坊', desc: '使用底层原子自由拼装并管理企业级可复用合同组件', keywords: 'yuanzi zujian gongfang component studio', action: () => router.push('/component-studio') },
  { id: 'nav-oa', group: '页面跳转', label: 'OA 审批中心', desc: '待办批量办理、流转时间轴与流程定义', keywords: 'shenpi oa flowable task', action: () => router.push('/approvals') },
  { id: 'nav-form-designer', group: '页面跳转', label: '动态表单设计器', desc: '可视化低代码设计 OA 审批自定义表单', keywords: 'dongtai biaodan form designer lowcode', action: () => router.push('/oa/form-designer') },
  { id: 'nav-designer', group: '页面跳转', label: '流程画板设计器', desc: '可视化编排 BPMN 2.0 审批流并一键部署至 Flowable', keywords: 'liucheng huaban shejiqi workflow designer bpmn flowable canvas', perm: 'oa:process:design', action: () => router.push('/oa/designer') },
  { id: 'nav-org', group: '系统管理', label: '用户与部门', desc: '企业组织树、部门架构与成员管理', keywords: 'zuzhi yonghu bumen org user dept tree', perm: 'sys:user:list', action: () => router.push('/admin/org') },
  { id: 'nav-roles', group: '系统管理', label: '角色权限', desc: 'RBAC 角色维护、数据范围与菜单授权', keywords: 'juese quanxian role rbac menu permission', perm: 'sys:role:list', action: () => router.push('/admin/roles') },
  { id: 'nav-menus', group: '系统管理', label: '菜单管理', desc: '目录、路由菜单与按钮权限标识树', keywords: 'caidan quanxian menu tree button perms', perm: 'sys:menu:list', action: () => router.push('/admin/menus') },
  { id: 'nav-dicts', group: '系统管理', label: '数据字典', desc: '全局业务字典类型与标签样式维护', keywords: 'zidian shuju dict type data tag', perm: 'sys:dict:list', action: () => router.push('/admin/dicts') },
  { id: 'nav-agents', group: '系统管理', label: '智能体配置', desc: '自定义企业 AI 智能体、模型参数、RAG 溯源与开场白', keywords: 'zhinengti agent ai copilot prompt rag model', perm: 'sys:agent:list', action: () => router.push('/admin/agents') },
  { id: 'nav-set', group: '系统管理', label: '参数与 AI 配置', desc: '安全、存储、RAG 参数、模型提示词与合规阈值', keywords: 'peizhi settings config security rag ai policy', perm: 'sys:config:list', action: () => router.push('/settings') },
  { id: 'nav-storage', group: '系统管理', label: '存储与文件', desc: '本地/MinIO/OSS/COS 存储引擎与文件台账', keywords: 'cunchu wenjian storage minio oss cos file upload', perm: 'sys:storage:list', action: () => router.push('/admin/storage') },
  { id: 'nav-online', group: '系统监控', label: '在线会话', desc: '在线用户与强制下线', keywords: 'zaixian huihua online session kick', perm: 'monitor:online:list', action: () => router.push('/monitor/online') },
  { id: 'nav-login-logs', group: '系统监控', label: '登录日志', desc: '登录成败、来源 IP 与趋势', keywords: 'denglu rizhi login log', perm: 'monitor:login:list', action: () => router.push('/monitor/login-logs') },
  { id: 'nav-ai-logs', group: '系统监控', label: 'AI 提问审计', desc: 'AI 提问、Token、ACL 拦截与反馈', keywords: 'ai tiwen shenji token acl audit', perm: 'monitor:ai:list', action: () => router.push('/monitor/ai-logs') },
  { id: 'nav-server', group: '系统监控', label: '服务运行监控', desc: 'JVM、CPU、连接池与缓存实时指标', keywords: 'fuwu yunxing jiankong server jvm cpu hikari cache', perm: 'monitor:server:list', action: () => router.push('/monitor/server') },
  { id: 'nav-audit', group: '系统监控', label: '操作审计日志', desc: '全链路 TraceId 审计与请求参数溯源', keywords: 'shenji rizhi audit log traceId monitor', perm: 'monitor:audit:list', action: () => router.push('/admin/audit') },
  { id: 'nav-account', group: '个人中心', label: '账号设置', desc: '维护个人基本资料与修改登录密码', keywords: 'zhanghao geren mima account profile password settings', action: () => router.push('/account') }
]

const filteredCommands = computed(() => {
  const allowed = allCommands.filter((c) => !c.perm || authStore.hasPerm(c.perm))
  const q = cmdQuery.value.trim().toLowerCase()
  if (!q) return allowed
  return allowed.filter(
    (c) =>
      c.label.toLowerCase().includes(q) ||
      c.desc.toLowerCase().includes(q) ||
      c.keywords.toLowerCase().includes(q)
  )
})

watch(cmdQuery, () => {
  cmdActiveIndex.value = 0
})

function handleResize() {
  collapsed.value = window.innerWidth < 1024
}

function handleGlobalKeydown(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
    e.preventDefault()
    if (cmdVisible.value) {
      cmdVisible.value = false
    } else {
      openCommandPalette()
    }
  }
}

function openCommandPalette() {
  cmdQuery.value = ''
  cmdActiveIndex.value = 0
  cmdVisible.value = true
  nextTick(() => {
    cmdInputRef.value?.focus()
  })
}

function moveCmdSelection(delta: number) {
  const len = filteredCommands.value.length
  if (!len) return
  cmdActiveIndex.value = (cmdActiveIndex.value + delta + len) % len
}

function runSelectedCommand() {
  const item = filteredCommands.value[cmdActiveIndex.value]
  if (item) executeCommand(item)
}

function executeCommand(item: CommandItem) {
  cmdVisible.value = false
  item.action()
}

function handleMenuChange(val: MenuValue) {
  const path = String(val)
  if (path && path !== route.path) {
    router.push(path)
  }
}

async function fetchUnreadCount() {
  try {
    const { data } = await request.get<ApiResult<{ count: number }>>('/notifications/unread-count')
    unreadCount.value = Number(data.data?.count ?? 0)
  } catch {
    // ignore transient poll errors
  }
}

async function loadNotifications() {
  loadingNotify.value = true
  try {
    const { data } = await request.get<ApiResult<SysNotification[]>>('/notifications', {
      params: { unreadOnly: notifyFilter.value === 'unread' }
    })
    notifications.value = data.data || []
  } finally {
    loadingNotify.value = false
  }
}

async function openNotifyDrawer() {
  notifyDrawerVisible.value = true
  await Promise.all([fetchUnreadCount(), loadNotifications()])
}

async function markSingleRead(item: SysNotification) {
  if (item.isRead) return
  await request.post(`/notifications/${item.id}/read`)
  item.isRead = true
  unreadCount.value = Math.max(0, unreadCount.value - 1)
  if (notifyFilter.value === 'unread') {
    notifications.value = notifications.value.filter((n) => n.id !== item.id)
  }
}

async function markAllNotificationsRead() {
  markingAll.value = true
  try {
    await request.post('/notifications/read-all')
    unreadCount.value = 0
    notifications.value.forEach((n) => (n.isRead = true))
    if (notifyFilter.value === 'unread') {
      notifications.value = []
    }
    MessagePlugin.success('已全部标为已读')
  } finally {
    markingAll.value = false
  }
}

async function handleNotificationClick(item: SysNotification) {
  if (!item.isRead) {
    await markSingleRead(item)
  }
  notifyDrawerVisible.value = false
  const biz = (item.bizType || item.type || '').toUpperCase()
  if (biz.includes('APPROVAL') || biz.includes('OA') || biz.includes('EXPENSE') || biz.includes('LEAVE') || biz.includes('PURCHASE') || biz.includes('CONTRACT')) {
    router.push(item.bizId ? `/approvals?orderId=${item.bizId}` : '/approvals')
  } else if (biz.includes('DOC')) {
    router.push('/doc-studio')
  } else if (biz.includes('KB') || biz.includes('RAG')) {
    router.push('/knowledge')
  }
}

async function openProfileDrawer() {
  profileDrawerVisible.value = true
  try {
    const { data } = await request.get<ApiResult<UserVO>>('/auth/me')
    profileForm.nickname = data.data.nickname || ''
    profileForm.email = data.data.email || ''
    profileForm.phone = data.data.phone || ''
  } catch {
    profileForm.nickname = authStore.user?.nickname || ''
    profileForm.email = authStore.user?.email || ''
    profileForm.phone = authStore.user?.phone || ''
  }
}

async function saveProfile() {
  if (!profileForm.nickname.trim()) {
    MessagePlugin.warning('昵称不能为空')
    return
  }
  savingProfile.value = true
  try {
    const { data } = await request.put<ApiResult<UserVO>>('/auth/profile', {
      nickname: profileForm.nickname.trim(),
      email: profileForm.email.trim(),
      phone: profileForm.phone.trim()
    })
    authStore.updateLocalProfile({
      nickname: data.data.nickname,
      email: data.data.email,
      phone: data.data.phone
    })
    MessagePlugin.success('个人资料已更新')
  } finally {
    savingProfile.value = false
  }
}

async function savePassword() {
  if (!pwdForm.oldPassword || pwdForm.newPassword.length < 6) {
    MessagePlugin.warning('请输入原密码及至少 6 位新密码')
    return
  }
  if (pwdForm.newPassword !== pwdForm.confirmPassword) {
    MessagePlugin.warning('两次输入的新密码不一致')
    return
  }
  savingPwd.value = true
  try {
    await request.put('/auth/password', {
      oldPassword: pwdForm.oldPassword,
      newPassword: pwdForm.newPassword
    })
    MessagePlugin.success('密码修改成功')
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
    profileDrawerVisible.value = false
  } finally {
    savingPwd.value = false
  }
}

async function handleLogout() {
  await authStore.logout()
  router.push('/login')
}

onMounted(() => {
  handleResize()
  window.addEventListener('resize', handleResize)
  window.addEventListener('keydown', handleGlobalKeydown)
  authStore.refreshMenus().catch(() => {})
  fetchUnreadCount()
  unreadTimer = window.setInterval(fetchUnreadCount, 30000)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  window.removeEventListener('keydown', handleGlobalKeydown)
  if (unreadTimer !== null) {
    window.clearInterval(unreadTimer)
    unreadTimer = null
  }
})
</script>

<style scoped>
.ys-embed-root {
  width: 100vw;
  height: 100vh;
  overflow: auto;
  background: #f5f7fa;
  display: flex;
  flex-direction: column;
}

.ys-shell {
  display: flex;
  width: 100vw;
  height: 100vh;
  overflow: hidden;
  background: var(--ys-bg-canvas);
}

.ys-aside {
  flex: 0 0 auto;
  flex-shrink: 0 !important;
  min-width: 64px;
  background: var(--ys-bg-rail);
  border-right: 1px solid var(--ys-border);
  display: flex;
  flex-direction: column;
  transition: width var(--ys-transition);
  overflow: hidden;
}

.ys-brand {
  height: 56px;
  padding: 0 18px;
  display: flex;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid var(--ys-border);
  cursor: pointer;
  flex-shrink: 0;
}

.ys-brand.collapsed {
  justify-content: center;
  padding: 0;
}

.ys-logo-mark {
  flex-shrink: 0;
}

.ys-brand-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.ys-brand-name {
  font-size: 15px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ys-ink-primary);
  line-height: 1.2;
}

.ys-brand-sub {
  font-size: 11px;
  color: var(--ys-ink-muted);
  line-height: 1.3;
}

.ys-nav-menu {
  flex: 1;
  width: 100% !important;
  overflow-y: auto;
  padding-top: 8px;
}

.ys-main-wrap {
  flex: 1 1 0%;
  min-width: 0 !important;
  width: 0;
  height: 100vh;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.ys-header {
  height: 56px;
  background: var(--ys-bg-surface);
  border-bottom: 1px solid var(--ys-border);
  padding: 0 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-shrink: 0;
}

.ys-header-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex-shrink: 0;
}

.ys-page-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  letter-spacing: -0.01em;
  white-space: nowrap;
}

.ys-header-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.ys-cmd-trigger {
  height: 32px;
  padding: 0 10px;
  border-radius: var(--ys-radius-control);
  border: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  color: var(--ys-ink-secondary);
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  cursor: pointer;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.ys-cmd-trigger:hover {
  border-color: var(--ys-border-strong);
  background: #ffffff;
  color: var(--ys-ink-primary);
}

.ys-cmd-kbd {
  font-family: ui-monospace, 'SFMono-Regular', Consolas, monospace;
  font-size: 11px;
  padding: 1px 5px;
  border-radius: 4px;
  border: 1px solid var(--ys-border-strong);
  background: #ffffff;
  color: var(--ys-ink-muted);
}

.ys-dept-label {
  font-size: 13px;
  color: var(--ys-ink-secondary);
  white-space: nowrap;
  max-width: 150px;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ys-user-trigger {
  font-weight: 500;
}

.ys-content {
  flex: 1;
  min-width: 0;
  overflow-y: auto;
  overflow-x: hidden;
  padding: 20px;
}

.ys-content-flush {
  padding: 16px;
  overflow: hidden;
}

.ys-content-studio {
  padding: 0;
  overflow: hidden;
  height: calc(100vh - 56px);
  display: flex;
  flex-direction: column;
}

.ys-drawer-form {
  padding-top: 16px;
}

.notify-wrap {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.notify-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.notify-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.notify-item {
  width: 100%;
  text-align: left;
  border: 1px solid var(--ys-border);
  border-radius: 8px;
  background: var(--ys-bg-surface);
  padding: 12px 14px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.notify-item:hover {
  border-color: var(--ys-brand);
  background: var(--ys-bg-subtle);
}

.notify-item.unread {
  background: var(--ys-brand-soft);
  border-color: #c6dcff;
}

.notify-item-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.notify-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.notify-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--ys-brand);
  flex-shrink: 0;
}

.notify-time {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
  flex-shrink: 0;
}

.notify-desc {
  margin: 0;
  font-size: 12.5px;
  color: var(--ys-ink-secondary);
  line-height: 1.55;
}

.notify-item-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.notify-read-link {
  font-size: 12px;
  color: var(--ys-brand);
}

.cmd-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.cmd-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  border: 1px solid var(--ys-border-strong);
  border-radius: 8px;
  background: var(--ys-bg-subtle);
}

.cmd-search-icon {
  color: var(--ys-ink-muted);
  flex-shrink: 0;
}

.cmd-input {
  flex: 1;
  border: none;
  outline: none;
  background: transparent;
  font-size: 14px;
  color: var(--ys-ink-primary);
}

.cmd-list {
  max-height: 360px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.cmd-item {
  width: 100%;
  border: none;
  background: transparent;
  border-radius: 6px;
  padding: 9px 10px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  cursor: pointer;
  text-align: left;
}

.cmd-item.active {
  background: var(--ys-brand-soft);
}

.cmd-item-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.cmd-group-tag {
  font-size: 11px;
  color: var(--ys-ink-muted);
  background: var(--ys-bg-subtle);
  border: 1px solid var(--ys-border);
  border-radius: 4px;
  padding: 1px 6px;
  flex-shrink: 0;
}

.cmd-label {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ys-ink-primary);
  white-space: nowrap;
}

.cmd-hint {
  font-size: 12px;
  color: var(--ys-ink-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cmd-empty {
  padding: 24px;
  text-align: center;
  font-size: 13px;
  color: var(--ys-ink-muted);
}

@media (max-width: 1080px) {
  .ys-dept-label {
    display: none;
  }
}

@media (max-width: 960px) {
  .ys-content-flush {
    overflow-y: auto;
  }
}

@media (max-width: 900px) {
  .ys-header {
    padding: 0 12px;
  }
  .ys-cmd-text,
  .ys-cmd-kbd,
  .ys-role-tag,
  .ys-logout-text {
    display: none;
  }
  .ys-cmd-trigger {
    padding: 0 8px;
  }
  .ys-content {
    padding: 12px;
  }
}
</style>
