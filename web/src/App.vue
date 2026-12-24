<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'

import AuditPanel from './components/AuditPanel.vue'
import CapabilitiesPanel from './components/CapabilitiesPanel.vue'
import DevicesPanel from './components/DevicesPanel.vue'
import GrantsPanel from './components/GrantsPanel.vue'
import LoginView from './components/LoginView.vue'
import ResourcesPanel from './components/ResourcesPanel.vue'
import TokensPanel from './components/TokensPanel.vue'
import { api, clearToken, getToken, type User } from './api'

type AuthMode = 'loading' | 'setup' | 'login' | 'authenticated'
type TabId = 'capabilities' | 'grants' | 'resources' | 'devices' | 'tokens' | 'audit'

const authMode = ref<AuthMode>('loading')
const user = ref<User | null>(null)
const tab = ref<TabId>('capabilities')
const pendingCount = ref(0)
const bootError = ref('')
let pendingTimer: number | undefined

const tabs: Array<{ id: TabId; label: string }> = [
  { id: 'capabilities', label: '能力操作' },
  { id: 'grants', label: '能力授权' },
  { id: 'resources', label: '受管资源' },
  { id: 'devices', label: '设备' },
  { id: 'tokens', label: 'DSH 令牌' },
  { id: 'audit', label: '审计' },
]

const requestedTab = new URLSearchParams(window.location.search).get('tab')
if (requestedTab && tabs.some((item) => item.id === requestedTab)) {
  tab.value = requestedTab as TabId
}

async function checkAuth() {
  try {
    const status = await api.authStatus()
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
      await refreshPending()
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
  tab.value = 'capabilities'
  bootError.value = ''
  void refreshPending()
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
}

function onUnauthorized() {
  user.value = null
  authMode.value = 'login'
  pendingCount.value = 0
}

async function refreshPending() {
  if (authMode.value !== 'authenticated') return
  try {
    const operations = await api.listOperations()
    pendingCount.value = operations.filter((item) => item.status === 'pending').length
  } catch {
    // Polling failures are reflected in the active panel; this badge is best-effort.
  }
}

onMounted(() => {
  window.addEventListener('dom:unauthorized', onUnauthorized)
  void checkAuth()
  pendingTimer = window.setInterval(() => void refreshPending(), 3000)
})

onUnmounted(() => {
  window.removeEventListener('dom:unauthorized', onUnauthorized)
  window.clearInterval(pendingTimer)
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

  <div v-else class="app-shell">
    <header class="topbar">
      <div class="brand">
        <span class="brand-mark">DOM</span>
        <span>
          <strong>设备操作管理</strong>
          <small>Device Operate Manager</small>
        </span>
      </div>
      <div class="topbar-right">
        <span class="muted user-name">{{ user?.username }}</span>
        <button class="btn btn-ghost" @click="logout">退出</button>
      </div>
    </header>

    <main class="content">
      <nav class="tabs">
        <button
          v-for="item in tabs"
          :key="item.id"
          class="tab"
          :class="{ active: tab === item.id }"
          @click="tab = item.id"
        >
          {{ item.label }}
          <span v-if="item.id === 'capabilities' && pendingCount" class="tab-count">{{ pendingCount }}</span>
        </button>
      </nav>

      <CapabilitiesPanel v-if="tab === 'capabilities'" />
      <GrantsPanel v-else-if="tab === 'grants'" />
      <ResourcesPanel v-else-if="tab === 'resources'" />
      <DevicesPanel v-else-if="tab === 'devices'" />
      <TokensPanel v-else-if="tab === 'tokens'" />
      <AuditPanel v-else />

      <footer class="footer">
        DOM M3 · 局域网自托管 · 能力包签名 + 本地密钥
      </footer>
    </main>
  </div>
</template>
