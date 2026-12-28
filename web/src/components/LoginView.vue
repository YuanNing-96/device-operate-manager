<script setup lang="ts">
import { ref } from 'vue'

import { api, ApiError, setToken, type User } from '../api'

const props = defineProps<{ mode: 'login' | 'setup' }>()
const emit = defineEmits<{ authenticated: [user: User] }>()

const setupToken = ref('')
const username = ref('admin')
const password = ref('')
const totpCode = ref('')
const totpRequired = ref(false)
const busy = ref(false)
const error = ref('')

async function submit() {
  error.value = ''
  busy.value = true
  try {
    const result =
      props.mode === 'setup'
        ? await api.setup(setupToken.value.trim(), username.value.trim(), password.value)
        : await api.login(username.value.trim(), password.value, totpCode.value.trim())
    setToken(result.token)
    emit('authenticated', result.user)
  } catch (caught) {
    error.value = caught instanceof ApiError ? caught.message : String(caught)
    if (caught instanceof ApiError && (caught.code === 'totp_required' || caught.code === 'invalid_totp')) {
      totpRequired.value = true
    }
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="login-shell">
    <form class="login-card" @submit.prevent="submit">
      <div class="login-mark">DOM</div>
      <h1>{{ mode === 'setup' ? '创建管理员' : '登录管理台' }}</h1>
      <p class="muted">
        {{ mode === 'setup'
          ? '首次启动。请使用服务端生成的首次设置令牌。'
          : '设备操作管理平台 · 局域网自托管' }}
      </p>

      <label v-if="mode === 'setup'" class="field">
        <span>首次设置令牌</span>
        <input v-model="setupToken" class="input mono" autocomplete="off" required />
      </label>
      <label class="field">
        <span>用户名</span>
        <input v-model="username" class="input" autocomplete="username" required />
      </label>
      <label class="field">
        <span>密码</span>
        <input
          v-model="password"
          class="input"
          type="password"
          :autocomplete="mode === 'setup' ? 'new-password' : 'current-password'"
          minlength="8"
          required
        />
      </label>
      <label v-if="mode === 'login' && totpRequired" class="field">
        <span>两步验证码</span>
        <input
          v-model="totpCode"
          class="input mono"
          inputmode="numeric"
          autocomplete="one-time-code"
          maxlength="6"
          placeholder="6 位验证码"
          required
        />
      </label>
      <p v-if="error" class="error">{{ error }}</p>
      <button class="btn btn-primary btn-block" type="submit" :disabled="busy">
        {{ busy ? '请稍候…' : mode === 'setup' ? '创建并进入' : '登录' }}
      </button>
    </form>
  </div>
</template>
