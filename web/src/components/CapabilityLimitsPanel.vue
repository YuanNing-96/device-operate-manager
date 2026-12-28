<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

import {
  api,
  ApiError,
  formatDate,
  statusLabel,
  type CapabilityLimits,
  type Device,
  type DeviceCapabilityResultOption,
  type EffectiveCapability,
} from '../api'

const devices = ref<Device[]>([])
const effective = ref<EffectiveCapability[]>([])
const deviceId = ref('')
const capabilityKey = ref('')
const limits = ref<CapabilityLimits | null>(null)
const denied = ref<Record<string, string[]>>({})
const busy = ref('')
const message = ref('')
const error = ref('')
let timer: number | undefined

const selectedDevice = computed(() => devices.value.find((item) => item.id === deviceId.value) ?? null)
const selectedCapability = computed(() =>
  effective.value.find((item) => item.capabilityKey === capabilityKey.value) ?? null,
)
const inputFields = computed(() => limits.value?.inputFields ?? [])
const outputFields = computed(() => limits.value?.outputFields ?? [])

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

function selectedValues(): string[] {
  const result: string[] = []
  for (const field of outputFields.value) {
    for (const option of field.options) {
      if (option.selected) result.push(option.value)
    }
  }
  return result
}

function resetDraft() {
  if (!limits.value) {
    denied.value = {}
    return
  }
  const next: Record<string, string[]> = {}
  for (const field of limits.value.inputFields) {
    next[field.key] = [...field.denied]
  }
  denied.value = next
}

