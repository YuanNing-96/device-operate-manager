<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

import {
  api,
  ApiError,
  formatDate,
  type AuditEntry,
  type Capability,
  type Device,
  type DeviceGroup,
} from '../api'

const props = defineProps<{ embedded?: boolean }>()

type CategoryId = 'approval' | 'direct' | 'authorization' | 'capability' | 'device' | 'token'

const entries = ref<AuditEntry[]>([])
const devices = ref<Device[]>([])
const capabilities = ref<Capability[]>([])
const groups = ref<DeviceGroup[]>([])
const selected = ref<CategoryId[]>(['approval'])
const error = ref('')
let timer: number | undefined

const categories: Array<{ id: CategoryId; label: string }> = [
  { id: 'approval', label: '审批结果' },
  { id: 'direct', label: '直接执行' },
  { id: 'authorization', label: '授权变更' },
  { id: 'capability', label: '能力更新' },
  { id: 'device', label: '设备与资源' },
  { id: 'token', label: '登录与令牌' },
]

watch(
  () => props.embedded,
  (value) => {
    if (value) selected.value = ['approval']
  },
)

const visibleEntries = computed(() => {
  if (!selected.value.length) return []
  const set = new Set(selected.value)
  return entries.value.filter((entry) => set.has(categoryOf(entry)))
})
const deviceNames = computed(() => new Map(devices.value.map((item) => [item.id, item.name])))
const capabilityNames = computed(() => new Map(capabilities.value.map((item) => [item.key, item.name])))
const groupNames = computed(() => new Map(groups.value.map((item) => [item.id, item.name])))

const counts = computed(() => {
  const result: Record<CategoryId, number> = {
    approval: 0,
    direct: 0,
    authorization: 0,
    capability: 0,
    device: 0,
    token: 0,
  }
  for (const entry of entries.value) result[categoryOf(entry)] += 1
  return result
})

function categoryOf(entry: AuditEntry): CategoryId {
  const action = entry.action
  if (action.startsWith('capability_operation.direct_')) return 'direct'
  if (
    action.startsWith('capability_operation.') &&
    entry.details?.approvalMode === 'direct'
  ) {
    return 'direct'
  }
  if (
    action.startsWith('capability_operation.') ||
    action.startsWith('capability_consent.')
  ) {
    return 'approval'
  }
  if (
    action.includes('policy') ||
    action.startsWith('device_group.') ||
    action.startsWith('capability.version')
  ) {
    return action.startsWith('capability.version') ? 'capability' : 'authorization'
  }
  if (action.startsWith('auth.') || action.includes('token') || action.includes('pairing')) {
    return 'token'
  }
  if (action.startsWith('capability.')) return 'capability'
  return 'device'
}

function toggle(id: CategoryId) {
  selected.value = selected.value.includes(id)
    ? selected.value.filter((item) => item !== id)
    : [...selected.value, id]
}

function clearFilter() {
  selected.value = []
}

function actionLabel(action: string): string {
  const labels: Record<string, string> = {
    'capability_operation.requested': '申请能力操作',
    'capability_operation.direct_queued': '直接执行',
    'capability_operation.auto_queued': '按同意自动执行',
    'capability_operation.approved': '批准操作',
    'capability_operation.rejected': '拒绝操作',
    'capability_operation.expired': '审批过期',
    'capability_operation.cancelled': '操作取消',
    'capability_operation.succeeded': '执行成功',
    'capability_operation.failed': '执行失败',
    'capability_consent.created': '创建同意',
    'capability_consent.revoked': '撤销同意',
    'capability.version.published': '发布能力版本',
    'capability.deleted': '删除能力',
    'capability.input_limit.updated': '更新输入限制',
    'capability.result_config.updated': '更新结果过滤',
    'agent_update.uploaded': '上传更新包',
    'agent_update.succeeded': 'Agent 升级成功',
    'agent_update.failed': 'Agent 升级失败',
  }
  if (labels[action]) return labels[action]
  if (action.startsWith('device_group.')) return '设备组变更'
  if (action.includes('policy')) return '能力授权变更'
  if (action.startsWith('auth.')) return '账户登录'
  if (action.includes('dsh_token')) return 'DSH 令牌操作'
  return action
}

