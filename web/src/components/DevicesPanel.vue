<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'

import {
  api,
  ApiError,
  formatDate,
  formatDuration,
  formatRelative,
  secondsUntil,
  statusLabel,
  type Device,
  type DeviceCapability,
  type GpuInfo,
  type PairingCode,
} from '../api'

const devices = ref<Device[]>([])
const capabilities = ref<DeviceCapability[]>([])
const selectedId = ref('')
const error = ref('')
const capabilityMessage = ref('')
const pairing = ref<PairingCode | null>(null)
const pairingLabel = ref('')
const pairingBusy = ref(false)
const showPairing = ref(false)
const editId = ref<string | null>(null)
const editForm = ref({ name: '', sshHost: '', sshPort: 22 })
const busy = ref('')
let timer: number | undefined

const selected = computed(() => devices.value.find((item) => item.id === selectedId.value) ?? null)
const onlineCount = computed(
  () => devices.value.filter((item) => item.status === 'online' || item.status === 'warning').length,
)
const CPU = computed(() => selected.value?.latestMetrics)
const cpuInfo = computed<Record<string, any>>(() => selected.value?.hardware?.cpu ?? {})
const hardwareDisks = computed<Array<Record<string, any>>>(() =>
  Array.isArray(selected.value?.hardware?.disks) ? selected.value.hardware.disks : [],
)
const memoryTotal = computed(() =>
  (selected.value?.hardware?.memory_total_bytes as number | undefined) ??
  CPU.value?.memory?.total_bytes,
)
const osInfo = computed<Record<string, any>>(
  () => (selected.value?.osInfo ?? {}) as Record<string, any>,
)
const cpuModelText = computed(() => {
  const model = String(cpuInfo.value.model || '').trim()
  return model && model.toLowerCase() !== 'unknown' ? model : '—'
})
const gpu = computed<GpuInfo | null>(() => CPU.value?.gpu ?? null)
const gpuTitle = computed(() => {
  const info = gpu.value
  if (!info?.available) return '未检测到 GPU'
  const mali = info.mali?.[0] as Record<string, any> | undefined
  if (mali) {
    const name = String(mali.name || 'Mali GPU')
    const cores = Number(mali.cores)
    return Number.isFinite(cores) && cores > 0 ? `${name} ×${cores}` : name
  }
  const nvidia = info.nvidia?.[0] as Record<string, any> | undefined
  if (nvidia) return String(nvidia.name || `NVIDIA ×${info.nvidia?.length || 1}`)
  const amd = info.amd?.[0] as Record<string, any> | undefined
  if (amd) return String(amd.name || `AMD ×${info.amd?.length || 1}`)
  return '未检测到 GPU'
})
function numberValue(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null
}
const gpuDetail = computed(() => {
  const info = gpu.value
  if (!info?.available) return '未检测到 GPU'
  const mali = info.mali?.[0] as Record<string, any> | undefined
  if (mali) {
    const parts: string[] = []
    const utilization = numberValue(mali.utilization_percent)
    if (utilization != null) parts.push(`使用率 ${utilization.toFixed(0)}%`)
    const frequency = numberValue(mali.frequency_mhz)
    const maximum = numberValue(mali.max_frequency_mhz)
    if (frequency != null) {
      parts.push(`${frequency.toFixed(0)}${maximum != null ? ` / ${maximum.toFixed(0)}` : ''} MHz`)
    }
    return parts.join(' · ') || 'Mali GPU'
  }
  const nvidia = info.nvidia?.[0] as Record<string, any> | undefined
  if (nvidia) {
    const parts: string[] = []
    const utilization = numberValue(nvidia.utilization_percent)
    if (utilization != null) parts.push(`使用率 ${utilization.toFixed(0)}%`)
    const used = numberValue(nvidia.memory_used_mib)
    const total = numberValue(nvidia.memory_total_mib)
    if (used != null && total != null) parts.push(`显存 ${used.toFixed(0)} / ${total.toFixed(0)} MiB`)
    return parts.join(' · ') || 'NVIDIA GPU'
  }
  const amd = info.amd?.[0] as Record<string, any> | undefined
  if (amd) {
    const utilization = numberValue(amd.utilization_percent)
    return utilization == null ? 'AMD GPU' : `使用率 ${utilization.toFixed(0)}%`
  }
  return ''
})
const serviceCapability = computed(
  () => capabilities.value.find((item) => item.capabilityKey === 'service.status') ?? null,
)
const availableCapabilities = computed(() => capabilities.value.filter((item) => item.effective))
function timestamp(value: string | null | undefined): number {
  if (!value) return 0
  const parsed = Date.parse(value)
  return Number.isFinite(parsed) ? parsed : 0
}
const serviceQuerySnapshot = computed<{ data: Record<string, unknown>; time: number } | null>(() => {
  const capability = serviceCapability.value
  if (!capability?.latestResult) return null
  const raw = (capability.dshResult ?? capability.latestResult.result) as Record<string, unknown>
  const data = raw?.data && typeof raw.data === 'object' && 'exit_code' in raw && 'stdout' in raw
    ? raw.data as Record<string, unknown>
    : raw
  if (!Array.isArray(data.services)) return null
  return { data, time: timestamp(capability.latestResult.finishedAt) }
})
const serviceHeartbeatSnapshot = computed<{ data: Record<string, unknown>; time: number } | null>(() => {
  const metrics = selected.value?.latestMetrics
  if (!metrics?.services) return null
  return {
    data: {
      services: Object.entries(metrics.services).map(([name, value]) => ({
        name,
        ...(value || {}),
      })),
    },
    time: timestamp(metrics.collectedAt),
  }
})
const serviceData = computed<Record<string, unknown> | null>(() => {
  const query = serviceQuerySnapshot.value
  const heartbeat = serviceHeartbeatSnapshot.value
  if (!query) return heartbeat?.data ?? null
  if (!heartbeat) return query.data
  return query.time >= heartbeat.time ? query.data : heartbeat.data
})
const serviceRows = computed<Array<Record<string, unknown>>>(() => {
  const services = serviceData.value?.services
  return Array.isArray(services) ? services as Array<Record<string, unknown>> : []
})
const serviceManager = computed(() => {
  const data = serviceData.value
  if (data && typeof data.manager === 'string') return data.manager
  const first = serviceRows.value[0]
  const manager = first?.manager ?? first?.method
  return typeof manager === 'string' ? manager : ''
})

