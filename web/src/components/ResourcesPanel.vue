<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'

import { api, ApiError, formatDate, statusLabel, type CapabilityResource, type Device } from '../api'

const resources = ref<CapabilityResource[]>([])
const devices = ref<Device[]>([])
const error = ref('')
const message = ref('')
const busy = ref('')
let timer: number | undefined

const activeCount = computed(
  () => resources.value.filter((item) => ['active', 'cleanup_queued', 'cleanup_failed'].includes(item.status)).length,
)

function deviceName(id: string): string {
  return devices.value.find((item) => item.id === id)?.name ?? id
}

function json(value: unknown): string {
  return JSON.stringify(value, null, 2)
}

function ownerLabel(resource: CapabilityResource): string {
  return resource.ownerType === 'dsh' ? 'DSH 令牌' : resource.ownerType === 'human' ? '管理员' : resource.ownerType
}

async function load() {
  try {
    const [nextResources, nextDevices] = await Promise.all([api.listResources(), api.listDevices()])
    resources.value = nextResources
    devices.value = nextDevices
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

async function revoke(resource: CapabilityResource) {
  busy.value = resource.id
  error.value = ''
  message.value = ''
  try {
    await api.revokeResource(resource.id)
    message.value = '已请求清理，设备在线时会通过签名能力操作执行。'
    await load()
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  } finally {
    busy.value = ''
  }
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
        <h2>受管资源</h2>
        <p class="muted">
          能力操作成功后登记的资源（例如授权密钥）。到期或手动撤销时，服务端会生成系统清理操作并经签名能力包在设备上执行。
        </p>
      </div>
      <span class="badge badge-pending">{{ activeCount }} 个生效中</span>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <p v-if="message" class="notice">{{ message }}</p>

    <div v-if="!resources.length" class="empty">还没有受管资源。</div>
    <div v-else class="stack">
      <article v-for="resource in resources" :key="resource.id" class="card operation-row">
        <div class="card-head">
          <div>
            <h3 class="mono">{{ resource.resourceType }} / {{ resource.resourceKey }}</h3>
            <p class="muted">
              {{ deviceName(resource.deviceId) }} · {{ ownerLabel(resource) }}
              <span v-if="resource.ownerId" class="mono"> {{ resource.ownerId }}</span>
            </p>
          </div>
          <span class="badge" :class="`status-${resource.status}`">{{ statusLabel(resource.status) }}</span>
        </div>
        <dl class="kv">
          <div><dt>来源能力</dt><dd class="mono">{{ resource.capabilityKey }}@{{ resource.capabilityVersion }}</dd></div>
          <div><dt>到期时间</dt><dd>{{ formatDate(resource.expiresAt) }}</dd></div>
          <div><dt>清理能力</dt><dd class="mono">{{ resource.cleanupCapabilityKey }}@{{ resource.cleanupCapabilityVersion }}</dd></div>
          <div><dt>清理尝试</dt><dd>{{ resource.cleanupAttempts }}</dd></div>
          <div v-if="resource.revokeReason"><dt>清理原因</dt><dd>{{ resource.revokeReason }}</dd></div>
          <div v-if="resource.cleanedAt"><dt>清理完成</dt><dd>{{ formatDate(resource.cleanedAt) }}</dd></div>
          <div v-if="resource.nextCleanupAt"><dt>下次重试</dt><dd>{{ formatDate(resource.nextCleanupAt) }}</dd></div>
          <div v-if="resource.originOperationId"><dt>来源操作</dt><dd class="mono">{{ resource.originOperationId }}</dd></div>
        </dl>
        <details class="resource-content">
          <summary>查看完整内容</summary>
          <pre class="command">{{ json(resource.params) }}</pre>
        </details>
        <div class="actions">
          <button
            v-if="['active', 'cleanup_failed'].includes(resource.status)"
            class="btn btn-danger"
            :disabled="busy === resource.id"
            @click="revoke(resource)"
          >
            {{ busy === resource.id ? '请求中…' : '撤销并清理' }}
          </button>
          <span v-if="resource.status === 'cleanup_queued'" class="muted">等待设备执行清理操作。</span>
        </div>
      </article>
    </div>
  </section>
</template>