async function loadEffective() {
  if (!deviceId.value) {
    effective.value = []
    capabilityKey.value = ''
    limits.value = null
    return
  }
  try {
    effective.value = await api.effectiveCapabilities(deviceId.value)
    if (!effective.value.some((item) => item.capabilityKey === capabilityKey.value)) {
      capabilityKey.value = effective.value[0]?.capabilityKey ?? ''
    }
    await loadLimits()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function loadLimits() {
  if (!deviceId.value || !capabilityKey.value) {
    limits.value = null
    return
  }
  try {
    limits.value = await api.getCapabilityLimits(deviceId.value, capabilityKey.value)
    resetDraft()
    error.value = ''
  } catch (caught) {
    limits.value = null
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

function restoreSaved() {
  resetDraft()
  if (!limits.value) return
  for (const field of limits.value.outputFields) {
    for (const option of field.options) {
      option.selected = false
    }
  }
  void loadLimits()
}

async function save() {
  if (!limits.value || !selectedCapability.value) return
  busy.value = 'save'
  error.value = ''
  message.value = ''
  try {
    const saved = await api.saveCapabilityInputLimits(
      deviceId.value,
      capabilityKey.value,
      selectedCapability.value.version,
      denied.value,
    )
    if (saved.resultSpec && saved.latestResult) {
      const selected = selectedValues()
      await api.setDeviceCapabilityResultConfig(
        deviceId.value,
        capabilityKey.value,
        selectedCapability.value.version,
        selected,
      )
    }
    message.value = `已保存，只对 ${selectedDevice.value?.name || '当前设备'} 生效。`
    await loadLimits()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function queryServices() {
  if (!selectedCapability.value) return
  const capability = selectedCapability.value
  busy.value = 'query'
  error.value = ''
  message.value = ''
  try {
    let operation = await api.createOperation({
      deviceId: deviceId.value,
      capabilityKey: capability.capabilityKey,
      capabilityVersion: capability.version,
      params: { all: true },
      purpose: 'Web 查询当前服务列表',
    })
    const terminal = new Set(['succeeded', 'failed', 'rejected', 'expired', 'cancelled'])
    const deadline = Date.now() + 35_000
    while (!terminal.has(operation.status) && Date.now() < deadline) {
      await new Promise((resolve) => window.setTimeout(resolve, 1000))
      operation = await api.getOperation(operation.id)
    }
    if (operation.status !== 'succeeded') {
      error.value = operation.error || `查询结束：${statusLabel(operation.status)}`
    } else {
      message.value = '已取得当前服务列表，可以勾选要禁止的服务。'
    }
    await loadLimits()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

function optionLabel(option: DeviceCapabilityResultOption): string {
  return option.label || option.value
}

watch(deviceId, () => {
  void loadEffective()
})
watch(capabilityKey, () => {
  void loadLimits()
})

onMounted(async () => {
  try {
    devices.value = await api.listDevices()
    deviceId.value = (devices.value.find((item) => item.status === 'online') ?? devices.value[0])?.id ?? ''
    await loadEffective()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
  timer = window.setInterval(() => void loadLimits(), 6000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <p class="eyebrow">管理</p>
        <h1>能力限制</h1>
        <p class="muted">按设备限制 DSH 能传入的输入值和能看到的返回结果。设备组只决定能不能用，这里不改授权。</p>
      </div>
      <span class="soft-badge">按设备生效</span>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="notice">{{ message }}</p>

    <div class="card filter-inline">
      <label class="field">
        <span>设备</span>
        <select v-model="deviceId" class="input">
          <option v-for="device in devices" :key="device.id" :value="device.id">
            {{ device.name }}（{{ statusLabel(device.status) }}）
          </option>
        </select>
      </label>
      <label class="field">
        <span>能力</span>
        <select v-model="capabilityKey" class="input" :disabled="!effective.length">
          <option v-for="item in effective" :key="item.capabilityKey" :value="item.capabilityKey">
            {{ item.capabilityKey }}@{{ item.version }}
          </option>
        </select>
      </label>
      <span class="spacer"></span>
      <span v-if="limits" class="muted small">{{ limits.name }} · @{{ limits.capabilityVersion }}</span>
    </div>

    <div v-if="!effective.length" class="empty">这台设备当前没有生效能力；请先在“授权”页允许能力。</div>
    <div v-else-if="limits" class="limits-layout">
      <article class="card limits-card">
        <div class="card-head">
          <div>
            <h3>输入字段</h3>
            <p class="muted">
              全部 {{ inputFields.length }} 个输入字段；
              {{ inputFields.filter((field) => field.restrictable).length }} 个单选、多选字段可设置限制。
            </p>
          </div>
          <span class="section-badge teal">输入限制</span>
        </div>
        <p v-if="limits.invalidRules.length" class="warning">
          旧规则中的以下字段在新版本里已不存在或不再是候选值字段，已经失效：
          {{ limits.invalidRules.join('、') }}。
        </p>
        <div v-for="field in inputFields" :key="field.key" class="limit-field">
          <div class="limit-field-head">
            <span>
              <strong>{{ field.label }}</strong>
              <small class="mono muted">{{ field.key }}</small>
            </span>
            <span class="field-head-right">
              <span class="type-chip">{{ typeLabel(field.type) }}</span>
              <span class="muted small">{{ field.restrictable ? '可限制' : '不适用' }}</span>
            </span>
          </div>
          <template v-if="field.restrictable">
            <div v-if="field.candidates.length" class="check-grid">
              <label v-for="candidate in field.candidates" :key="candidate" class="check-item">
                <input
                  v-model="denied[field.key]"
                  type="checkbox"
                  :value="candidate"
                />
                <span>{{ candidate }}</span>
              </label>
            </div>
            <p v-else class="muted small">
              还没有候选值。请先在设备上执行一次该能力，或使用上方的“查询当前服务列表”。
            </p>
            <p class="hint">勾选的值不允许 DSH 使用。</p>
          </template>
          <p v-else class="limit-inert">此字段不参与输入限制</p>
        </div>
        <div v-if="capabilityKey === 'service.status'" class="limit-action">
          <button
            class="btn"
            type="button"
            :disabled="busy === 'query' || selectedDevice?.status !== 'online'"
            @click="queryServices"
          >
            {{ busy === 'query' ? '查询中…' : '查询当前服务列表' }}
          </button>
          <span class="muted small">候选值来自最近一次查询结果。</span>
        </div>
      </article>

      <article class="card limits-card">
        <div class="card-head">
          <div>
            <h3>返回字段</h3>
            <p class="muted">
              全部 {{ outputFields.length }} 个返回字段；
              {{ outputFields.filter((field) => field.filterable).length }} 个带候选值的字段可设置过滤。
            </p>
          </div>
          <span class="section-badge blue">结果过滤</span>
        </div>
        <div v-for="field in outputFields" :key="field.key" class="limit-field">
          <div class="limit-field-head">
            <span>
              <strong>{{ field.label }}</strong>
              <small class="mono muted">{{ field.key }}</small>
            </span>
            <span class="field-head-right">
              <span class="type-chip">{{ typeLabel(field.type) }}</span>
              <span class="muted small">{{ field.filterable ? '可过滤' : '不适用' }}</span>
            </span>
          </div>
          <template v-if="field.filterable">
            <div v-if="field.options.length" class="check-grid">
              <label v-for="option in field.options" :key="option.value" class="check-item">
                <input v-model="option.selected" type="checkbox" :disabled="!option.selectable && !option.selected" />
                <span>{{ optionLabel(option) }}</span>
              </label>
            </div>
            <p v-else class="muted small">还没有候选结果；请先在设备上执行一次该能力。</p>
            <p class="hint">勾选的值不回给 DSH。</p>
          </template>
          <p v-else class="limit-inert">此字段不参与结果过滤</p>
        </div>
        <div class="limit-action">
          <span class="muted small">
            {{ limits.latestResult ? `候选结果来自 ${formatDate(limits.latestResult.finishedAt)}` : '还没有查询结果' }}
          </span>
        </div>
      </article>

      <div class="sticky-save">
        <span class="muted">只对 {{ selectedDevice?.name || '当前设备' }} 生效</span>
        <span class="spacer"></span>
        <button class="btn btn-ghost" type="button" @click="restoreSaved">恢复已保存</button>
        <button class="btn btn-primary" type="button" :disabled="busy === 'save'" @click="save">
          {{ busy === 'save' ? '保存中…' : '保存限制' }}
        </button>
      </div>
    </div>
  </section>
</template>
