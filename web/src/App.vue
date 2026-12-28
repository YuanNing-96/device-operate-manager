<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'

import ApprovalPanel from './components/ApprovalPanel.vue'
import AccountPanel from './components/AccountPanel.vue'
import CapabilitiesPanel from './components/CapabilitiesPanel.vue'
import CapabilityLimitsPanel from './components/CapabilityLimitsPanel.vue'
import DevicesPanel from './components/DevicesPanel.vue'
import GrantsPanel from './components/GrantsPanel.vue'
import LoginView from './components/LoginView.vue'
import ResourcesPanel from './components/ResourcesPanel.vue'
import TokensPanel from './components/TokensPanel.vue'
import UpdatesPanel from './components/UpdatesPanel.vue'
import { api, clearToken, configureTimeZones, getToken, type User } from './api'
import { realtime, type RealtimeEvent } from './realtime'

type AuthMode = 'loading' | 'setup' | 'login' | 'authenticated'
type TabId =
  | 'approval'
  | 'devices'
  | 'capabilities'
  | 'grants'
  | 'limits'
  | 'resources'
  | 'tokens'
  | 'update'
  | 'account'

const authMode = ref<AuthMode>('loading')
const user = ref<User | null>(null)
const tab = ref<TabId>('approval')
const pendingCount = ref(0)
const bootError = ref('')

const tabs: Array<{ id: TabId; label: string; group: string }> = [
  { id: 'approval', label: '审批', group: '工作台' },
  { id: 'devices', label: '设备', group: '管理' },
  { id: 'capabilities', label: '能力', group: '管理' },
  { id: 'grants', label: '授权', group: '管理' },
  { id: 'limits', label: '能力限制', group: '管理' },
  { id: 'resources', label: '受管资源', group: '管理' },
  { id: 'update', label: '更新', group: '管理' },
  { id: 'tokens', label: 'DSH 令牌', group: '系统' },
  { id: 'account', label: '账号安全', group: '系统' },
]

const requestedTab = new URLSearchParams(window.location.search).get('tab')
if (requestedTab && tabs.some((item) => item.id === requestedTab)) {
  tab.value = requestedTab as TabId
}

async function checkAuth() {
  try {
    const status = await api.authStatus()
    configureTimeZones(status.serverTimeZone)
    if (status.setupRequired) {
      authMode.value = 'setup'
      return
    }
    if (!getToken()) {
      authMode.value = 'login'
      return
    }
    try {
      user.value = await api.me()
      authMode.value = 'authenticated'
      realtime.start()
    } catch {
      clearToken()
      authMode.value = 'login'
    }
  } catch (error) {
    bootError.value = `无法连接管控服务：${error instanceof Error ? error.message : String(error)}`
    authMode.value = 'login'
  }
}

function onAuthenticated(authenticatedUser: User) {
  user.value = authenticatedUser
  authMode.value = 'authenticated'
  tab.value = 'approval'
  bootError.value = ''
  realtime.start()
}

async function logout() {
  try {
    await api.logout()
  } catch {
    // The local token is cleared even if the server is unreachable.
  }
  clearToken()
  user.value = null
  authMode.value = 'login'
  pendingCount.value = 0
  realtime.stop()
}

function onUnauthorized() {
  user.value = null
  authMode.value = 'login'
  pendingCount.value = 0
  realtime.stop()
}

function onRealtimeEvent(event: RealtimeEvent) {
  if ('pendingCount' in event && typeof event.pendingCount === 'number') {
    pendingCount.value = event.pendingCount
  }
}

function switchTab(next: TabId) {
  tab.value = next
  window.history.replaceState(null, '', `?tab=${next}`)
}

onMounted(() => {
  window.addEventListener('dom:unauthorized', onUnauthorized)
  realtime.onEvent(onRealtimeEvent)
  void checkAuth()
})

onUnmounted(() => {
  window.removeEventListener('dom:unauthorized', onUnauthorized)
  realtime.stop()
})
</script>

<template>
  <div v-if="authMode === 'loading'" class="login-shell">
    <div class="login-card">
      <div class="login-mark">DOM</div>
      <h1>正在连接</h1>
      <p v-if="bootError" class="error">{{ bootError }}</p>
    </div>
  </div>

  <LoginView
    v-else-if="authMode === 'setup' || authMode === 'login'"
    :mode="authMode === 'setup' ? 'setup' : 'login'"
    @authenticated="onAuthenticated"
  />

  <div v-else class="admin-shell">
    <aside class="sidebar">
      <div class="sidebar-brand">
        <span class="brand-mark">DOM</span>
        <span>
          <strong>设备操作管理</strong>
          <small>Device Operate Manager</small>
        </span>
      </div>

      <nav class="sidebar-nav">
        <template v-for="group in ['工作台', '管理', '系统']" :key="group">
          <span class="nav-caption">{{ group }}</span>
          <button
            v-for="item in tabs.filter((entry) => entry.group === group)"
            :key="item.id"
            class="nav-item"
            :class="{ active: tab === item.id }"
            type="button"
            @click="switchTab(item.id)"
          >
            {{ item.label }}
            <span v-if="item.id === 'approval' && pendingCount" class="nav-count">
              {{ pendingCount }}
            </span>
          </button>
        </template>
      </nav>

      <div class="sidebar-user">
        <span class="avatar">{{ (user?.username || 'U').slice(0, 1).toUpperCase() }}</span>
        <span>
          <strong>{{ user?.username }}</strong>
          <small>管理员</small>
        </span>
        <button class="btn btn-ghost btn-small" type="button" @click="logout">退出</button>
      </div>
    </aside>

    <main class="admin-main">
      <ApprovalPanel v-if="tab === 'approval'" />
      <DevicesPanel v-else-if="tab === 'devices'" />
      <CapabilitiesPanel v-else-if="tab === 'capabilities'" />
      <GrantsPanel v-else-if="tab === 'grants'" />
      <CapabilityLimitsPanel v-else-if="tab === 'limits'" />
      <ResourcesPanel v-else-if="tab === 'resources'" />
      <UpdatesPanel v-else-if="tab === 'update'" />
      <TokensPanel v-else-if="tab === 'tokens'" />
      <AccountPanel v-else />
    </main>
  </div>
</template>
