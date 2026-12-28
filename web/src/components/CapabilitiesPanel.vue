<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'

import {
  api,
  ApiError,
  statusLabel,
  type Capability,
  type Device,
  type EffectiveCapability,
} from '../api'
import CapabilityResultView from './CapabilityResultView.vue'

const OPERATION_TERMINAL = new Set(['succeeded', 'failed', 'rejected', 'expired', 'cancelled'])

const capabilities = ref<Capability[]>([])
const devices = ref<Device[]>([])
const selectedKey = ref('')
const error = ref('')
const message = ref('')
let timer: number | undefined

const upload = reactive({
  open: false,
  mode: 'new' as 'new' | 'update',
  capabilityKey: '',
  file: null as File | null,
  version: '',
  busy: false,
})

const execute = reactive({
  open: false,
  deviceId: '',
  effective: null as EffectiveCapability | null,
  draft: {} as Record<string, any>,
  result: null as Record<string, unknown> | null,
  busy: false,
  message: '',
  error: '',
})

const selectedCapability = computed(() =>
  capabilities.value.find((item) => item.key === selectedKey.value) ?? null,
)
const latestVersionView = computed(() => selectedCapability.value?.versions[0] ?? null)

const inputFields = computed(() => {
  const schema = latestVersionView.value?.manifest?.inputSchema as { properties?: Record<string, any>; required?: string[] } | undefined
  const properties = schema?.properties ?? {}
  const required = new Set(schema?.required ?? [])
  const inputCandidates = (latestVersionView.value?.manifest?.inputCandidates ?? {}) as Record<string, any>
  return Object.entries(properties).map(([key, property]) => ({
    key,
    label: property?.title || key,
    type: fieldType(property, Boolean(inputCandidates[key])),
    required: required.has(key),
    candidates: candidatesOf(property),
    dynamicCandidates: Boolean(inputCandidates[key]),
    description: property?.description || '',
  }))
})

const outputFields = computed(() => {
  const schema = latestVersionView.value?.manifest?.outputSchema as { properties?: Record<string, any> } | undefined
  const properties = schema?.properties ?? {}
  const resultConfig = latestVersionView.value?.manifest?.resultConfig as
    | { itemsPath?: string; valueField?: string; labelField?: string }
    | undefined
  const filterableKey = resultConfig?.itemsPath?.split('.')[0]
  return Object.entries(properties).map(([key, property]) => ({
    key,
    label: property?.title || key,
    type: fieldType(property),
    filterable: key === filterableKey,
    description: property?.description || '',
  }))
})

function fieldType(property: any, hasDynamicCandidates = false): string {
  const type = property?.type
  if (type === 'array') return property?.items?.enum || hasDynamicCandidates ? 'multi' : 'list'
  if (type === 'object') return 'object'
  if (type === 'boolean') return 'boolean'
  if (type === 'number' || type === 'integer') return 'number'
  if (type === 'string' && property?.format === 'date-time') return 'time'
  if (type === 'string' && (property?.contentEncoding === 'base64' || property?.format === 'binary')) {
    return 'binary'
  }
  if (type === 'string' && property?.enum) return 'single'
  return 'text'
}

function typeLabel(type: string): string {
  const labels: Record<string, string> = {
    text: '文本',
    number: '数字',
    boolean: '开关',
    single: '单选',
    multi: '多选',
    binary: '二进制',
    time: '时间',
    object: '字典',
    list: '列表',
  }
  return labels[type] ?? type
}

function candidatesOf(property: any): string[] {
  if (Array.isArray(property?.enum)) return property.enum.map(String)
  if (Array.isArray(property?.items?.enum)) return property.items.enum.map(String)
  return []
}

function nextPatch(version: string): string {
  const parts = version.split('.')
  for (let index = parts.length - 1; index >= 0; index -= 1) {
    const match = /^(\d+)(.*)$/.exec(parts[index])
    if (match) {
      parts[index] = `${Number(match[1]) + 1}${match[2]}`
      return parts.join('.')
    }
  }
  return `${version}.1`
}

function selectCapability(key: string) {
  selectedKey.value = key
}