function executionStatus(entry: AuditEntry): { text: string; tone: string } | null {
  const status = entry.details?.status
  if (typeof status === 'string') {
    if (status === 'succeeded') return { text: '执行成功', tone: 'ok' }
    if (status === 'failed') return { text: '执行失败', tone: 'danger' }
    if (status === 'queued') return { text: '已入队', tone: 'info' }
    if (status === 'pending') return { text: '待审批', tone: '' }
    if (status === 'cancelled') return { text: '已取消', tone: 'danger' }
  }
  if (entry.action.endsWith('.succeeded')) return { text: '执行成功', tone: 'ok' }
  if (entry.action.endsWith('.failed')) return { text: '执行失败', tone: 'danger' }
  if (entry.action.endsWith('.rejected')) return { text: '已拒绝', tone: 'danger' }
  if (entry.action.endsWith('.expired')) return { text: '已过期', tone: 'danger' }
  if (entry.action.endsWith('.approved')) return { text: '已批准', tone: 'ok' }
  if (entry.action.endsWith('.requested')) return { text: '待审批', tone: '' }
  return null
}

function targetText(entry: AuditEntry): string {
  if (entry.targetType === 'device') return `设备 ${deviceName(entry.targetId)}`
  if (entry.targetType === 'capability') return `能力 ${capabilityName(entry.targetId)}`
  if (entry.targetType === 'capability_operation') return '能力操作'
  if (entry.targetType === 'device_group') return `设备组 ${groupName(entry.targetId)}`
  if (entry.targetType === 'agent_update') return 'Agent 更新包'
  if (entry.targetType === 'capability_resource') return '受管资源'
  if (entry.targetType === 'user') return '账户'
  return entry.targetType || ''
}

function deviceName(id: string | null): string {
  if (!id) return '—'
  return deviceNames.value.get(id) || id
}

function capabilityName(key: string | null): string {
  if (!key) return '—'
  return capabilityNames.value.get(key) || key
}

function groupName(id: string | null): string {
  if (!id) return '—'
  return groupNames.value.get(id) || id
}

function actorTypeLabel(actorType: string): string {
  if (actorType === 'dsh') return 'DSH'
  if (actorType === 'user') return '人工'
  if (actorType === 'system') return '系统'
  return actorType
}

function sourceLabel(value: unknown): string {
  const text = String(value)
  if (text === 'dsh') return 'DSH'
  if (text === 'user') return '人工'
  if (text === 'system') return '系统'
  if (text === 'builtin') return '内置'
  if (text === 'upload') return '上传发布'
  return text
}

function modeLabel(value: unknown): string {
  const text = String(value)
  if (text === 'single') return '单次'
  if (text === 'time_window') return '限时'
  if (text === 'permanent') return '永久'
  if (text === 'direct') return '直接执行'
  return text
}

function effectLabel(value: unknown): string {
  return String(value) === 'allow' ? '允许' : '禁用'
}

function valueText(value: unknown): string {
  if (typeof value === 'string') return value
  if (typeof value === 'number' || typeof value === 'boolean') return String(value)
  if (Array.isArray(value)) return value.map((item) => valueText(item)).join('、')
  return JSON.stringify(value)
}

const detailLabels: Record<string, string> = {
  deviceId: '设备',
  capabilityKey: '能力',
  capabilityVersion: '版本',
  requesterType: '请求方',
  approvalMode: '审批方式',
  mode: '审批方式',
  effect: '效果',
  key: '能力',
  version: '版本',
  source: '来源',
  ip: 'IP 地址',
  clientType: '客户端',
  expiresAt: '到期时间',
  resourceType: '资源类型',
  cleanupCapabilityKey: '清理能力',
  cleanupCapabilityVersion: '清理能力版本',
  selected: '已选过滤项',
  inputLimits: '输入限制',
  fileCount: '文件数',
  mutatesState: '可写',
  requiresSudo: '需要 sudo',
  sandbox: '沙箱',
  signingKeyId: '签名密钥',
  packageSha512: '包摘要',
  inheritedResultConfigs: '继承配置数',
  paramsHash: '参数摘要',
  consentId: '同意 ID',
  resourceKey: '资源标识',
}

const hiddenDetailKeys = new Set([
  'status',
  'paramsHash',
  'consentId',
  'resourceKey',
  'signingKeyId',
  'packageSha512',
  'fileCount',
  'inheritedResultConfigs',
])

