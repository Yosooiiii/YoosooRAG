<template>
  <div class="login-shell">
    <section class="login-aside">
      <div class="aside-brand">
        <svg width="32" height="32" viewBox="0 0 28 28" fill="none" aria-hidden="true">
          <rect width="28" height="28" rx="7" fill="#0052d9" />
          <path d="M7.5 9.5H15.5L11.5 14.5H19.5L13 20.5" stroke="#ffffff" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" />
          <circle cx="20" cy="9.5" r="2" fill="#9cc2ff" />
        </svg>
        <span class="aside-brand-name">YoosooRAG</span>
      </div>

      <div class="aside-body">
        <h1 class="aside-headline">企业制度检索与 AI 合规审批工作台</h1>
        <p class="aside-lead">
          将部门级权限隔离的知识库检索（ACL RAG）与 Flowable 7 审批引擎深度融合，让制度问答可溯源、异常单据可前置预警。
        </p>

        <dl class="capability-list">
          <div class="capability-item">
            <dt>ACL 权限隔离检索</dt>
            <dd>按全员、部门与密级过滤知识切片，流式返回 Markdown 答案与原文证据引用。</dd>
          </div>
          <div class="capability-item">
            <dt>对话式草稿生成</dt>
            <dd>自然语言描述报销、请假或采购需求，自动结构化为合规审批单据并一键发起。</dd>
          </div>
          <div class="capability-item">
            <dt>Flowable AI 预审</dt>
            <dd>流程流转前自动比对企业差旅、考勤与采购条款，输出风险等级、命中的制度与处置建议。</dd>
          </div>
        </dl>
      </div>

      <footer class="aside-foot">
        <span>Spring Boot 3 · Flowable 7 · Vue 3 · TDesign</span>
      </footer>
    </section>

    <section class="login-main">
      <div class="login-panel">
        <div class="panel-head">
          <h2>登录工作台</h2>
          <p>使用企业账号或下方预设角色快速体验权限隔离与多级审批</p>
        </div>

        <t-form :data="form" label-align="top" @submit="handleLogin">
          <t-form-item label="账号">
            <t-input v-model="form.username" size="large" placeholder="请输入用户名" clearable>
              <template #prefix-icon><UserIcon /></template>
            </t-input>
          </t-form-item>

          <t-form-item label="密码">
            <t-input
              v-model="form.password"
              type="password"
              size="large"
              placeholder="请输入登录密码"
              @enter="handleLogin"
            >
              <template #prefix-icon><LockOnIcon /></template>
            </t-input>
          </t-form-item>

          <t-form-item class="submit-row">
            <t-button theme="primary" type="submit" size="large" :loading="loading" block>
              登录进入工作台
            </t-button>
          </t-form-item>
        </t-form>

        <div class="demo-section">
          <div class="demo-head">
            <span>演示账号一键填充</span>
            <span class="mono demo-pwd">密码均为 123456</span>
          </div>
          <div class="demo-grid">
            <button
              v-for="acc in demoAccounts"
              :key="acc.username"
              type="button"
              class="demo-pill"
              :class="{ active: form.username === acc.username }"
              @click="fillDemo(acc.username)"
            >
              <span class="demo-name">{{ acc.label }}</span>
              <span class="mono demo-user">{{ acc.username }}</span>
            </button>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { MessagePlugin } from 'tdesign-vue-next'
import { LockOnIcon, UserIcon } from 'tdesign-icons-vue-next'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const authStore = useAuthStore()

const loading = ref(false)
const form = reactive({
  username: 'employee',
  password: '123456'
})

const demoAccounts = [
  { username: 'employee', label: '研发员工 · 王工' },
  { username: 'manager', label: '部门经理 · 张经理' },
  { username: 'finance', label: '财务复核 · 李会计' },
  { username: 'admin', label: '系统管理员' }
]

function fillDemo(username: string) {
  form.username = username
  form.password = '123456'
}

async function handleLogin() {
  if (!form.username.trim() || !form.password) {
    MessagePlugin.warning('请输入账号和密码')
    return
  }
  loading.value = true
  try {
    await authStore.login(form.username.trim(), form.password)
    MessagePlugin.success(`欢迎回来，${authStore.user?.nickname || authStore.user?.username}`)
    router.push('/dashboard')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-shell {
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(380px, 1.05fr) 1fr;
  background: var(--ys-bg-canvas);
}

.login-aside {
  background: var(--ys-bg-surface);
  border-right: 1px solid var(--ys-border);
  padding: 40px 56px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.aside-brand {
  display: flex;
  align-items: center;
  gap: 10px;
}

.aside-brand-name {
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ys-ink-primary);
}

.aside-body {
  max-width: 480px;
}

.aside-headline {
  margin: 0 0 14px;
  font-size: 28px;
  line-height: 1.28;
  font-weight: 700;
  letter-spacing: -0.025em;
  color: var(--ys-ink-primary);
}

.aside-lead {
  margin: 0 0 32px;
  font-size: 14px;
  line-height: 1.7;
  color: var(--ys-ink-secondary);
}

.capability-list {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 18px;
  border-top: 1px solid var(--ys-border);
  padding-top: 24px;
}

.capability-item dt {
  font-size: 14px;
  font-weight: 600;
  color: var(--ys-ink-primary);
  margin-bottom: 4px;
}

.capability-item dd {
  margin: 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--ys-ink-secondary);
}

.aside-foot {
  font-size: 12px;
  color: var(--ys-ink-muted);
}

.login-main {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 24px;
}

.login-panel {
  width: 100%;
  max-width: 420px;
  background: var(--ys-bg-surface);
  border: 1px solid var(--ys-border);
  border-radius: 12px;
  padding: 32px;
}

.panel-head h2 {
  margin: 0 0 6px;
  font-size: 20px;
  font-weight: 600;
  letter-spacing: -0.015em;
  color: var(--ys-ink-primary);
}

.panel-head p {
  margin: 0 0 24px;
  font-size: 13px;
  color: var(--ys-ink-muted);
}

.submit-row {
  margin-top: 20px;
}

.demo-section {
  margin-top: 24px;
  padding-top: 18px;
  border-top: 1px solid var(--ys-border);
}

.demo-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  color: var(--ys-ink-muted);
  margin-bottom: 10px;
}

.demo-pwd {
  color: var(--ys-ink-secondary);
}

.demo-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.demo-pill {
  border: 1px solid var(--ys-border);
  background: var(--ys-bg-subtle);
  border-radius: 8px;
  padding: 8px 10px;
  text-align: left;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 2px;
  transition: border-color var(--ys-transition), background-color var(--ys-transition);
}

.demo-pill:hover {
  border-color: var(--ys-border-strong);
  background: #ffffff;
}

.demo-pill.active {
  border-color: var(--ys-brand);
  background: var(--ys-brand-soft);
}

.demo-name {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ys-ink-primary);
}

.demo-user {
  font-size: 11.5px;
  color: var(--ys-ink-muted);
}

@media (max-width: 900px) {
  .login-shell {
    grid-template-columns: 1fr;
  }
  .login-aside {
    display: none;
  }
}
</style>
