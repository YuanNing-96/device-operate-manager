<script setup lang="ts">
defineProps<{
  mutatesState: boolean
  sandbox: boolean
}>()
</script>

<template>
  <span class="capability-traits" title="能力版本属性，发布后不可修改">
    <select
      class="input trait-select"
      :value="mutatesState ? 'write' : 'readonly'"
      disabled
      aria-label="读写类型"
    >
      <option value="readonly">只读</option>
      <option value="write">可写</option>
    </select>
    <span class="sandbox-trait" :class="{ off: !sandbox }">
      <span class="sandbox-indicator" aria-hidden="true">{{ sandbox ? '☑' : '☒' }}</span>
      <span>{{ sandbox ? '沙箱' : '不走沙箱' }}</span>
    </span>
  </span>
</template>