async function load() {
  try {
    const next = await api.listCapabilities()
    capabilities.value = next
    if (!next.some((item) => item.key === selectedKey.value)) {
      selectCapability(next[0]?.key ?? '')
    }
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

function openUpload(mode: 'new' | 'update') {
  upload.mode = mode
  upload.capabilityKey = mode === 'update' ? selectedCapability.value?.key ?? '' : ''
  upload.version = mode === 'update' && selectedCapability.value?.versions[0]
    ? nextPatch(selectedCapability.value.versions[0].version)
    : ''
  upload.file = null
  upload.open = true
  error.value = ''
  message.value = ''
}

function chooseFile(event: Event) {
  const input = event.target as HTMLInputElement
  upload.file = input.files?.[0] ?? null
}

async function publishUpload() {
  if (!upload.file) {
    error.value = '请选择能力包 zip 文件'
    return
  }
  upload.busy = true
  error.value = ''
  message.value = ''
  try {
    const created = await api.uploadCapability(upload.file, upload.version)
    upload.open = false
    message.value =
      upload.mode === 'new'
        ? `能力 ${created.key} 已发布。`
        : `能力 ${created.key} 新版本已发布，旧版本仍然保留。`
    await load()
    selectCapability(created.key)
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    upload.busy = false
  }
}

async function deleteCapability() {
  const capability = selectedCapability.value
  if (!capability) return
  if (!window.confirm(`确认删除能力 ${capability.key}？\n\n删除后设备不再执行，前端不再显示，且不提供恢复。`)) return
  error.value = ''
  message.value = ''
  try {
    await api.deleteCapability(capability.key)
    message.value = `能力 ${capability.key} 已删除。`
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

function prepareDraft() {
  const next: Record<string, any> = {}
  for (const field of inputFields.value) {
    if (field.type === 'boolean') next[field.key] = false
    else if (field.type === 'multi') next[field.key] = []
    else next[field.key] = ''
  }
  execute.draft = next
}

async function loadEffective() {
  execute.effective = null
  if (!execute.deviceId) return
  try {
    const list = await api.effectiveCapabilities(execute.deviceId)
    execute.effective = list.find((item) => item.capabilityKey === selectedKey.value) ?? null
  } catch (caught) {
    execute.error = caught instanceof ApiError ? caught.message : String(caught)
  }
}

function openExecute() {
  execute.open = true
  execute.result = null
  execute.error = ''
  execute.message = ''
  execute.deviceId = (
    devices.value.find((item) => item.status === 'online') ?? devices.value[0]
  )?.id ?? ''
  prepareDraft()
  void loadEffective()
}

function isoWithOffset(date: Date): string {
  const pad = (value: number) => String(Math.abs(value)).padStart(2, '0')
  const offset = -date.getTimezoneOffset()
  const sign = offset >= 0 ? '+' : '-'
  return (
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` +
    `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}` +
    `${sign}${pad(Math.floor(Math.abs(offset) / 60))}:${pad(Math.abs(offset) % 60)}`
  )
}

function buildParams(): Record<string, unknown> | null {
  const params: Record<string, unknown> = {}
  for (const field of inputFields.value) {
    const value = execute.draft[field.key]
    if (value === '' || value === undefined || value === null) {
      continue
    }
    if (field.type === 'multi') {
      if (Array.isArray(value) && value.length) params[field.key] = value
      continue
    }
    if (field.type === 'time') {
      const date = new Date(value)
      if (Number.isNaN(date.getTime())) {
        execute.error = `${field.label} 的时间格式不正确`
        return null
      }
      params[field.key] = isoWithOffset(date)
      continue
    }
    if (field.type === 'object' || field.type === 'list') {
      try {
        params[field.key] = JSON.parse(value)
      } catch {
        execute.error = `${field.label} 必须是有效 JSON`
        return null
      }
      continue
    }
    if (field.type === 'number') {
      params[field.key] = Number(value)
      continue
    }
    params[field.key] = value
  }
  return params
}

async function runDirect() {
  const capability = execute.effective
  if (!capability) {
    execute.error = '这个能力没有对所选设备生效，请先在授权页允许。'
    return
  }
  const params = buildParams()
  if (!params) return
  const device = devices.value.find((item) => item.id === execute.deviceId)
  if (
    device?.sandboxSupported === false &&
    capability.sandbox &&
    !capability.mutatesState &&
    !window.confirm('当前设备不支持只读沙箱，直接执行会以无沙箱方式运行。继续？')
  ) {
    return
  }
  execute.busy = true
  execute.error = ''
  execute.message = ''
  execute.result = null
  try {
    let operation = await api.createOperation({
      deviceId: execute.deviceId,
      capabilityKey: capability.capabilityKey,
      capabilityVersion: capability.version,
      params,
      purpose: 'Web 直接执行',
    })
    const deadline = Date.now() + 35_000
    while (!OPERATION_TERMINAL.has(operation.status) && Date.now() < deadline) {
      await new Promise((resolve) => window.setTimeout(resolve, 1000))
      operation = await api.getOperation(operation.id)
    }
    if (operation.result) execute.result = operation.result
    execute.message = operation.error
      ? `执行失败：${operation.error}`
      : `操作单${statusLabel(operation.status)}。`
  } catch (caught) {
    execute.error = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    execute.busy = false
  }
}

onMounted(() => {
  void api.listDevices().then((next) => {
    devices.value = next
  })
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
        <h1>能力</h1>
        <p class="muted">能力包由外部准备为 zip；这里负责校验、签名、发布版本和查看字段。</p>
      </div>
      <button class="btn btn-primary" type="button" @click="openUpload('new')">新建能力</button>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="notice">{{ message }}</p>

    <div v-if="!capabilities.length" class="empty">还没有能力包。上传一个包含 manifest.json 的 zip 开始。</div>
    <div v-else class="master-detail">
      <aside class="master-list">
        <button
          v-for="capability in capabilities"
          :key="capability.key"
          type="button"
          class="master-item"
          :class="{ active: capability.key === selectedKey }"
          @click="selectCapability(capability.key)"
        >
          <strong>{{ capability.name }}</strong>
          <span class="mono muted">{{ capability.key }}</span>
          <span class="master-meta">
            <span class="version-badge">@{{ capability.versions[0]?.version || '—' }}</span>
            <span class="muted">{{ capability.versions.length }} 个版本</span>
          </span>
        </button>
      </aside>

      <section v-if="selectedCapability" class="detail-card card">
        <div class="detail-head">
          <div>
            <h2>{{ selectedCapability.name }}</h2>
            <p class="muted mono">
              {{ selectedCapability.key }}
              <span v-if="latestVersionView" class="version-badge">@{{ latestVersionView.version }}</span>
            </p>
            <p class="muted">{{ selectedCapability.summary || '暂无说明' }}</p>
          </div>
          <div class="detail-actions">
            <button class="btn btn-primary" type="button" @click="openUpload('update')">更新能力</button>
            <button class="btn btn-danger" type="button" @click="deleteCapability">删除能力</button>
            <button class="btn btn-ghost" type="button" @click="openExecute">直接执行</button>
          </div>
        </div>

        <template v-if="latestVersionView">
          <div class="detail-meta-grid">
            <div><span class="muted">发布来源</span><strong>{{ latestVersionView.source === 'builtin' ? '内置' : '上传发布' }}</strong></div>
            <div><span class="muted">读写类型</span><strong>{{ latestVersionView.mutatesState ? '可写' : '只读' }}</strong></div>
            <div><span class="muted">执行方式</span><strong>{{ latestVersionView.requiresSudo ? '需要 root' : '普通权限' }}</strong></div>
            <div><span class="muted">沙箱</span><strong>{{ latestVersionView.sandbox ? '只读沙箱' : '不走沙箱' }}</strong></div>
            <div><span class="muted">签名</span><strong class="mono">{{ latestVersionView.signingKeyId || '未签名' }}</strong></div>
          </div>

          <div class="field-section">
            <div class="section-heading tight">
              <div>
                <h3>输入字段</h3>
                <p class="muted">字段类型和候选值随能力包版本一起确定，发布后不可修改。</p>
              </div>
              <span class="muted">{{ inputFields.length }} 个字段</span>
            </div>
            <div v-if="!inputFields.length" class="empty small">这个能力没有输入字段。</div>
            <div v-else class="field-table">
              <div class="field-table-head">
                <span>字段</span><span>类型</span><span>必填</span><span>候选值</span>
              </div>
              <div v-for="field in inputFields" :key="field.key" class="field-row">
                <span>
                  <strong>{{ field.label }}</strong>
                  <small class="mono muted">{{ field.key }}</small>
                </span>
                <span class="type-chip">{{ typeLabel(field.type) }}</span>
                <span>{{ field.required ? '是' : '否' }}</span>
                <span class="muted">
                  <template v-if="field.dynamicCandidates">来自最近一次查询结果</template>
                  <template v-else-if="field.candidates.length">{{ field.candidates.join(' / ') }}</template>
                  <template v-else>—</template>
                </span>
              </div>
            </div>
          </div>

          <div class="field-section">
            <div class="section-heading tight">
              <div>
                <h3>返回字段</h3>
                <p class="muted">数组、字典等大字段在结果中折叠显示。</p>
              </div>
              <span class="muted">{{ outputFields.length }} 个字段</span>
            </div>
            <div v-if="!outputFields.length" class="empty small">这个能力没有声明返回字段。</div>
            <div v-else class="field-table">
              <div class="field-table-head">
                <span>字段</span><span>类型</span><span>可过滤</span><span>说明</span>
              </div>
              <div v-for="field in outputFields" :key="field.key" class="field-row">
                <span>
                  <strong>{{ field.label }}</strong>
                  <small class="mono muted">{{ field.key }}</small>
                </span>
                <span class="type-chip">{{ typeLabel(field.type) }}</span>
                <span>{{ field.filterable ? '是' : '—' }}</span>
                <span class="muted">{{ field.description || '—' }}</span>
              </div>
            </div>
          </div>

          <div class="field-section">
            <div class="section-heading tight">
              <div>
                <h3>能力包</h3>
                <p class="muted">已发布版本不可修改；更新时会保留旧版本和关联记录。</p>
              </div>
            </div>
            <div class="file-chips">
              <span v-for="file in latestVersionView.files" :key="file.path" class="file-chip mono">
                {{ file.path }}
              </span>
            </div>
            <p class="hint">
              发布包 SHA-512：<span class="mono">{{ latestVersionView.packageSha512 }}</span>
            </p>
          </div>
        </template>
      </section>
    </div>

    <div v-if="upload.open" class="modal-backdrop" @click.self="upload.open = false">
      <div class="modal">
        <div class="modal-head">
          <div>
            <p class="eyebrow">{{ upload.mode === 'new' ? '新建能力' : '更新能力' }}</p>
            <h2>{{ upload.mode === 'new' ? '上传能力包' : `更新 ${upload.capabilityKey}` }}</h2>
          </div>
          <button class="icon-button" type="button" @click="upload.open = false">×</button>
        </div>
        <p class="muted">
          {{
            upload.mode === 'new'
              ? 'zip 包内需要有 manifest.json 和执行文件；新能力使用新的 key。'
              : '已发布版本不会被修改。保存后会创建新版本，旧版本继续保留。'
          }}
        </p>
        <div v-if="upload.mode === 'update'" class="current-version">
          <span class="muted">当前版本</span>
          <strong>@{{ selectedCapability?.versions[0]?.version }}</strong>
        </div>
        <label class="field">
          <span>新版本号</span>
          <input
            v-model="upload.version"
            class="input"
            :placeholder="upload.mode === 'new' ? '留空则使用包内版本' : '默认自动加一'"
          />
        </label>
        <label class="field">
          <span>能力包</span>
          <input type="file" accept=".zip,application/zip" @change="chooseFile" />
        </label>
        <p class="hint">字段类型和候选值随能力包一起更新；保存前会校验签名与版本。</p>
        <div class="modal-actions">
          <button class="btn btn-ghost" type="button" @click="upload.open = false">取消</button>
          <button class="btn btn-primary" type="button" :disabled="upload.busy" @click="publishUpload">
            {{ upload.busy ? '发布中…' : '保存并发布' }}
          </button>
        </div>
      </div>
    </div>

    <div v-if="execute.open" class="modal-backdrop" @click.self="execute.open = false">
      <div class="modal modal-wide">
        <div class="modal-head">
          <div>
            <p class="eyebrow">直接执行</p>
            <h2>{{ selectedCapability?.name }}</h2>
          </div>
          <button class="icon-button" type="button" @click="execute.open = false">×</button>
        </div>
        <p class="muted">直接执行跳过审批，但仍生成操作单与审计。</p>
        <div class="form-grid">
          <label class="field field-wide">
            <span>设备</span>
            <select v-model="execute.deviceId" class="input" @change="loadEffective">
              <option v-for="device in devices" :key="device.id" :value="device.id">
                {{ device.name }}（{{ statusLabel(device.status) }}）
              </option>
            </select>
          </label>
        </div>
        <div v-if="execute.effective" class="execute-capability-line">
          <span class="mono">{{ execute.effective.capabilityKey }}@{{ execute.effective.version }}</span>
          <span class="muted">
            {{ execute.effective.mutatesState ? '可写' : '只读' }} ·
            {{ execute.effective.sandbox ? '只读沙箱' : '不走沙箱' }}
          </span>
        </div>
        <div v-else-if="execute.deviceId" class="warning">这个能力没有对所选设备生效；请先到“授权”页允许。</div>

        <div v-if="execute.effective" class="execute-form">
          <div v-if="!inputFields.length" class="empty small">这个能力不需要输入参数。</div>
          <label v-for="field in inputFields" :key="field.key" class="field">
            <span>
              {{ field.label }}
              <em v-if="field.required">*</em>
              <small class="mono muted"> {{ field.key }}</small>
            </span>
            <select v-if="field.type === 'single'" v-model="execute.draft[field.key]" class="input">
              <option value="">请选择</option>
              <option v-for="candidate in field.candidates" :key="candidate" :value="candidate">
                {{ candidate }}
              </option>
            </select>
            <div v-else-if="field.type === 'multi'" class="check-grid">
              <label v-for="candidate in field.candidates" :key="candidate" class="check-item">
                <input v-model="execute.draft[field.key]" type="checkbox" :value="candidate" />
                <span>{{ candidate }}</span>
              </label>
              <span v-if="!field.candidates.length" class="muted small">
                候选值来自最近一次查询结果；请先在设备页执行一次能力查询。
              </span>
            </div>
            <label v-else-if="field.type === 'boolean'" class="check-item">
              <input v-model="execute.draft[field.key]" type="checkbox" />
              <span>{{ field.label }}</span>
            </label>
            <input
              v-else-if="field.type === 'number'"
              v-model.number="execute.draft[field.key]"
              class="input"
              type="number"
            />
            <input
              v-else-if="field.type === 'time'"
              v-model="execute.draft[field.key]"
              class="input"
              type="datetime-local"
              step="1"
            />
            <textarea
              v-else-if="field.type === 'object' || field.type === 'list' || field.type === 'binary'"
              v-model="execute.draft[field.key]"
              class="input code-input"
              rows="3"
              :placeholder="field.type === 'binary' ? 'base64 内容' : 'JSON'"
            ></textarea>
            <input v-else v-model="execute.draft[field.key]" class="input" />
            <small v-if="field.description" class="hint">{{ field.description }}</small>
          </label>
        </div>

        <p v-if="execute.error" class="error">{{ execute.error }}</p>
        <p v-if="execute.message" class="notice">{{ execute.message }}</p>
        <CapabilityResultView
          v-if="execute.result && execute.effective"
          :manifest="execute.effective.manifest"
          :result="execute.result"
          title="执行结果"
        />

        <div class="modal-actions">
          <button class="btn btn-ghost" type="button" @click="execute.open = false">关闭</button>
          <button
            class="btn btn-primary"
            type="button"
            :disabled="execute.busy || !execute.effective"
            @click="runDirect"
          >
            {{ execute.busy ? '执行中…' : '直接执行' }}
          </button>
        </div>
      </div>
    </div>
  </section>
</template>
