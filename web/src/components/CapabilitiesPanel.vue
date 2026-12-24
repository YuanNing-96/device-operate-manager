<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'

import {
  api,
  ApiError,
  formatDate,
  statusLabel,
  type Capability,
  type CapabilityConsent,
  type CapabilityOperation,
  type CapabilityVersion,
  type Device,
  type EffectiveCapability,
} from '../api'

const capabilities = ref<Capability[]>([])
const devices = ref<Device[]>([])
const operations = ref<CapabilityOperation[]>([])
const consents = ref<CapabilityConsent[]>([])
const effective = ref<EffectiveCapability[]>([])

const selectedDeviceId = ref('')
const selectedCapabilityKey = ref('')
const paramsText = ref('{}')
const purpose = ref('')
const ttlSeconds = ref(3600)
const busy = ref('')
const message = ref('')
const error = ref('')
let timer: number | undefined

const pending = computed(() => operations.value.filter((item) => item.status === 'pending'))
const recent = computed(() =>
  operations.value.filter((item) => item.status !== 'pending').slice(0, 20),
)
const capabilityByKey = computed(() => {
  const map = new Map<string, Capability>()
  for (const item of capabilities.value) map.set(item.key, item)
  return map
})

function deviceName(id: string): string {
  return devices.value.find((item) => item.id === id)?.name ?? id
}

function versionOf(operation: CapabilityOperation) {
  return capabilityByKey.value
    .get(operation.capabilityKey)
    ?.versions.find((item) => item.version === operation.capabilityVersion)
}

function modeLabel(mode: string | null): string {
  if (mode === 'single') return '单次'
  if (mode === 'time_window') return '限时'
  if (mode === 'permanent') return '永久'
  if (mode === 'direct') return '直接执行'
  return '待审批'
}

function resultKindLabel(version: CapabilityVersion): string {
  const config = version.manifest?.resultConfig
  if (!config || typeof config !== 'object') return '直接返回'
  const type = (config as Record<string, unknown>).type
  return `可配置 · ${type === 'multi_select' ? '多选' : String(type || '未知类型')}`
}

function json(value: unknown): string {
  return JSON.stringify(value, null, 2)
}

function parseParams(): Record<string, unknown> | null {
  try {
    const parsed = JSON.parse(paramsText.value || '{}') as unknown
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      error.value = '参数必须是 JSON 对象'
      return null
    }
    return parsed as Record<string, unknown>
  } catch (caught) {
    error.value = `参数 JSON 解析失败：${caught instanceof Error ? caught.message : String(caught)}`
    return null
  }
}

