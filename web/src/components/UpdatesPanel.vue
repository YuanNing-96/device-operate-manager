<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'

import {
  api,
  ApiError,
  formatDate,
  statusLabel,
  type AgentUpdateList,
} from '../api'

const data = ref<AgentUpdateList>({ packages: [], deliveries: [] })
const file = ref<File | null>(null)
const version = ref('')
const notes = ref('')
const busy = ref(false)
const error = ref('')
const message = ref('')
let timer: number | undefined

const failures = computed(() =>
  data.value.deliveries.filter((item) =>
    ['failed', 'delivery_failed'].includes(item.status),
  ),
)
const pending = computed(() =>
  data.value.deliveries.filter((item) =>
    ['notifying', 'notified'].includes(item.status),
  ),
)

function nextPatch(current: string | null | undefined): string {
  if (!current) return '0.4.0'
  const parts = current.split('.')
  for (let index = parts.length - 1; index >= 0; index -= 1) {
    const match = /^(\d+)(.*)$/.exec(parts[index])
    if (match) {
      parts[index] = `${Number(match[1]) + 1}${match[2]}`
      return parts.join('.')
    }
  }
  return `${current}.1`
}

function chooseFile(event: Event) {
  const input = event.target as HTMLInputElement
  file.value = input.files?.[0] ?? null
}

function sizeText(bytes: number): string {
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function deliveryStatusLabel(status: string): string {
  if (status === 'notified') return '已通知'
  if (status === 'notifying') return '正在通知'
  if (status === 'succeeded') return '升级成功'
  if (status === 'failed') return '升级失败'
  if (status === 'delivery_failed') return '通知未送达'
  return statusLabel(status)
}

async function load() {
  try {
    data.value = await api.listAgentUpdates()
    if (!version.value && data.value.packages.length) {
      version.value = nextPatch(data.value.packages[0].version)
    }
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function upload() {
  if (!file.value) {
    error.value = '请选择 Agent 更新包'
    return
  }
  if (!version.value.trim()) {
    error.value = '请填写版本号'
    return
  }
  busy.value = true
  error.value = ''
  message.value = ''
  try {
    const created = await api.uploadAgentUpdate(file.value, version.value.trim(), notes.value)
    message.value = `更新包 ${created.version} 已发布；在线设备会在发现新版本后收到一次升级通知。`
    file.value = null
    notes.value = ''
    await load()
    version.value = nextPatch(data.value.packages[0]?.version)
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = false
  }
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
        <p class="eyebrow">管理</p>
        <h1>更新</h1>
        <p class="muted">上传 Agent 与 helperd 更新包，查看版本历史和升级失败记录。</p>
      </div>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="notice">{{ message }}</p>

    <div class="update-layout">
      <article class="card upload-card">
        <div class="card-head">
          <div>
            <h3>发布更新包</h3>
            <p class="muted">更新包沿用 Ed25519 签名；Agent 使用内置公钥校验，失败自动回滚。</p>
          </div>
        </div>
        <div class="upload-drop">
          <strong>{{ file ? file.name : '选择 Agent 更新包' }}</strong>
          <span class="muted small">.tar.gz，包含 manifest.json 和 wheel</span>
          <input type="file" accept=".tar.gz,application/gzip" @change="chooseFile" />
        </div>
        <div class="form-grid">
          <label class="field">
            <span>新版本号</span>
            <input v-model="version" class="input" placeholder="例如 0.4.0" />
          </label>
          <label class="field field-wide">
            <span>备注</span>
            <input v-model="notes" class="input" maxlength="512" placeholder="可选，说明这次更新" />
          </label>
        </div>
        <div class="actions">
          <button class="btn btn-primary" type="button" :disabled="busy" @click="upload">
            {{ busy ? '发布中…' : '发布更新包' }}
          </button>
          <span class="muted small">当前一次性全量发布，不按设备分批。</span>
        </div>
      </article>

      <article class="card">
        <div class="card-head">
          <div>
            <h3>版本历史</h3>
            <p class="muted">已发布更新包按时间倒序排列。</p>
          </div>
          <span class="badge">{{ data.packages.length }} 个版本</span>
        </div>
        <div v-if="!data.packages.length" class="empty small">还没有 Agent 更新包。</div>
        <div v-else class="package-list">
          <div v-for="item in data.packages" :key="item.id" class="package-row">
            <div>
              <strong class="mono">@{{ item.version }}</strong>
              <span class="muted small">{{ item.filename }} · {{ sizeText(item.sizeBytes) }}</span>
            </div>
            <div class="package-meta">
              <span class="muted small">{{ formatDate(item.createdAt) }}</span>
              <span class="muted mono small">{{ item.signingKeyId }}</span>
            </div>
            <p v-if="item.notes" class="muted small">{{ item.notes }}</p>
          </div>
        </div>
      </article>
    </div>

    <div class="card">
      <div class="card-head">
        <div>
          <h3>升级记录</h3>
          <p class="muted">升级失败后不自动重试，也不提供重试按钮；修复后发布更快的新版本即可再次触发。</p>
        </div>
        <span class="badge badge-pending">{{ pending.length }} 台处理中</span>
      </div>
      <div v-if="!data.deliveries.length" class="empty small">还没有设备收到升级通知。</div>
      <div v-else class="delivery-list">
        <div v-for="item in data.deliveries" :key="item.id" class="delivery-row">
          <div>
            <strong>{{ item.deviceName }}</strong>
            <span class="muted"> {{ item.currentVersion }} → {{ item.targetVersion }}</span>
          </div>
          <span class="status-pill" :class="item.status === 'succeeded' ? 'ok' : item.status === 'failed' || item.status === 'delivery_failed' ? 'danger' : 'info'">
            {{ deliveryStatusLabel(item.status) }}
          </span>
          <span class="muted small">{{ formatDate(item.updatedAt) }}</span>
          <p v-if="item.error" class="error">{{ item.error }}</p>
        </div>
      </div>
      <div v-if="failures.length" class="warning">
        共 {{ failures.length }} 条失败记录；详见上方设备与错误信息。
      </div>
    </div>
  </section>
</template>
