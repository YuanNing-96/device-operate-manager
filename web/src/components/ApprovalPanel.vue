<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'

import {
  api,
  ApiError,
  formatDate,
  formatRelative,
  statusLabel,
  type Capability,
  type CapabilityOperation,
  type CapabilityConsent,
  type Device,
} from '../api'
import { realtime, type RealtimeEvent } from '../realtime'
import AuditPanel from './AuditPanel.vue'

const operations = ref<CapabilityOperation[]>([])
const consents = ref<CapabilityConsent[]>([])
const devices = ref<Device[]>([])
const capabilities = ref<Capability[]>([])
const view = ref<'pending' | 'audit'>('pending')
const ttlSeconds = ref(3600)
const busy = ref('')
const message = ref('')
const error = ref('')
let stopRealtime: (() => void) | undefined

const pending = computed(() =>
  operations.value
    .filter((item) => item.status === 'pending')
    .sort((a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt)),
)
const previous = computed(() => {
  const decided = operations.value
    .filter((item) => item.status !== 'pending')
    .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))
  return decided[0] ?? null
})
const activeConsents = computed(() => consents.value.filter((item) => item.status === 'active'))

function deviceName(id: string): string {
  return devices.value.find((item) => item.id === id)?.name ?? id
}

function modeLabel(mode: string | null): string {
  if (mode === 'single') return '单次'
  if (mode === 'time_window') return '限时'
  if (mode === 'permanent') return '永久'
  if (mode === 'direct') return '直接执行'
  return '—'
}

function json(value: unknown): string {
  return JSON.stringify(value, null, 2)
}

function sandboxDegraded(operation: CapabilityOperation): boolean {
  return (operation.warnings || []).some((warning) => warning.includes('只读沙箱'))
}

function isWrite(operation: CapabilityOperation): boolean {
  const capability = capabilities.value.find((item) => item.key === operation.capabilityKey)
  return Boolean(capability?.versions.find((item) => item.version === operation.capabilityVersion)?.mutatesState)
}

function statusTone(status: string): string {
  if (status === 'succeeded') return 'ok'
  if (status === 'failed' || status === 'rejected' || status === 'expired') return 'danger'
  if (status === 'queued') return 'info'
  return ''
}

