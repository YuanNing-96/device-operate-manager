<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'

import {
  api,
  ApiError,
  formatDate,
  statusLabel,
  type Capability,
  type CapabilityPolicy,
  type Device,
  type DeviceGroup,
  type EffectiveCapability,
} from '../api'

const groups = ref<DeviceGroup[]>([])
const devices = ref<Device[]>([])
const capabilities = ref<Capability[]>([])
const selectedGroupId = ref('')
const selectedDeviceId = ref('')
const devicePolicies = ref<CapabilityPolicy[]>([])
const deviceEffective = ref<EffectiveCapability[]>([])

const newGroupName = ref('')
const newGroupDescription = ref('')
const memberDeviceId = ref('')
const policyCapabilityKey = ref('')
const policyEffect = ref('allow')
const policyParams = ref('{}')
const devicePolicyKey = ref('')
const devicePolicyEffect = ref('allow')
const devicePolicyParams = ref('{}')
const busy = ref('')
const message = ref('')
const error = ref('')

const selectedGroup = computed(() => groups.value.find((item) => item.id === selectedGroupId.value) ?? null)
const capabilityKeys = computed(() => capabilities.value.map((item) => item.key))
const availableDevices = computed(() => {
  const memberIds = new Set(selectedGroup.value?.deviceIds ?? [])
  return devices.value.filter((item) => !memberIds.has(item.id))
})

function deviceName(id: string): string {
  return devices.value.find((item) => item.id === id)?.name ?? id
}

function effectLabel(effect: string): string {
  return effect === 'allow' ? '允许' : '禁用'
}

function json(value: unknown): string {
  return JSON.stringify(value, null, 2)
}

function parsePolicy(text: string): Record<string, unknown> | null | undefined {
  if (!text.trim()) return null
  try {
    const parsed = JSON.parse(text) as unknown
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      error.value = '参数策略必须是 JSON 对象或留空'
      return undefined
    }
    return parsed as Record<string, unknown>
  } catch (caught) {
    error.value = `参数策略 JSON 解析失败：${caught instanceof Error ? caught.message : String(caught)}`
    return undefined
  }
}

function resetGroupForms() {
  memberDeviceId.value = availableDevices.value[0]?.id ?? ''
  policyCapabilityKey.value = capabilityKeys.value[0] ?? ''
  policyEffect.value = 'allow'
  policyParams.value = '{}'
}

