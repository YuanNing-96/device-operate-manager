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
const sshBusy = ref('')
let timer: number | undefined

async function load() {
  try {
    devices.value = await api.listDevices()
    error.value = ''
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

async function toggleSshBlocked(device: Device, username: string, event: Event) {
  const input = event.target as HTMLInputElement
  const next = new Set(device.sshBlockedUsers)
  if (input.checked) next.add(username)
  else next.delete(username)
  sshBusy.value = `${device.id}:${username}`
  error.value = ''
  try {
    await api.setSshBlockedUsers(device.id, Array.from(next))
    await load()
  } catch (caught) {
    const message = caught instanceof ApiError ? caught.message : String(caught)
    await load()
    error.value = message
  } finally {
    sshBusy.value = ''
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

        <div class="ssh-user-box">
          <div class="card-head">
            <div>
              <h3>SSH 登录用户</h3>
              <p class="muted">设备本地白名单中的用户可以按任务申请；勾选后服务端不再把该用户下发给 DSH。</p>
            </div>
            <span class="badge">{{ device.sshAllowedUsers.length }} 个 DSH 可用</span>
          </div>
          <div v-if="!device.sshUsers.length" class="empty small">
            设备还没有上报 SSH 用户，Agent 更新后会自动上报。
          </div>
          <div v-else class="list">
            <div v-for="user in device.sshUsers" :key="user.username" class="list-row">
              <span>
                <strong class="mono">{{ user.username }}</strong>
                <span class="muted"> uid={{ user.uid }} · {{ user.home || '无家目录' }} · {{ user.shell || '无 shell' }}</span>
              </span>
              <span class="badge" :class="user.allowed ? 'status-active' : 'status-revoked'">
                {{ user.allowed ? '本地白名单允许' : '本地白名单未允许' }}
              </span>
              <label v-if="user.allowed" class="inline-field">
                <input
                  type="checkbox"
                  :checked="device.sshBlockedUsers.includes(user.username)"
                  :disabled="sshBusy === `${device.id}:${user.username}`"
                  @change="toggleSshBlocked(device, user.username, $event)"
                />
                <span>服务端禁止</span>
              </label>
            </div>
          </div>
          <p class="hint">
            DSH 当前可用：{{ device.sshAllowedUsers.length ? device.sshAllowedUsers.join('、') : '无' }}
          </p>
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
