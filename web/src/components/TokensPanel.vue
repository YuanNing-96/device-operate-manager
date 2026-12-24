<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'

import { api, ApiError, formatDate, type CreatedMachineIdentity, type MachineIdentity } from '../api'

const identities = ref<MachineIdentity[]>([])
const name = ref('')
const created = ref<CreatedMachineIdentity | null>(null)
const copied = ref(false)
const busy = ref(false)
const error = ref('')
let timer: number | undefined

async function load() {
  try {
    identities.value = await api.listMachineIdentities()
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function create() {
  busy.value = true
  error.value = ''
  created.value = null
  try {
    created.value = await api.createMachineIdentity(name.value.trim())
    name.value = ''
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = false
  }
}

async function revoke(identity: MachineIdentity) {
  error.value = ''
  try {
    await api.revokeMachineIdentity(identity.id)
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function copyToken() {
  if (!created.value) return
  try {
    await navigator.clipboard.writeText(created.value.token)
    copied.value = true
    window.setTimeout(() => (copied.value = false), 2000)
  } catch {
    copied.value = false
  }
}

function identityStatus(status: string) {
  return status === 'active' ? '启用中' : status === 'revoked' ? '已吊销' : status
}

onMounted(() => {
  void load()
  timer = window.setInterval(() => void load(), 5000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <h2>DSH 令牌</h2>
        <p class="muted">
          给 DSH 的 MCP 插件使用。令牌只能申请、查询和吊销自己的密钥，不能审批。
        </p>
      </div>
    </div>
    <p v-if="error" class="error">{{ error }}</p>

    <div class="card">
      <form class="inline-form" @submit.prevent="create">
        <input v-model="name" class="input" placeholder="令牌名称，例如 DSH 笔记本" maxlength="128" required />
        <button class="btn btn-primary" type="submit" :disabled="busy || !name.trim()">
          {{ busy ? '创建中…' : '创建令牌' }}
        </button>
      </form>
      <p class="hint">令牌只在创建时显示一次；请填到 DSH 插件的 DOM_MACHINE_TOKEN 环境变量里。</p>
      <div v-if="created" class="token-reveal">
        <div class="card-head">
          <div>
            <h3>{{ created.identity.name }}</h3>
            <p class="muted">请立即复制；离开后无法再次查看。</p>
          </div>
          <button class="btn btn-ghost" @click="copyToken">{{ copied ? '已复制' : '复制令牌' }}</button>
        </div>
        <pre class="command token-value">{{ created.token }}</pre>
      </div>
    </div>

    <div v-if="!identities.length" class="empty">还没有 DSH 令牌。先创建一个给 DSH 插件。</div>
    <div v-else class="list">
      <div v-for="identity in identities" :key="identity.id" class="list-row">
        <span>
          <strong>{{ identity.name }}</strong>
          <span class="muted mono">· {{ identity.tokenPrefix }}…</span>
        </span>
        <span class="muted">创建于 {{ formatDate(identity.createdAt) }}</span>
        <span class="muted">最近使用 {{ formatDate(identity.lastUsedAt) }}</span>
        <span class="badge" :class="identity.status === 'active' ? 'status-active' : 'status-revoked'">
          {{ identityStatus(identity.status) }}
        </span>
        <button
          v-if="identity.status === 'active'"
          class="btn btn-ghost"
          @click="revoke(identity)"
        >
          吊销
        </button>
      </div>
    </div>
  </section>
</template>