async function loadAll() {
  try {
    const [nextGroups, nextDevices, nextCapabilities] = await Promise.all([
      api.listGroups(),
      api.listDevices(),
      api.listCapabilities(),
    ])
    groups.value = nextGroups
    devices.value = nextDevices
    capabilities.value = nextCapabilities
    if (!nextGroups.some((item) => item.id === selectedGroupId.value)) {
      selectedGroupId.value = nextGroups[0]?.id ?? ''
    }
    if (!nextDevices.some((item) => item.id === selectedDeviceId.value)) {
      selectedDeviceId.value = (nextDevices.find((item) => item.status === 'online') ?? nextDevices[0])?.id ?? ''
    }
    resetGroupForms()
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function loadDevice() {
  if (!selectedDeviceId.value) {
    devicePolicies.value = []
    deviceEffective.value = []
    return
  }
  try {
    const [policies, effective] = await Promise.all([
      api.listDevicePolicies(selectedDeviceId.value),
      api.effectiveCapabilities(selectedDeviceId.value),
    ])
    devicePolicies.value = policies
    deviceEffective.value = effective
    if (!capabilityKeys.value.includes(devicePolicyKey.value)) {
      devicePolicyKey.value = capabilityKeys.value[0] ?? ''
    }
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function createGroup() {
  const name = newGroupName.value.trim()
  if (!name) return
  busy.value = 'create-group'
  error.value = ''
  message.value = ''
  try {
    const created = await api.createGroup(name, newGroupDescription.value.trim())
    newGroupName.value = ''
    newGroupDescription.value = ''
    await loadAll()
    selectedGroupId.value = created.id
    message.value = `设备组 ${created.name} 已创建。`
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function addMember() {
  const group = selectedGroup.value
  if (!group || !memberDeviceId.value) return
  busy.value = 'add-member'
  error.value = ''
  try {
    await api.addGroupMember(group.id, memberDeviceId.value)
    await loadAll()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function removeMember(deviceId: string) {
  const group = selectedGroup.value
  if (!group) return
  busy.value = `remove-member:${deviceId}`
  error.value = ''
  try {
    await api.removeGroupMember(group.id, deviceId)
    await loadAll()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function saveGroupPolicy() {
  const group = selectedGroup.value
  if (!group || !policyCapabilityKey.value) return
  const params = parsePolicy(policyParams.value)
  if (params === undefined) return
  busy.value = 'save-group-policy'
  error.value = ''
  message.value = ''
  try {
    await api.putGroupPolicy(group.id, policyCapabilityKey.value, policyEffect.value, params)
    await loadAll()
    message.value = `组能力策略已保存：${policyCapabilityKey.value}（${effectLabel(policyEffect.value)}）。`
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function removeGroupPolicy(capabilityKey: string) {
  const group = selectedGroup.value
  if (!group) return
  busy.value = `remove-policy:${capabilityKey}`
  error.value = ''
  try {
    await api.removeGroupPolicy(group.id, capabilityKey)
    await loadAll()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function saveDevicePolicy() {
  if (!selectedDeviceId.value || !devicePolicyKey.value) return
  const params = parsePolicy(devicePolicyParams.value)
  if (params === undefined) return
  busy.value = 'save-device-policy'
  error.value = ''
  message.value = ''
  try {
    await api.putDevicePolicy(
      selectedDeviceId.value,
      devicePolicyKey.value,
      devicePolicyEffect.value,
      params,
    )
    await loadDevice()
    message.value = `设备级覆盖已保存：${devicePolicyKey.value}（${effectLabel(devicePolicyEffect.value)}）。`
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

async function removeDevicePolicy(capabilityKey: string) {
  if (!selectedDeviceId.value) return
  busy.value = `remove-device-policy:${capabilityKey}`
  error.value = ''
  try {
    await api.removeDevicePolicy(selectedDeviceId.value, capabilityKey)
    await loadDevice()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
}

watch(selectedGroupId, resetGroupForms)
watch(selectedDeviceId, () => void loadDevice())

onMounted(() => {
  void loadAll().then(() => loadDevice())
})
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <h2>能力授权</h2>
        <p class="muted">
          设备组能力一次配置、设备加入后继承；设备级覆盖只作为例外。allow / deny 三态里，deny 优先。
        </p>
      </div>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="notice">{{ message }}</p>

    <div class="card">
      <h3>设备组</h3>
      <form class="inline-form" @submit.prevent="createGroup">
        <input v-model="newGroupName" class="input" placeholder="组名称" maxlength="128" required />
        <input v-model="newGroupDescription" class="input" placeholder="说明（可选）" maxlength="255" />
        <button class="btn btn-primary" type="submit" :disabled="busy === 'create-group' || !newGroupName.trim()">
          创建设备组
        </button>
      </form>
      <div v-if="!groups.length" class="empty small">还没有设备组。</div>
      <div v-else class="list">
        <button
          v-for="group in groups"
          :key="group.id"
          type="button"
          class="btn group-button"
          :class="{ 'group-button-active': group.id === selectedGroupId }"
          @click="selectedGroupId = group.id"
        >
          <strong>{{ group.name }}</strong>
          <span class="muted">{{ group.deviceIds.length }} 台设备 · {{ group.capabilities.length }} 项能力</span>
        </button>
      </div>
    </div>

    <div v-if="selectedGroup" class="card">
      <div class="card-head">
        <div>
          <h3>{{ selectedGroup.name }}</h3>
          <p class="muted">{{ selectedGroup.description || '无说明' }}</p>
        </div>
        <span class="badge">{{ selectedGroup.id }}</span>
      </div>

      <h3 class="subheading">成员</h3>
      <div v-if="!selectedGroup.deviceIds.length" class="empty small">这个组还没有设备。</div>
      <div v-else class="list">
        <div v-for="deviceId in selectedGroup.deviceIds" :key="deviceId" class="list-row">
          <span>{{ deviceName(deviceId) }}</span>
          <span class="muted mono">{{ deviceId }}</span>
          <button
            class="btn btn-ghost"
            :disabled="busy === `remove-member:${deviceId}`"
            @click="removeMember(deviceId)"
          >
            移出
          </button>
        </div>
      </div>
      <div class="inline-form">
        <select v-model="memberDeviceId" class="input" :disabled="!availableDevices.length">
          <option v-for="device in availableDevices" :key="device.id" :value="device.id">
            {{ device.name }}（{{ statusLabel(device.status) }}）
          </option>
        </select>
        <button class="btn" :disabled="busy === 'add-member' || !memberDeviceId" @click="addMember">
          加入设备组
        </button>
      </div>

      <h3 class="subheading">能力策略</h3>
      <div v-if="!selectedGroup.capabilities.length" class="empty small">这个组还没有能力策略。</div>
      <div v-else class="list">
        <div v-for="policy in selectedGroup.capabilities" :key="policy.capabilityKey" class="list-row policy-row">
          <span class="mono">{{ policy.capabilityKey }}</span>
          <span class="badge" :class="policy.effect === 'allow' ? 'status-active' : 'status-revoked'">
            {{ effectLabel(policy.effect) }}
          </span>
          <span class="muted">{{ policy.parameterPolicy ? json(policy.parameterPolicy) : '按 schema' }}</span>
          <span class="muted">{{ formatDate(policy.updatedAt) }}</span>
          <button
            class="btn btn-ghost"
            :disabled="busy === `remove-policy:${policy.capabilityKey}`"
            @click="removeGroupPolicy(policy.capabilityKey)"
          >
            移除
          </button>
        </div>
      </div>
      <div class="form-grid">
        <label class="field">
          <span>能力</span>
          <select v-model="policyCapabilityKey" class="input">
            <option v-for="key in capabilityKeys" :key="key" :value="key">{{ key }}</option>
          </select>
        </label>
        <label class="field">
          <span>效果</span>
          <select v-model="policyEffect" class="input">
            <option value="allow">允许</option>
            <option value="deny">禁用</option>
          </select>
        </label>
        <label class="field field-wide">
          <span>参数策略（JSON，留空按 schema）</span>
          <textarea v-model="policyParams" class="input code-input" rows="3" spellcheck="false"></textarea>
        </label>
      </div>
      <div class="actions">
        <button class="btn btn-primary" :disabled="busy === 'save-group-policy' || !policyCapabilityKey" @click="saveGroupPolicy">
          保存组能力策略
        </button>
      </div>
    </div>

    <div class="card">
      <div class="card-head">
        <div>
          <h3>设备级覆盖</h3>
          <p class="muted">只对单台设备生效；设备允许不能覆盖组禁用。</p>
        </div>
      </div>
      <label class="field">
        <span>设备</span>
        <select v-model="selectedDeviceId" class="input">
          <option v-for="device in devices" :key="device.id" :value="device.id">
            {{ device.name }}（{{ statusLabel(device.status) }}）
          </option>
        </select>
      </label>

      <h3 class="subheading">当前覆盖</h3>
      <div v-if="!devicePolicies.length" class="empty small">这台设备没有设备级覆盖。</div>
      <div v-else class="list">
        <div v-for="policy in devicePolicies" :key="policy.capabilityKey" class="list-row policy-row">
          <span class="mono">{{ policy.capabilityKey }}</span>
          <span class="badge" :class="policy.effect === 'allow' ? 'status-active' : 'status-revoked'">
            {{ effectLabel(policy.effect) }}
          </span>
          <span class="muted">{{ policy.parameterPolicy ? json(policy.parameterPolicy) : '按 schema' }}</span>
          <button
            class="btn btn-ghost"
            :disabled="busy === `remove-device-policy:${policy.capabilityKey}`"
            @click="removeDevicePolicy(policy.capabilityKey)"
          >
            移除
          </button>
        </div>
      </div>
      <div class="form-grid">
        <label class="field">
          <span>能力</span>
          <select v-model="devicePolicyKey" class="input">
            <option v-for="key in capabilityKeys" :key="key" :value="key">{{ key }}</option>
          </select>
        </label>
        <label class="field">
          <span>效果</span>
          <select v-model="devicePolicyEffect" class="input">
            <option value="allow">允许</option>
            <option value="deny">禁用</option>
          </select>
        </label>
        <label class="field field-wide">
          <span>参数策略（JSON，留空按 schema）</span>
          <textarea v-model="devicePolicyParams" class="input code-input" rows="3" spellcheck="false"></textarea>
        </label>
      </div>
      <div class="actions">
        <button class="btn btn-primary" :disabled="busy === 'save-device-policy' || !devicePolicyKey" @click="saveDevicePolicy">
          保存设备级覆盖
        </button>
      </div>

      <h3 class="subheading">当前生效能力</h3>
      <div v-if="!deviceEffective.length" class="empty small">这台设备当前没有生效能力。</div>
      <div v-else class="list">
        <div v-for="item in deviceEffective" :key="item.capabilityKey" class="list-row">
          <span class="mono">{{ item.capabilityKey }}@{{ item.version }}</span>
          <span class="muted">{{ item.mutatesState ? '写' : '只读' }} · {{ item.requiresSudo ? 'sudo' : '非 sudo' }}</span>
          <span class="muted">{{ item.parameterPolicy ? json(item.parameterPolicy) : '按 schema' }}</span>
        </div>
      </div>
    </div>
  </section>
</template>
