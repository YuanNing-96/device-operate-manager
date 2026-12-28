<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'

import {
  api,
  ApiError,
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
const groupCapabilityKey = ref('')
const groupEffect = ref('allow')
const deviceCapabilityKey = ref('')
const deviceEffect = ref('allow')
const busy = ref('')
const message = ref('')
const error = ref('')

const selectedGroup = computed(() => groups.value.find((item) => item.id === selectedGroupId.value) ?? null)
const capabilityKeys = computed(() => capabilities.value.map((item) => item.key))
const capabilityByKey = computed(() => new Map(capabilities.value.map((item) => [item.key, item])))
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

function capabilityName(key: string): string {
  return capabilityByKey.value.get(key)?.name || key
}

function capabilityVersion(key: string): string {
  return capabilityByKey.value.get(key)?.versions[0]?.version || '—'
}

function resetGroupForms() {
  memberDeviceId.value = availableDevices.value[0]?.id ?? ''
  if (!capabilityKeys.value.includes(groupCapabilityKey.value)) {
    groupCapabilityKey.value = capabilityKeys.value[0] ?? ''
  }
  groupEffect.value = 'allow'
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
    if (!capabilityKeys.value.includes(deviceCapabilityKey.value)) {
      deviceCapabilityKey.value = capabilityKeys.value[0] ?? ''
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

async function deleteGroup() {
  const group = selectedGroup.value
  if (!group) return
  if (!window.confirm(`确认删除设备组 ${group.name}？\n\n将移除组成员关系和组策略，保留设备和设备级覆盖。`)) return
  busy.value = 'delete-group'
  error.value = ''
  message.value = ''
  try {
    await api.deleteGroup(group.id)
    message.value = `设备组 ${group.name} 已删除；设备和设备级覆盖保持不变。`
    selectedGroupId.value = ''
    await loadAll()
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
  if (!group || !groupCapabilityKey.value) return
  busy.value = 'save-group-policy'
  error.value = ''
  message.value = ''
  try {
    await api.putGroupPolicy(group.id, groupCapabilityKey.value, groupEffect.value, null)
    await loadAll()
    message.value = `已加入组能力：${capabilityName(groupCapabilityKey.value)}（${effectLabel(groupEffect.value)}）。`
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
  if (!selectedDeviceId.value || !deviceCapabilityKey.value) return
  busy.value = 'save-device-policy'
  error.value = ''
  message.value = ''
  try {
    await api.putDevicePolicy(
      selectedDeviceId.value,
      deviceCapabilityKey.value,
      deviceEffect.value,
      null,
    )
    await loadDevice()
    message.value = `设备级覆盖已保存：${deviceCapabilityKey.value}（${effectLabel(deviceEffect.value)}）。`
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
        <p class="eyebrow">管理</p>
        <h1>授权</h1>
        <p class="muted">设备组决定能不能用；设备级覆盖只作为例外。allow / deny 三态里，deny 优先。</p>
      </div>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="notice">{{ message }}</p>

    <div class="card">
      <div class="card-head">
        <div>
          <h3>设备组</h3>
          <p class="muted">组只负责“能不能用”；输入限制和结果过滤在“能力限制”页按设备设置。</p>
        </div>
      </div>
      <form class="inline-form" @submit.prevent="createGroup">
        <input v-model="newGroupName" class="input" placeholder="组名称" maxlength="128" required />
        <input v-model="newGroupDescription" class="input" placeholder="说明（可选）" maxlength="255" />
        <button class="btn btn-primary" type="submit" :disabled="busy === 'create-group' || !newGroupName.trim()">
          创建设备组
        </button>
      </form>
      <div v-if="!groups.length" class="empty small">还没有设备组。</div>
      <div v-else class="group-grid">
        <button
          v-for="group in groups"
          :key="group.id"
          type="button"
          class="group-tile"
          :class="{ active: group.id === selectedGroupId }"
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
        <button class="btn btn-danger" type="button" :disabled="busy === 'delete-group'" @click="deleteGroup">
          删除设备组
        </button>
      </div>

      <h3 class="subheading">成员</h3>
      <div v-if="!selectedGroup.deviceIds.length" class="empty small">这个组还没有设备。</div>
      <div v-else class="list">
        <div v-for="deviceId in selectedGroup.deviceIds" :key="deviceId" class="list-row">
          <span>{{ deviceName(deviceId) }}</span>
          <span class="muted mono">{{ deviceId }}</span>
          <button class="btn btn-ghost" type="button" :disabled="busy === `remove-member:${deviceId}`" @click="removeMember(deviceId)">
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
        <button class="btn" type="button" :disabled="busy === 'add-member' || !memberDeviceId" @click="addMember">
          加入设备组
        </button>
      </div>

      <h3 class="subheading">组能力</h3>
      <div v-if="!selectedGroup.capabilities.length" class="empty small">这个组还没有能力策略。</div>
      <div v-else class="list">
        <div
          v-for="policy in selectedGroup.capabilities"
          :key="policy.capabilityKey"
          class="grant-capability-row"
        >
          <strong>{{ capabilityName(policy.capabilityKey) }}</strong>
          <span class="mono muted">@{{ capabilityVersion(policy.capabilityKey) }}</span>
          <span class="mono muted">{{ policy.capabilityKey }}</span>
          <span class="status-pill" :class="policy.effect === 'allow' ? 'ok' : 'danger'">
            {{ effectLabel(policy.effect) }}
          </span>
          <button
            class="btn btn-ghost"
            type="button"
            :disabled="busy === `remove-policy:${policy.capabilityKey}`"
            @click="removeGroupPolicy(policy.capabilityKey)"
          >
            移除
          </button>
        </div>
      </div>
      <div class="inline-form">
        <select v-model="groupCapabilityKey" class="input">
          <option v-for="key in capabilityKeys" :key="key" :value="key">
            {{ capabilityName(key) }}（{{ key }}）
          </option>
        </select>
        <select v-model="groupEffect" class="input narrow-input">
          <option value="allow">允许</option>
          <option value="deny">禁用</option>
        </select>
        <button class="btn btn-primary" type="button" :disabled="busy === 'save-group-policy' || !groupCapabilityKey" @click="saveGroupPolicy">
          加入
        </button>
      </div>
      <p class="hint">设备组只决定能不能用；输入限制和结果过滤不在这里设置。</p>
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
        <div
          v-for="policy in devicePolicies"
          :key="policy.capabilityKey"
          class="grant-capability-row"
        >
          <strong>{{ capabilityName(policy.capabilityKey) }}</strong>
          <span class="mono muted">@{{ capabilityVersion(policy.capabilityKey) }}</span>
          <span class="mono muted">{{ policy.capabilityKey }}</span>
          <span class="status-pill" :class="policy.effect === 'allow' ? 'ok' : 'danger'">
            {{ effectLabel(policy.effect) }}
          </span>
          <button
            class="btn btn-ghost"
            type="button"
            :disabled="busy === `remove-device-policy:${policy.capabilityKey}`"
            @click="removeDevicePolicy(policy.capabilityKey)"
          >
            移除
          </button>
        </div>
      </div>
      <div class="inline-form">
        <select v-model="deviceCapabilityKey" class="input">
          <option v-for="key in capabilityKeys" :key="key" :value="key">
            {{ capabilityName(key) }}（{{ key }}）
          </option>
        </select>
        <select v-model="deviceEffect" class="input narrow-input">
          <option value="allow">允许</option>
          <option value="deny">禁用</option>
        </select>
        <button class="btn btn-primary" type="button" :disabled="busy === 'save-device-policy' || !deviceCapabilityKey" @click="saveDevicePolicy">
          保存设备级覆盖
        </button>
      </div>

      <h3 class="subheading">当前生效能力</h3>
      <div v-if="!deviceEffective.length" class="empty small">这台设备当前没有生效能力。</div>
      <div v-else class="list">
        <div v-for="item in deviceEffective" :key="item.capabilityKey" class="grant-capability-row">
          <strong>{{ capabilityName(item.capabilityKey) }}</strong>
          <span class="mono muted">@{{ item.version }}</span>
          <span class="mono muted">{{ item.capabilityKey }}</span>
          <span class="muted">{{ item.mutatesState ? '可写' : '只读' }} · {{ item.sandbox ? '只读沙箱' : '不走沙箱' }}</span>
          <span class="muted">{{ item.requiresSudo ? '需要 root' : '普通权限' }}</span>
        </div>
      </div>
    </div>
  </section>
</template>
