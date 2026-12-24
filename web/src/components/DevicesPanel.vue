<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'

import {
  api,
  ApiError,
  formatDate,
  formatDuration,
  secondsUntil,
  statusLabel,
  type Device,
  type DeviceCapability,
  type DeviceCapabilityResultOption,
  type DeviceCapabilitySource,
  type GpuInfo,
  type PairingCode,
} from '../api'

const devices = ref<Device[]>([])
const error = ref('')
const pairing = ref<PairingCode | null>(null)
const pairingLabel = ref('')
const pairingBusy = ref(false)
const editId = ref<string | null>(null)
const editForm = ref({ name: '', sshHost: '', sshPort: 22 })
const capabilitiesByDevice = ref<Record<string, DeviceCapability[]>>({})
const capabilitiesLoading = ref<Record<string, boolean>>({})
const capabilitiesExpanded = ref<Record<string, boolean>>({})
const capabilityBusy = ref('')
const capabilityMessage = ref('')
const OPERATION_TERMINAL = new Set(['succeeded', 'failed', 'rejected', 'expired', 'cancelled'])
let timer: number | undefined

async function load() {
  try {
    devices.value = await api.listDevices()
    error.value = ''
    const expanded = { ...capabilitiesExpanded.value }
    for (const device of devices.value) {
      if (expanded[device.id] === undefined) expanded[device.id] = true
    }
    capabilitiesExpanded.value = expanded
    for (const device of devices.value) {
      if (
        expanded[device.id] &&
        capabilitiesByDevice.value[device.id] === undefined &&
        !capabilitiesLoading.value[device.id]
      ) {
        void loadCapabilities(device.id)
      }
    }
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function createPairing() {
  pairingBusy.value = true
  error.value = ''
  try {
    pairing.value = await api.createPairingCode(pairingLabel.value.trim())
    pairingLabel.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    pairingBusy.value = false
  }
}

function startEdit(device: Device) {
  editId.value = device.id
  editForm.value = {
    name: device.name,
    sshHost: device.sshHost ?? '',
    sshPort: device.sshPort,
  }
}

async function saveEdit(device: Device) {
  error.value = ''
  try {
    await api.updateDevice(device.id, {
      name: editForm.value.name,
      sshHost: editForm.value.sshHost,
      sshPort: Number(editForm.value.sshPort),
    })
    editId.value = null
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

function capabilitiesFor(deviceId: string): DeviceCapability[] {
  return capabilitiesByDevice.value[deviceId] ?? []
}

async function loadCapabilities(deviceId: string) {
  capabilitiesLoading.value = { ...capabilitiesLoading.value, [deviceId]: true }
  try {
    const list = await api.listDeviceCapabilities(deviceId)
    capabilitiesByDevice.value = { ...capabilitiesByDevice.value, [deviceId]: list }
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    capabilitiesLoading.value = { ...capabilitiesLoading.value, [deviceId]: false }
  }
}

async function toggleCapabilities(device: Device) {
  const next = !capabilitiesExpanded.value[device.id]
  capabilitiesExpanded.value = { ...capabilitiesExpanded.value, [device.id]: next }
  if (next) await loadCapabilities(device.id)
}

function sourceLabel(source: DeviceCapabilitySource): string {
  const target =
    source.sourceType === 'group'
      ? `设备组「${source.sourceName || source.sourceId || '未知'}」`
      : '本设备'
  return `${target}${source.effect === 'allow' ? '允许' : '禁用'}`
}

function authorizationText(capability: DeviceCapability): string {
  if (!capability.sources.length) return '未授权'
  return capability.sources.map(sourceLabel).join('；')
}

function resultKindLabel(capability: DeviceCapability): string {
  if (capability.resultKind !== 'configurable') return '直接返回'
  const type = capability.resultConfig?.type === 'multi_select' ? '多选黑名单' : capability.resultConfig?.type
  return `可配置 · ${type || '未知类型'}`
}

function canQuery(capability: DeviceCapability): boolean {
  if (!capability.effective || capability.mutatesState) return false
  const schema = capability.manifest?.inputSchema as { required?: unknown } | undefined
  return !Array.isArray(schema?.required) || schema.required.length === 0
}

function optionHint(option: DeviceCapabilityResultOption): string {
  const detail = option.detail
  const parts: string[] = []
  if (typeof detail.uid === 'number') parts.push(`uid=${detail.uid}`)
  if (typeof detail.home === 'string') parts.push(detail.home)
  if (typeof detail.shell === 'string') parts.push(detail.shell)
  return parts.join(' · ')
}

function configuredSelected(capability: DeviceCapability): string[] {
  const raw = capability.config?.selected
  return Array.isArray(raw)
    ? raw.filter((value): value is string => typeof value === 'string')
    : []
}

function json(value: unknown): string {
  return JSON.stringify(value, null, 2)
}

async function queryCapability(device: Device, capability: DeviceCapability) {
  const key = `query:${device.id}:${capability.capabilityKey}`
  capabilityBusy.value = key
  capabilityMessage.value = ''
  error.value = ''
  try {
    let operation = await api.createOperation({
      deviceId: device.id,
      capabilityKey: capability.capabilityKey,
      capabilityVersion: capability.version,
      params: {},
      purpose: `Web 执行 ${capability.capabilityKey} 查询`,
    })
    const deadline = Date.now() + 30_000
    while (!OPERATION_TERMINAL.has(operation.status) && Date.now() < deadline) {
      await new Promise((resolve) => window.setTimeout(resolve, 1000))
      operation = await api.getOperation(operation.id)
    }
    if (operation.status === 'succeeded') {
      capabilityMessage.value = `${capability.capabilityKey} 查询完成`
    } else if (operation.error) {
      error.value = operation.error
      capabilityMessage.value = `${capability.capabilityKey} 查询失败`
    } else {
      capabilityMessage.value = `${capability.capabilityKey} 当前状态：${statusLabel(operation.status)}`
    }
    await loadCapabilities(device.id)
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    capabilityBusy.value = ''
  }
}

async function saveCapabilityConfig(device: Device, capability: DeviceCapability) {
  const key = `config:${device.id}:${capability.capabilityKey}`
  capabilityBusy.value = key
  capabilityMessage.value = ''
  error.value = ''
  try {
    const selected = capability.options.filter((option) => option.selected).map((option) => option.value)
    await api.setDeviceCapabilityResultConfig(
      device.id,
      capability.capabilityKey,
      capability.version,
      selected,
    )
    capabilityMessage.value = `${capability.capabilityKey} 结果配置已保存`
    await loadCapabilities(device.id)
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    capabilityBusy.value = ''
  }
}

function percent(value: number | null | undefined): number {
  return value == null ? 0 : Math.max(0, Math.min(100, value))
}

function barStyle(value: number | null | undefined) {
  return { width: `${percent(value)}%` }
}

function displayNumber(value: number | null | undefined, digits = 1): string {
  return value == null ? '—' : value.toFixed(digits)
}

function formatUptime(seconds: number | null | undefined): string {
  if (seconds == null) return '—'
  const days = Math.floor(seconds / 86400)
  const hours = Math.floor((seconds % 86400) / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  const parts = []
  if (days) parts.push(`${days} 天`)
  if (hours) parts.push(`${hours} 小时`)
  parts.push(`${minutes} 分钟`)
  return parts.join(' ')
}

function gpuText(gpu: GpuInfo | null | undefined): string {
  if (!gpu || !gpu.available) return '未检测到'
  const parts = []
  if (gpu.nvidia?.length) parts.push(`NVIDIA ×${gpu.nvidia.length}`)
  if (gpu.amd?.length) parts.push(`AMD ×${gpu.amd.length}`)
  return parts.join(' / ') || '未检测到'
}

function sshdText(device: Device): string {
  const sshd = device.latestMetrics?.services?.sshd
  if (!sshd) return '—'
  return sshd.active ? `运行中（${sshd.unit ?? 'ssh'}）` : '未运行'
}

function hardwareText(device: Device): string {
  const cpu = device.hardware?.cpu?.model
  const product = device.hardware?.dmi?.product_name
  return [cpu, product].filter(Boolean).join(' · ') || '—'
}

onMounted(() => {
  void load()
  timer = window.setInterval(() => void load(), 3000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <h2>设备</h2>
        <p class="muted">Agent 主动外连上报；不需要在设备上开放入站端口。</p>
      </div>
      <span class="badge">{{ devices.filter((item) => item.status === 'online').length }} 台在线</span>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="capabilityMessage" class="hint">{{ capabilityMessage }}</p>

    <div class="card pairing-card">
      <div class="card-head">
        <div>
          <h3>添加设备</h3>
          <p class="muted">生成一次性配对码，设备 Agent 用它在 10 分钟内注册。</p>
        </div>
      </div>
      <form class="inline-form" @submit.prevent="createPairing">
        <input v-model="pairingLabel" class="input" placeholder="设备备注（可选）" maxlength="128" />
        <button class="btn btn-primary" type="submit" :disabled="pairingBusy">
          {{ pairingBusy ? '生成中…' : '生成配对码' }}
        </button>
      </form>
      <div v-if="pairing" class="pairing-result">
        <span class="pairing-code mono">{{ pairing.code }}</span>
        <span class="muted">剩余 {{ formatDuration(secondsUntil(pairing.expiresAt)) }}</span>
<pre class="command">dom-agent enroll \
  --server-url &lt;管控服务地址&gt; \
  --pairing-code {{ pairing.code }} \
  --name "设备名称"
</pre>
      </div>
    </div>

    <div v-if="!devices.length" class="empty">
      还没有设备。先在上面生成配对码，然后在 Linux 主机上运行 Agent 的 enroll 命令。
    </div>
    <div v-else class="stack">
      <article v-for="device in devices" :key="device.id" class="card device-card">
        <div class="card-head">
          <div>
            <h3>
              <span class="status-dot" :class="`dot-${device.status}`"></span>
              {{ device.name }}
            </h3>
            <p class="muted">
              {{ device.hostname || device.id }} · Agent {{ device.agentVersion || '—' }}
            </p>
          </div>
          <span class="badge" :class="`status-${device.status}`">{{ statusLabel(device.status) }}</span>
        </div>

        <div v-if="!device.latestMetrics" class="empty small">等待首次心跳…</div>
        <template v-else>
          <div class="metric-grid">
            <div class="metric">
              <div class="metric-label"><span>CPU</span><span>{{ displayNumber(device.latestMetrics.cpuPercent) }}%</span></div>
              <div class="bar"><div class="bar-fill" :style="barStyle(device.latestMetrics.cpuPercent)"></div></div>
            </div>
            <div class="metric">
              <div class="metric-label"><span>内存</span><span>{{ displayNumber(device.latestMetrics.memPercent) }}%</span></div>
              <div class="bar"><div class="bar-fill" :style="barStyle(device.latestMetrics.memPercent)"></div></div>
            </div>
            <div class="metric">
              <div class="metric-label"><span>磁盘</span><span>{{ displayNumber(device.latestMetrics.diskPercent) }}%</span></div>
              <div class="bar"><div class="bar-fill" :style="barStyle(device.latestMetrics.diskPercent)"></div></div>
            </div>
          </div>
          <dl class="kv">
            <div><dt>运行时长</dt><dd>{{ formatUptime(device.latestMetrics.uptimeSeconds) }}</dd></div>
            <div><dt>GPU</dt><dd>{{ gpuText(device.latestMetrics.gpu) }}</dd></div>
            <div><dt>sshd</dt><dd>{{ sshdText(device) }}</dd></div>
            <div><dt>最后心跳</dt><dd>{{ formatDate(device.lastHeartbeatAt) }}</dd></div>
            <div><dt>SSH</dt><dd class="mono">{{ device.sshHost || '未配置' }}:{{ device.sshPort }}</dd></div>
            <div><dt>硬件</dt><dd>{{ hardwareText(device) }}</dd></div>
            <div><dt>系统</dt><dd>{{ device.osInfo?.system }} {{ device.osInfo?.release }}</dd></div>
            <div><dt>软件包</dt><dd>{{ device.software?.count ?? '—' }} 个（{{ device.software?.manager || '未知' }}）</dd></div>
          </dl>
        </template>

        <div class="capability-box">
          <div class="card-head">
            <div>
              <h3>能力</h3>
              <p class="muted">设备提供的能力、授权来源和结果配置。DSH 调用能力时按操作单和审批同意机制执行。</p>
            </div>
            <button class="btn btn-ghost" @click="toggleCapabilities(device)">
              {{ capabilitiesExpanded[device.id] ? '收起' : '查看能力' }}
            </button>
          </div>
          <template v-if="capabilitiesExpanded[device.id]">
            <p v-if="capabilitiesLoading[device.id]" class="muted small">加载中…</p>
            <p v-else-if="!capabilitiesFor(device.id).length" class="empty small">没有可用能力。</p>
            <div v-else class="capability-list">
              <div
                v-for="capability in capabilitiesFor(device.id)"
                :key="capability.capabilityKey"
                class="capability-row"
              >
                <div class="card-head">
                  <div>
                    <strong class="mono">{{ capability.capabilityKey }}@{{ capability.version }}</strong>
                    <p class="muted">{{ capability.name }} · {{ capability.summary || '无说明' }}</p>
                  </div>
                  <span class="badge" :class="capability.effective ? 'status-active' : 'status-revoked'">
                    {{ capability.effective ? '已生效' : '未生效' }}
                  </span>
                </div>
                <p class="hint">
                  {{ capability.mutatesState ? '写' : '只读' }} · {{ capability.requiresSudo ? '需要 sudo' : '无需 sudo' }}
                </p>
                <p class="hint">授权来源：{{ authorizationText(capability) }}</p>
                <p class="hint">结果类型：{{ resultKindLabel(capability) }}</p>

                <div v-if="capability.resultKind === 'configurable'" class="capability-config">
                  <p class="hint">
                    勾选会从 DSH 返回结果中移除的用户；本地白名单未允许的用户不能勾选。DSH 调用仍走操作单与审批。
                  </p>
                  <p v-if="configuredSelected(capability).length" class="hint">
                    当前已保存：{{ configuredSelected(capability).join('、') }}
                  </p>
                  <p v-if="!capability.options.length" class="muted small">没有候选结果；先执行一次查询。</p>
                  <template v-else>
                    <div class="capability-options">
                      <label v-for="option in capability.options" :key="option.value" class="capability-option">
                        <input
                          v-model="option.selected"
                          type="checkbox"
                          :disabled="!option.selectable && !option.selected"
                        />
                        <span class="mono">{{ option.label }}</span>
                        <span v-if="!option.selectable" class="muted">本地白名单未允许</span>
                        <span v-else class="muted">{{ optionHint(option) }}</span>
                      </label>
                    </div>
                    <div class="actions">
                      <button
                        class="btn btn-primary"
                        :disabled="capabilityBusy === `config:${device.id}:${capability.capabilityKey}`"
                        @click="saveCapabilityConfig(device, capability)"
                      >
                        保存黑名单
                      </button>
                    </div>
                  </template>
                </div>

                <div v-if="capability.latestResult" class="capability-result">
                  <p class="hint">
                    最近对外结果（{{ formatDate(capability.latestResult.finishedAt) }}）
                  </p>
                  <pre class="command">{{ json(capability.dshResult ?? capability.latestResult.result) }}</pre>
                </div>
                <p v-else class="muted small">暂无查询结果。</p>

                <div class="actions">
                  <button
                    v-if="canQuery(capability)"
                    class="btn"
                    :disabled="capabilityBusy === `query:${device.id}:${capability.capabilityKey}`"
                    title="管理台直接执行一次只读查询并捕获结果；DSH 调用仍按操作单和审批执行"
                    @click="queryCapability(device, capability)"
                  >
                    {{ capabilityBusy === `query:${device.id}:${capability.capabilityKey}` ? '查询中…' : '执行查询' }}
                  </button>
                  <button
                    class="btn btn-ghost"
                    :disabled="capabilitiesLoading[device.id]"
                    @click="loadCapabilities(device.id)"
                  >
                    刷新
                  </button>
                </div>
              </div>
            </div>
          </template>
        </div>

        <form v-if="editId === device.id" class="edit-form" @submit.prevent="saveEdit(device)">
          <label class="field"><span>名称</span><input v-model="editForm.name" class="input" required /></label>
          <label class="field"><span>SSH 主机</span><input v-model="editForm.sshHost" class="input" placeholder="192.168.1.50" /></label>
          <label class="field small-field"><span>端口</span><input v-model.number="editForm.sshPort" class="input" type="number" min="1" max="65535" /></label>
          <div class="actions">
            <button class="btn btn-primary" type="submit">保存</button>
            <button class="btn btn-ghost" type="button" @click="editId = null">取消</button>
          </div>
        </form>
        <div v-else class="actions">
          <button class="btn btn-ghost" @click="startEdit(device)">编辑连接信息</button>
        </div>
      </article>
    </div>
  </section>
</template>
