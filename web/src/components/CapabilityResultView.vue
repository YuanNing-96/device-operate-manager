<script setup lang="ts">
import { computed, ref } from 'vue'

import { formatDate } from '../api'

const props = defineProps<{
  manifest: Record<string, unknown> | null
  result: Record<string, unknown> | null
  title?: string
}>()

const expanded = ref<Record<string, boolean>>({})
const showJson = ref(false)

const payload = computed<Record<string, unknown>>(() => {
  const raw = props.result
  if (!raw) return {}
  if (
    raw.data &&
    typeof raw.data === 'object' &&
    !Array.isArray(raw.data) &&
    'stdout' in raw &&
    'exit_code' in raw
  ) {
    return raw.data as Record<string, unknown>
  }
  return raw
})

const fields = computed(() => {
  const schema = props.manifest?.outputSchema as { properties?: Record<string, any> } | undefined
  const properties = schema?.properties ?? {}
  return Object.entries(properties).map(([key, property]) => ({
    key,
    label: property?.title || key,
    type: typeOf(property),
    value: payload.value[key],
  }))
})

function typeOf(property: any): string {
  const type = property?.type
  if (type === 'array') return property?.items?.enum ? 'multi' : 'list'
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

function scalarText(value: unknown, type: string): string {
  if (value === null || value === undefined) return '—'
  if (type === 'time' && typeof value === 'string') return formatDate(value)
  if (type === 'boolean') return value ? '是' : '否'
  if (type === 'binary' && typeof value === 'string') {
    return value.length > 80 ? `${value.slice(0, 80)}…` : value
  }
  if (typeof value === 'object') return JSON.stringify(value, null, 2)
  return String(value)
}

function isLarge(value: unknown): boolean {
  if (value === null || value === undefined) return false
  if (typeof value !== 'object') return String(value).length > 160
  return true
}

function toggle(key: string) {
  expanded.value = { ...expanded.value, [key]: !expanded.value[key] }
}

function json(value: unknown): string {
  return JSON.stringify(value, null, 2)
}
</script>

<template>
  <div v-if="result" class="result-view">
    <div class="card-head">
      <div>
        <h3>{{ title || '返回结果' }}</h3>
        <p class="muted">按返回字段展示；较大的数组和字典默认折叠。</p>
      </div>
      <button class="btn btn-ghost btn-small" type="button" @click="showJson = !showJson">
        {{ showJson ? '字段视图' : '完整 JSON' }}
      </button>
    </div>
    <pre v-if="showJson" class="command">{{ json(payload) }}</pre>
    <template v-else>
      <div v-if="!fields.length" class="empty small">这个能力没有声明返回字段。可切换到完整 JSON 查看。</div>
      <div v-else class="result-field-list">
        <div v-for="field in fields" :key="field.key" class="result-field">
          <div class="result-field-head">
            <span>
              <strong>{{ field.label }}</strong>
              <small class="mono muted">{{ field.key }}</small>
            </span>
            <span class="type-chip">{{ typeLabel(field.type) }}</span>
          </div>
          <template v-if="isLarge(field.value)">
            <pre
              class="command result-preview"
              :class="{ expanded: expanded[field.key] }"
            >{{ scalarText(field.value, field.type) }}</pre>
            <button class="link-button" type="button" @click="toggle(field.key)">
              {{ expanded[field.key] ? '收起' : '展开全部' }}
            </button>
          </template>
          <p v-else class="result-value">{{ scalarText(field.value, field.type) }}</p>
        </div>
      </div>
    </template>
  </div>
</template>