function detailItems(entry: AuditEntry): Array<{ label: string; value: string }> {
  if (!entry.details) return []
  return Object.entries(entry.details)
    .filter(([key, value]) => !hiddenDetailKeys.has(key) && value !== null && value !== undefined)
    .map(([key, value]) => {
      let rendered = valueText(value)
      if (key === 'deviceId') rendered = deviceName(String(value))
      else if (key === 'capabilityKey' || key === 'key') rendered = capabilityName(String(value))
      else if (key === 'requesterType' || key === 'source') rendered = sourceLabel(value)
      else if (key === 'approvalMode' || key === 'mode') rendered = modeLabel(value)
      else if (key === 'effect') rendered = effectLabel(value)
      else if (key === 'expiresAt') rendered = formatDate(String(value))
      return { label: detailLabels[key] || key, value: rendered }
    })
    .filter((item) => item.value !== '')
}

function json(value: unknown): string {
  return JSON.stringify(value, null, 2)
}

async function load() {
  try {
    const [nextEntries, nextDevices, nextCapabilities, nextGroups] = await Promise.all([
      api.listAudit(200),
      api.listDevices(),
      api.listCapabilities(),
      api.listGroups(),
    ])
    entries.value = nextEntries
    devices.value = nextDevices
    capabilities.value = nextCapabilities
    groups.value = nextGroups
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

onMounted(() => {
  void load()
  timer = window.setInterval(() => void load(), 5000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <section :class="{ panel: !embedded }">
    <div v-if="!embedded" class="panel-heading">
      <div>
        <h1>审计</h1>
        <p class="muted">记录申请、审批、执行、授权和令牌操作，只读展示最近 200 条。</p>
      </div>
    </div>
    <div v-else class="section-heading tight">
      <div>
        <h2>审计</h2>
        <p class="muted">审批结果与其他关键动作都在这里；分类筛选可以多选。</p>
      </div>
    </div>

    <div class="filter-card">
      <span class="muted">分类</span>
      <div class="filter-chips">
        <button
          v-for="item in categories"
          :key="item.id"
          type="button"
          class="filter-chip"
          :class="{ active: selected.includes(item.id) }"
          @click="toggle(item.id)"
        >
          {{ item.label }}
          <span class="chip-count">{{ counts[item.id] }}</span>
        </button>
      </div>
      <div class="filter-actions">
        <button type="button" class="btn btn-ghost btn-small" @click="selected = categories.map((item) => item.id)">
          全选
        </button>
        <button type="button" class="btn btn-ghost btn-small" @click="clearFilter">清空</button>
      </div>
    </div>

    <p v-if="error" class="error">{{ error }}</p>
    <div v-if="!entries.length" class="empty">还没有审计记录。</div>
    <div v-else-if="!selected.length" class="empty small">没有选择分类；点“全选”查看全部审计。</div>
    <div v-else-if="!visibleEntries.length" class="empty small">当前分类下没有记录。</div>
    <div v-else class="audit-card-list">
      <article v-for="entry in visibleEntries" :key="entry.id" class="audit-row">
        <div class="audit-time muted">{{ formatDate(entry.occurredAt) }}</div>
        <div class="audit-body">
          <div class="audit-title">
            <span class="audit-action">{{ actionLabel(entry.action) }}</span>
            <span class="audit-target">{{ targetText(entry) }}</span>
          </div>
          <div class="audit-status-line">
            <span
              v-if="executionStatus(entry) && executionStatus(entry)?.text !== actionLabel(entry.action)"
              class="status-pill"
              :class="executionStatus(entry)?.tone"
            >
              {{ executionStatus(entry)?.text }}
            </span>
            <span class="muted">来源 {{ actorTypeLabel(entry.actorType) }}</span>
          </div>
          <div v-if="detailItems(entry).length" class="audit-details">
            <span v-for="item in detailItems(entry)" :key="item.label">
              {{ item.label }}：{{ item.value }}
            </span>
          </div>
          <details v-if="entry.details" class="audit-json">
            <summary>展开详情</summary>
            <pre class="command">{{ json(entry.details) }}</pre>
          </details>
        </div>
      </article>
    </div>
  </section>
</template>