async function load() {
  try {
    const [nextOperations, nextConsents, nextDevices, nextCapabilities] = await Promise.all([
      api.listOperations(),
      api.listConsents(),
      api.listDevices(),
      api.listCapabilities(),
    ])
    operations.value = nextOperations
    consents.value = nextConsents
    devices.value = nextDevices
    capabilities.value = nextCapabilities
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function approve(operation: CapabilityOperation, mode: string) {
  busy.value = `${operation.id}:${mode}`
  error.value = ''
  message.value = ''
  try {
    const result = await api.approveOperation(
      operation.id,
      mode,
      mode === 'time_window' ? ttlSeconds.value : undefined,
      'Web 批准',
    )
    message.value = `已批准（${modeLabel(result.approvalMode)}），正在下发执行。`
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function reject(operation: CapabilityOperation) {
  busy.value = `${operation.id}:reject`
  error.value = ''
  try {
    await api.rejectOperation(operation.id, 'Web 拒绝')
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function revokeConsent(consent: CapabilityConsent) {
  busy.value = `consent:${consent.id}`
  error.value = ''
  try {
    await api.revokeConsent(consent.id)
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

function upsertOperation(operation: CapabilityOperation) {
  const index = operations.value.findIndex((item) => item.id === operation.id)
  if (index === -1) {
    operations.value = [operation, ...operations.value]
  } else {
    operations.value = operations.value.map((item) => (item.id === operation.id ? operation : item))
  }
}

function upsertConsent(consent: CapabilityConsent) {
  const index = consents.value.findIndex((item) => item.id === consent.id)
  if (index === -1) {
    consents.value = [consent, ...consents.value]
  } else {
    consents.value = consents.value.map((item) => (item.id === consent.id ? consent : item))
  }
}

function onRealtimeEvent(event: RealtimeEvent) {
  if (event.type === 'snapshot') {
    operations.value = event.operations
    consents.value = event.consents
  } else if (event.type === 'operation') {
    upsertOperation(event.operation)
  } else if (event.type === 'consent') {
    upsertConsent(event.consent)
  }
}

onMounted(() => {
  void load()
  stopRealtime = realtime.onEvent(onRealtimeEvent)
})
onUnmounted(() => stopRealtime?.())
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <p class="eyebrow">工作台</p>
        <h1>审批</h1>
        <p class="muted">处理 DSH 发起的能力操作申请。执行结果会进入审计，并在审批页显示最终状态。</p>
      </div>
      <button class="btn btn-ghost" type="button" @click="view = 'audit'">查看审计</button>
    </div>

    <div class="sub-tabs">
      <button class="sub-tab" :class="{ active: view === 'pending' }" type="button" @click="view = 'pending'">
        待审批
        <span v-if="pending.length" class="small-count">{{ pending.length }}</span>
      </button>
      <button class="sub-tab" :class="{ active: view === 'audit' }" type="button" @click="view = 'audit'">
        审计
      </button>
    </div>

    <template v-if="view === 'pending'">
      <p v-if="error" class="error">{{ error }}</p>
      <p v-if="message" class="notice">{{ message }}</p>

      <div class="section-heading">
        <div>
          <h2>待审批 <span v-if="pending.length" class="count-pill">{{ pending.length }}</span></h2>
          <p class="muted">先处理等待时间最长的申请。</p>
        </div>
      </div>
      <div v-if="!pending.length" class="empty">当前没有待审批的能力操作。</div>
      <div v-else class="stack">
        <article v-for="operation in pending" :key="operation.id" class="card approval-card">
          <div class="approval-meta">
            <span class="muted">
              {{ operation.requesterType === 'dsh' ? 'DSH' : operation.requesterType }} ·
              {{ operation.requesterId || '—' }}
            </span>
            <span class="muted">{{ formatRelative(operation.createdAt) }}</span>
          </div>
          <div class="card-head">
            <div>
              <h3>{{ operation.capabilityKey }} <span class="version">@{{ operation.capabilityVersion }}</span></h3>
              <p class="purpose">{{ operation.purpose || '未填写用途' }}</p>
            </div>
            <span class="badge badge-write">待审批</span>
          </div>
          <div class="param-grid">
            <div class="param-item">
              <span class="param-label">设备</span>
              <strong>{{ deviceName(operation.deviceId) }}</strong>
            </div>
            <div v-for="(value, key) in operation.params" :key="key" class="param-item">
              <span class="param-label">{{ key }}</span>
              <strong class="mono">{{ Array.isArray(value) ? value.join('、') : String(value) }}</strong>
            </div>
          </div>
          <p v-for="warning in operation.warnings || []" :key="warning" class="warning">{{ warning }}</p>
          <div class="approval-actions">
            <button
              class="btn btn-primary"
              type="button"
              :disabled="busy.startsWith(operation.id)"
              @click="approve(operation, 'single')"
            >
              同意一次
            </button>
            <button
              class="btn"
              type="button"
              :disabled="busy.startsWith(operation.id) || sandboxDegraded(operation)"
              @click="approve(operation, 'time_window')"
            >
              限时同意
            </button>
            <button
              class="btn"
              type="button"
              :disabled="busy.startsWith(operation.id) || sandboxDegraded(operation) || isWrite(operation)"
              :title="isWrite(operation) ? '写操作不能使用永久同意' : ''"
              @click="approve(operation, 'permanent')"
            >
              永久同意
            </button>
            <label v-if="!sandboxDegraded(operation)" class="inline-field compact">
              <span>时限（秒）</span>
              <input v-model.number="ttlSeconds" class="input small-input" type="number" min="1" max="2592000" />
            </label>
            <span class="spacer"></span>
            <button
              class="btn btn-ghost"
              type="button"
              :disabled="busy.startsWith(operation.id)"
              @click="reject(operation)"
            >
              拒绝
            </button>
          </div>
        </article>
      </div>

      <div class="section-heading">
        <div>
          <h2>上一次审批</h2>
          <p class="muted">最近一次已处理的申请，包含最终执行结果。</p>
        </div>
      </div>
      <div v-if="!previous" class="empty small">还没有已处理的操作单。</div>
      <article v-else class="card previous-card">
        <div class="card-head">
          <div>
            <h3>{{ previous.capabilityKey }} <span class="version">@{{ previous.capabilityVersion }}</span></h3>
            <p class="muted">
              {{ deviceName(previous.deviceId) }} · {{ formatRelative(previous.updatedAt) }} 处理
            </p>
          </div>
          <span class="status-pill" :class="statusTone(previous.status)">{{ statusLabel(previous.status) }}</span>
        </div>
        <div v-if="previous.result" class="previous-result">
          <p class="muted">结果</p>
          <pre class="command">{{ json(previous.result) }}</pre>
        </div>
        <p v-if="previous.error" class="error">{{ previous.error }}</p>
      </article>

      <div class="section-heading">
        <div>
          <h2>生效中的同意</h2>
          <p class="muted">限时 / 永久同意只绑定当前设备、能力版本和参数。</p>
        </div>
      </div>
      <div v-if="!activeConsents.length" class="empty small">还没有生效中的限时 / 永久同意。</div>
      <div v-else class="list">
        <div v-for="consent in activeConsents" :key="consent.id" class="list-row consent-row">
          <span>
            <strong class="mono">{{ consent.capabilityKey }}@{{ consent.capabilityVersion }}</strong>
            <span class="muted"> · {{ deviceName(consent.deviceId) }} · {{ modeLabel(consent.mode) }}</span>
          </span>
          <span class="muted">
            {{ consent.expiresAt ? `到期 ${formatDate(consent.expiresAt)}` : '长期有效' }}
          </span>
          <span class="badge status-active">生效中</span>
          <button
            class="btn btn-ghost"
            type="button"
            :disabled="busy === `consent:${consent.id}`"
            @click="revokeConsent(consent)"
          >
            撤销
          </button>
        </div>
      </div>
    </template>

    <AuditPanel v-else embedded />
  </section>
</template>