async function loadAll() {
  try {
    const [nextCapabilities, nextDevices, nextOperations, nextConsents] = await Promise.all([
      api.listCapabilities(),
      api.listDevices(),
      api.listOperations(),
      api.listConsents(),
    ])
    capabilities.value = nextCapabilities
    devices.value = nextDevices
    operations.value = nextOperations
    consents.value = nextConsents
    if (!selectedDeviceId.value && nextDevices.length) {
      selectedDeviceId.value = (nextDevices.find((item) => item.status === 'online') ?? nextDevices[0]).id
      await loadEffective()
    }
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function loadEffective() {
  if (!selectedDeviceId.value) {
    effective.value = []
    return
  }
  try {
    effective.value = await api.effectiveCapabilities(selectedDeviceId.value)
    if (!effective.value.some((item) => item.capabilityKey === selectedCapabilityKey.value)) {
      selectedCapabilityKey.value = effective.value[0]?.capabilityKey ?? ''
    }
  } catch (caught) {
    effective.value = []
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function executeDirect() {
  const capability = effective.value.find((item) => item.capabilityKey === selectedCapabilityKey.value)
  if (!capability) {
    error.value = '请选择设备与当前生效的能力'
    return
  }
  const params = parseParams()
  if (!params) return
  busy.value = 'direct'
  error.value = ''
  message.value = ''
  try {
    const created = await api.createOperation({
      deviceId: selectedDeviceId.value,
      capabilityKey: capability.capabilityKey,
      capabilityVersion: capability.version,
      params,
      purpose: purpose.value.trim() || 'Web 直接执行',
    })
    message.value = `操作单 ${created.id} 已创建（${statusLabel(created.status)}），无需审批，正在下发执行。`
    paramsText.value = '{}'
    purpose.value = ''
    await loadAll()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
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
    message.value = `操作单已批准（${modeLabel(result.approvalMode)}）。`
    await loadAll()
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
    await loadAll()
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
    await loadAll()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

onMounted(() => {
  void loadAll()
  timer = window.setInterval(() => void loadAll(), 3000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <h2>能力与操作</h2>
        <p class="muted">
          M3 能力包目录、操作单与审批同意。直接执行会生成操作单并写审计；DSH 请求默认等待人工审批。
        </p>
      </div>
      <span class="badge badge-pending">{{ pending.length }} 条待审批</span>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="notice">{{ message }}</p>

    <div class="card">
      <h3>直接执行</h3>
      <p class="hint">仅列出所选设备当前生效的能力；参数必须符合能力 inputSchema 与参数策略。</p>
      <div class="form-grid">
        <label class="field">
          <span>设备</span>
          <select v-model="selectedDeviceId" class="input" @change="loadEffective">
            <option v-for="device in devices" :key="device.id" :value="device.id">
              {{ device.name }}（{{ statusLabel(device.status) }}）
            </option>
          </select>
        </label>
        <label class="field">
          <span>能力</span>
          <select v-model="selectedCapabilityKey" class="input" :disabled="!effective.length">
            <option v-for="item in effective" :key="item.capabilityKey" :value="item.capabilityKey">
              {{ item.capabilityKey }}@{{ item.version }} · {{ item.mutatesState ? '写' : '只读' }} ·
              {{ item.requiresSudo ? 'sudo' : '非 sudo' }}
            </option>
          </select>
        </label>
        <label class="field field-wide">
          <span>参数（JSON）</span>
          <textarea v-model="paramsText" class="input code-input" rows="4" spellcheck="false"></textarea>
        </label>
        <label class="field field-wide">
          <span>用途</span>
          <input v-model="purpose" class="input" maxlength="255" placeholder="会展示在操作单和审计中" />
        </label>
      </div>
      <div class="actions">
        <button
          class="btn btn-primary"
          :disabled="busy === 'direct' || !selectedCapabilityKey || !effective.length"
          @click="executeDirect"
        >
          {{ busy === 'direct' ? '执行中…' : '直接执行' }}
        </button>
        <span class="muted">直接执行跳过审批，但仍生成操作单与审计。</span>
      </div>
    </div>

    <h3 class="subheading">待审批操作</h3>
    <div v-if="!pending.length" class="empty">当前没有待审批的能力操作。</div>
    <div v-else class="stack">
      <article v-for="operation in pending" :key="operation.id" class="card approval-card">
        <div class="card-head">
          <div>
            <h3>{{ operation.capabilityKey }}@{{ operation.capabilityVersion }}</h3>
            <p class="muted">
              {{ deviceName(operation.deviceId) }} · 发起方 {{ operation.requesterType }} ·
              {{ formatDate(operation.createdAt) }}
            </p>
          </div>
          <span class="badge badge-pending">待审批</span>
        </div>
        <p class="purpose">{{ operation.purpose || '未填写用途' }}</p>
        <p v-for="warning in operation.warnings || []" :key="warning" class="warning">{{ warning }}</p>
        <dl class="kv">
          <div><dt>设备</dt><dd>{{ deviceName(operation.deviceId) }}</dd></div>
          <div><dt>能力</dt><dd class="mono">{{ operation.capabilityKey }}@{{ operation.capabilityVersion }}</dd></div>
          <div><dt>读写</dt><dd>{{ versionOf(operation)?.mutatesState ? '写操作' : '只读查询' }}</dd></div>
          <div><dt>sudo</dt><dd>{{ versionOf(operation)?.requiresSudo ? '需要' : '不需要' }}</dd></div>
        </dl>
        <pre class="command">{{ json(operation.params) }}</pre>
        <div class="actions">
          <label class="inline-field">
            <span>限时同意 TTL（秒）</span>
            <input v-model.number="ttlSeconds" class="input small-input" type="number" min="1" max="2592000" />
          </label>
          <button class="btn btn-primary" :disabled="busy.startsWith(operation.id)" @click="approve(operation, 'single')">
            单次批准
          </button>
          <button class="btn" :disabled="busy.startsWith(operation.id)" @click="approve(operation, 'time_window')">
            限时批准
          </button>
          <button
            class="btn"
            :disabled="busy.startsWith(operation.id) || versionOf(operation)?.mutatesState"
            :title="versionOf(operation)?.mutatesState ? '写操作不能使用永久同意' : ''"
            @click="approve(operation, 'permanent')"
          >
            永久批准
          </button>
          <button class="btn btn-ghost" :disabled="busy.startsWith(operation.id)" @click="reject(operation)">
            拒绝
          </button>
        </div>
      </article>
    </div>

    <h3 class="subheading">审批同意</h3>
    <div v-if="!consents.length" class="empty small">还没有限时 / 永久同意。</div>
    <div v-else class="list">
      <div v-for="consent in consents" :key="consent.id" class="list-row consent-row">
        <span>
          <strong class="mono">{{ consent.capabilityKey }}@{{ consent.capabilityVersion }}</strong>
          <span class="muted"> · {{ deviceName(consent.deviceId) }} · {{ modeLabel(consent.mode) }}</span>
        </span>
        <span class="muted">
          {{ consent.status === 'active' && consent.expiresAt ? `到期 ${formatDate(consent.expiresAt)}` : statusLabel(consent.status) }}
        </span>
        <span class="badge" :class="`status-${consent.status}`">{{ statusLabel(consent.status) }}</span>
        <button
          v-if="consent.status === 'active'"
          class="btn btn-ghost"
          :disabled="busy === `consent:${consent.id}`"
          @click="revokeConsent(consent)"
        >
          撤销
        </button>
      </div>
    </div>

    <h3 class="subheading">最近操作</h3>
    <div v-if="!recent.length" class="empty small">还没有已处理的操作单。</div>
    <div v-else class="list">
      <article v-for="operation in recent" :key="operation.id" class="list-row operation-row">
        <div class="operation-main">
          <span>
            <strong class="mono">{{ operation.capabilityKey }}@{{ operation.capabilityVersion }}</strong>
            <span class="muted"> · {{ deviceName(operation.deviceId) }}</span>
          </span>
          <span class="muted">{{ operation.purpose || '未填写用途' }} · {{ formatDate(operation.createdAt) }}</span>
          <span class="badge" :class="`status-${operation.status}`">{{ statusLabel(operation.status) }}</span>
          <span class="muted">{{ modeLabel(operation.approvalMode) }}</span>
        </div>
        <p v-for="warning in operation.warnings || []" :key="warning" class="warning">{{ warning }}</p>
        <pre v-if="operation.result" class="command">{{ json(operation.result) }}</pre>
        <p v-if="operation.error" class="error">{{ operation.error }}</p>
      </article>
    </div>

    <h3 class="subheading">能力目录</h3>
    <div v-if="!capabilities.length" class="empty">还没有能力包。</div>
    <div v-else class="stack">
      <article v-for="capability in capabilities" :key="capability.key" class="card operation-row">
        <div class="card-head">
          <div>
            <h3 class="mono">{{ capability.key }}</h3>
            <p class="muted">{{ capability.name }} · {{ capability.summary || '无说明' }}</p>
          </div>
          <span class="badge">{{ capability.versions.length }} 个版本</span>
        </div>
        <div class="list">
          <div v-for="version in capability.versions" :key="version.id" class="list-row">
            <span class="mono">{{ version.version }}</span>
            <span class="muted">{{ version.source }} · {{ version.mutatesState ? '写' : '只读' }} · {{ version.requiresSudo ? 'sudo' : '非 sudo' }} · {{ resultKindLabel(version) }}</span>
            <span class="muted">{{ version.files.length }} 个文件</span>
            <span class="mono muted">{{ version.signingKeyId || '未签名' }}</span>
          </div>
        </div>
      </article>
    </div>
  </section>
</template>
