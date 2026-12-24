<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'

import { api, ApiError, formatDate, type AuditEntry } from '../api'

const entries = ref<AuditEntry[]>([])
const error = ref('')
let timer: number | undefined

async function load() {
  try {
    entries.value = await api.listAudit(200)
    error.value = ''
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
  }
}

function detailsText(entry: AuditEntry): string {
  if (!entry.details) return ''
  return Object.entries(entry.details)
    .filter(([, value]) => value !== null && value !== undefined)
    .map(([key, value]) => `${key}=${typeof value === 'string' ? value : JSON.stringify(value)}`)
    .join('  ')
}

onMounted(() => {
  void load()
  timer = window.setInterval(() => void load(), 5000)
})
onUnmounted(() => window.clearInterval(timer))
</script>

<template>
  <section class="panel">
    <div class="panel-heading">
      <div>
        <h2>审计</h2>
        <p class="muted">记录申请、审批、安装、吊销、DSH 令牌等关键动作，只读展示最近 200 条。</p>
      </div>
    </div>
    <p v-if="error" class="error">{{ error }}</p>
    <div v-if="!entries.length" class="empty">还没有审计记录。</div>
    <div v-else class="audit-list">
      <div v-for="entry in entries" :key="entry.id" class="audit-row">
        <div class="audit-main">
          <span class="audit-action">{{ entry.action }}</span>
          <span class="muted">
            {{ entry.targetType || '—' }}{{ entry.targetId ? `:${entry.targetId}` : '' }}
          </span>
        </div>
        <div class="audit-meta">
          <span>{{ formatDate(entry.occurredAt) }}</span>
          <span>{{ entry.actorType }}{{ entry.actorId ? `:${entry.actorId}` : '' }}</span>
          <span v-if="entry.ip">{{ entry.ip }}</span>
        </div>
        <div v-if="detailsText(entry)" class="audit-details mono">{{ detailsText(entry) }}</div>
      </div>
    </div>
  </section>
</template>