function chooseDevice(id: string) {
  selectedId.value = id
  void loadCapabilities()
}

async function load() {
  try {
    devices.value = await api.listDevices()
    if (!devices.value.some((item) => item.id === selectedId.value)) {
      selectedId.value = (devices.value.find((item) => item.status === 'online') ?? devices.value[0])?.id ?? ''
    }
    if (selectedId.value && !capabilities.value.length) await loadCapabilities()
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function loadCapabilities() {
  if (!selectedId.value) {
    capabilities.value = []
    return
  }
  try {
    capabilities.value = await api.listDeviceCapabilities(selectedId.value)
  } catch (caught) {
    capabilities.value = []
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
  editForm.value = { name: device.name, sshHost: device.sshHost ?? '', sshPort: device.sshPort }
}

async function saveEdit(device: Device) {
  busy.value = 'edit'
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
  } finally {
    busy.value = ''
  }
}

function percent(value: number | null | undefined): number {
  return value == null ? 0 : Math.max(0, Math.min(100, value))
}

function barStyle(value: number | null | undefined) {
  return { width: `${percent(value)}%` }
}

function numberText(value: number | null | undefined, digits = 1): string {
  return value == null ? '—' : value.toFixed(digits)
}

function bytesText(value: unknown): string {
  if (typeof value !== 'number' || !Number.isFinite(value)) return '—'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let size = value
  let index = 0
  while (size >= 1024 && index < units.length - 1) {
    size /= 1024
    index += 1
  }
  return `${size.toFixed(index > 2 ? 1 : 0)} ${units[index]}`
}

function formatUptime(seconds: number | null | undefined): string {
  if (seconds == null) return '—'
  const days = Math.floor(seconds / 86400)
  const hours = Math.floor((seconds % 86400) / 3600)
  const minutes = Math.floor((seconds % 3600) / 60)
  const parts = []
  if (days) parts.push(`${days} 天`)
  if (hours) parts.push(`${hours} 小时`)
  if (!days) parts.push(`${minutes} 分钟`)
  return parts.join(' ')
}

function powerText(device: Device): string {
  const power = device.latestMetrics?.power
  if (!power) return '—'
  const parts: string[] = []
  if (power.ac_online === true) parts.push('已接入电源')
  else if (power.ac_online === false) parts.push('未接入电源')
  if (power.has_battery && power.battery_percent != null) {
    parts.push(`电池 ${power.battery_percent}%${power.battery_status ? `（${batteryStatusLabel(power.battery_status)}）` : ''}`)
  }
  return parts.join(' · ') || '—'
}

function batteryStatusLabel(status: string): string {
  const labels: Record<string, string> = {
    Full: '已充满',
    Charging: '充电中',
    Discharging: '正在放电',
    'Not charging': '未充电',
    Unknown: '未知',
  }
  return labels[status] ?? status
}

function hardwareText(device: Device): string {
  const cpu = device.hardware?.cpu as Record<string, any> | undefined
  const dmi = device.hardware?.dmi as Record<string, any> | undefined
  const model = String(cpu?.model || '').trim()
  return [
    model && model.toLowerCase() !== 'unknown' ? model : '',
    dmi?.product_name,
  ].filter(Boolean).join(' · ') || '—'
}

function memoryUsed(device: Device): string {
  const memory = device.latestMetrics?.memory
  if (!memory) return '—'
  return `${bytesText(memory.used_bytes)} / ${bytesText(memory.total_bytes)}`
}

function diskUsed(device: Device): string {
  const metric = device.latestMetrics
  if (!metric) return '—'
  const disks = Array.isArray(metric.disks) ? metric.disks : []
  const first = disks[0] as Record<string, unknown> | undefined
  if (first) {
    return `${bytesText(first.used_bytes)} / ${bytesText(first.total_bytes)}`
  }
  return metric.diskPercent == null ? '—' : `${metric.diskPercent.toFixed(1)}%`
}

function agentUpdateLabel(device: Device): { text: string; tone: string } | null {
  if (device.agentUpdateStatus === 'failed') return { text: '升级失败', tone: 'danger' }
  if (device.agentUpdateAvailable) return { text: '不是最新版本', tone: 'warn' }
  if (device.agentLatestVersion && device.agentVersion === device.agentLatestVersion) {
    return { text: '已是最新', tone: 'ok' }
  }
  return null
}

function serviceActive(service: Record<string, unknown>): boolean {
  if (typeof service.active === 'boolean') return service.active
  return service.activeState === 'active' || service.subState === 'RUNNING'
}

function serviceState(service: Record<string, unknown>): string {
  const raw = typeof service.activeState === 'string'
    ? service.activeState
    : typeof service.state === 'string'
      ? service.state
      : serviceActive(service) ? 'active' : 'unknown'
  const labels: Record<string, string> = {
    active: '运行中',
    running: '运行中',
    inactive: '已停止',
    dead: '已停止',
    stopped: '已停止',
    exited: '已退出',
    failed: '失败',
    starting: '启动中',
    stopping: '停止中',
    unknown: '未知',
  }
  return labels[raw.toLowerCase()] ?? raw
}

function servicePortText(service: Record<string, unknown>): string {
  const ports = service.ports
  if (!Array.isArray(ports)) return ''
  const values = ports
    .map((port) => {
      if (typeof port === 'number') return port
      if (port && typeof port === 'object') {
        const number = (port as Record<string, unknown>).port
        return typeof number === 'number' ? number : null
      }
      return null
    })
    .filter((port): port is number => port != null && Number.isFinite(port))
  const unique = [...new Set(values)].sort((left, right) => left - right)
  return unique.length ? `端口 ${unique.join('、')}` : ''
}

onMounted(() => {
  void load()
  timer = window.setInterval(async () => {
    await load()
    if (selectedId.value) await loadCapabilities()
  }, 3000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <p class="eyebrow">管理</p>
        <h1>设备</h1>
        <p class="muted">设备状态、系统信息和当前可用能力。输入限制和结果过滤不在这里配置。</p>
      </div>
      <div class="heading-actions">
        <span class="soft-badge">{{ onlineCount }} 台在线</span>
        <button class="btn btn-primary" type="button" @click="showPairing = !showPairing">
          添加设备
        </button>
      </div>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="capabilityMessage" class="hint">{{ capabilityMessage }}</p>

    <div v-if="showPairing" class="card pairing-card">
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
      还没有设备。先生成配对码，然后在 Linux 主机上运行 Agent 的 enroll 命令。
    </div>
    <template v-else>
      <div class="device-switcher">
        <button
          v-for="device in devices"
          :key="device.id"
          type="button"
          class="device-switch"
          :class="{ active: device.id === selectedId }"
          @click="chooseDevice(device.id)"
        >
          <span class="device-switch-top">
            <strong>{{ device.name }}</strong>
            <span class="status-pill" :class="`tone-${device.status}`">
              <span class="status-dot" :class="`dot-${device.status}`"></span>
              {{ statusLabel(device.status) }}
            </span>
          </span>
          <span class="muted">{{ hardwareText(device) }} · Agent {{ device.agentVersion || '—' }}</span>
        </button>
      </div>

      <article v-if="selected" class="card device-card">
        <div class="device-card-head">
          <div>
            <h2>{{ selected.name }}</h2>
            <p class="muted">
              {{ hardwareText(selected) }} · Agent {{ selected.agentVersion || '—' }}
            </p>
          </div>
          <div class="device-head-right">
            <span class="status-pill" :class="`tone-${selected.status}`">
              <span class="status-dot" :class="`dot-${selected.status}`"></span>
              {{ statusLabel(selected.status) }}
            </span>
            <span
              v-if="agentUpdateLabel(selected)"
              class="status-pill"
              :class="agentUpdateLabel(selected)?.tone"
            >
              {{ agentUpdateLabel(selected)?.text }}
            </span>
          </div>
        </div>

        <div class="device-summary-line">
          <span>最后心跳 <strong>{{ formatRelative(selected.lastHeartbeatAt) }}</strong></span>
          <span v-if="CPU">运行时长 <strong>{{ formatUptime(CPU.uptimeSeconds) }}</strong></span>
          <span v-if="CPU">电源 <strong>{{ powerText(selected) }}</strong></span>
        </div>
        <p v-if="selected.agentUpdateStatus === 'failed'" class="warning">
          Agent 升级失败：{{ selected.agentUpdateError || '没有错误详情' }}。
          当前版本 {{ selected.agentVersion || '—' }}，最新版本 {{ selected.agentLatestVersion || '—' }}。
        </p>

        <template v-if="CPU">
          <div class="device-metric-grid">
            <div class="metric-card cpu-card">
              <div class="metric-card-head">
                <div>
                  <span class="metric-title">CPU</span>
                  <span class="muted small">
                    {{ cpuModelText !== '—' ? cpuModelText : '处理器' }} ·
                    {{ cpuInfo.logical_cores || CPU.cpuPerCore?.length || '—' }} 核
                  </span>
                </div>
                <strong class="metric-big">{{ numberText(CPU.cpuPercent) }}%</strong>
              </div>
              <div v-if="CPU.cpuPerCore?.length" class="core-grid">
                <div v-for="(core, index) in CPU.cpuPerCore" :key="index" class="core-row">
                  <span class="muted small">{{ index }}</span>
                  <div class="bar"><div class="bar-fill" :style="barStyle(core)"></div></div>
                  <span class="small">{{ numberText(core) }}%</span>
                </div>
              </div>
              <div v-else class="bar">
                <div class="bar-fill" :style="barStyle(CPU.cpuPercent)"></div>
              </div>
            </div>

            <div class="metric-card">
              <div class="metric-card-head">
                <span class="metric-title">内存</span>
                <strong class="metric-mid">{{ numberText(CPU.memPercent) }}%</strong>
              </div>
              <div class="bar"><div class="bar-fill" :style="barStyle(CPU.memPercent)"></div></div>
              <span class="muted small">{{ memoryUsed(selected) }}</span>
            </div>

            <div class="metric-card">
              <div class="metric-card-head">
                <span class="metric-title">磁盘</span>
                <strong class="metric-mid">{{ numberText(CPU.diskPercent) }}%</strong>
              </div>
              <div class="bar"><div class="bar-fill" :style="barStyle(CPU.diskPercent)"></div></div>
              <span class="muted small">{{ diskUsed(selected) }}</span>
            </div>

            <div class="metric-card">
              <div class="metric-card-head">
                <span class="metric-title">GPU</span>
                <strong class="metric-mid">{{ gpuTitle }}</strong>
              </div>
              <span class="muted small">{{ gpuDetail }}</span>
            </div>
          </div>

          <div class="device-section">
            <div class="section-heading tight">
              <div><h3>设备信息</h3></div>
            </div>
            <div class="device-info-grid">
              <div><span class="muted">处理器</span><strong>{{ cpuModelText }}</strong></div>
              <div><span class="muted">核心</span><strong>{{ cpuInfo.logical_cores || '—' }}</strong></div>
              <div><span class="muted">系统</span><strong>{{ osInfo.distribution || osInfo.system || '—' }}</strong></div>
              <div><span class="muted">内核</span><strong>{{ osInfo.kernel || '—' }}</strong></div>
              <div><span class="muted">架构</span><strong>{{ osInfo.architecture || osInfo.machine || selected.hardware?.architecture || '—' }}</strong></div>
              <div><span class="muted">内核类型</span><strong>{{ osInfo.android_kernel ? 'Android 内核' : (osInfo.kernel ? '标准 Linux 内核' : '—') }}</strong></div>
              <div><span class="muted">内存总量</span><strong>{{ bytesText(memoryTotal) }}</strong></div>
              <div><span class="muted">磁盘总量</span><strong>{{ bytesText(hardwareDisks[0]?.total_bytes) }}</strong></div>
              <div><span class="muted">物理网卡 IP</span><strong>{{ selected.lastIp || '—' }}</strong></div>
              <div><span class="muted">SSH 连接</span><strong class="mono">{{ selected.sshHost || '未配置' }}:{{ selected.sshPort }}</strong></div>
              <div><span class="muted">主机名</span><strong>{{ selected.hostname || '—' }}</strong></div>
              <div><span class="muted">Agent</span><strong>{{ selected.agentVersion || '—' }}</strong></div>
            </div>
          </div>

          <div class="device-section">
            <div class="section-heading tight">
              <div>
                <h3>服务状态</h3>
                <p class="muted">来自最近一次服务查询或 Agent 当前检测。</p>
              </div>
              <span v-if="serviceManager" class="soft-badge">管理方式：{{ serviceManager }}</span>
            </div>
            <div v-if="!serviceRows.length" class="empty small">还没有服务状态；可在“能力限制”里查询当前服务列表。</div>
            <div v-else class="service-grid">
              <div v-for="service in serviceRows" :key="String(service.name)" class="service-row">
                <span>
                  <strong>{{ service.name }}</strong>
                  <small v-if="servicePortText(service)" class="muted">{{ servicePortText(service) }}</small>
                </span>
                <span class="status-pill" :class="serviceActive(service) ? 'ok' : 'danger'">
                  {{ serviceActive(service) ? '运行中' : serviceState(service) }}
                </span>
              </div>
            </div>
          </div>

          <div class="device-section">
            <div class="section-heading tight">
              <div>
                <h3>可用能力</h3>
                <p class="muted">当前已授权并生效的能力；限制与结果过滤在“能力限制”中按设备设置。</p>
              </div>
            </div>
            <div v-if="!availableCapabilities.length" class="empty small">这台设备还没有生效能力。</div>
            <div v-else class="service-grid">
              <div v-for="capability in availableCapabilities" :key="capability.capabilityKey" class="service-row">
                <span>
                  <strong>{{ capability.name }}</strong>
                  <small class="mono muted">{{ capability.capabilityKey }}@{{ capability.version }}</small>
                </span>
                <span class="muted small">{{ capability.mutatesState ? '可写' : '只读' }} · {{ capability.sandbox ? '沙箱' : '无沙箱' }} · {{ capability.requiresSudo ? '需要 sudo' : '无需 sudo' }}</span>
              </div>
            </div>
          </div>
        </template>
        <div v-else class="empty small">等待首次心跳…</div>

        <form v-if="editId === selected.id" class="edit-form" @submit.prevent="saveEdit(selected)">
          <label class="field"><span>名称</span><input v-model="editForm.name" class="input" required /></label>
          <label class="field"><span>SSH 主机</span><input v-model="editForm.sshHost" class="input" placeholder="192.168.1.50" /></label>
          <label class="field small-field"><span>端口</span><input v-model.number="editForm.sshPort" class="input" type="number" min="1" max="65535" /></label>
          <div class="actions">
            <button class="btn btn-primary" type="submit" :disabled="busy === 'edit'">保存</button>
            <button class="btn btn-ghost" type="button" @click="editId = null">取消</button>
          </div>
        </form>
        <div v-else class="actions">
          <button class="btn btn-ghost" type="button" @click="startEdit(selected)">编辑连接信息</button>
          <span class="muted small">最后心跳 {{ formatDate(selected.lastHeartbeatAt) }}</span>
        </div>
      </article>
    </template>
  </section>
</template>
